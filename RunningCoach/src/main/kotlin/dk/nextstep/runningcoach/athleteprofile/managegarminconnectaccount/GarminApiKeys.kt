package dk.nextstep.runningcoach.athleteprofile.managegarminconnectaccount

import dk.nextstep.runningcoach.garminconnect.GarminApiKey
import dk.nextstep.runningcoach.usermanagement.Athlete
import java.nio.charset.StandardCharsets
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.springframework.beans.factory.annotation.Value
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component

/**
 * Feature-008's regel "The key is stored encrypted and is never shown again": atletens Garmin Connect API keys i tabellen
 * `garmin_connect_keys` (V2__garmin_connect_keys.sql), krypteret med AES-256-GCM.
 *
 * Krypteringsnøglen er 32 tilfældige bytes i base64 fra miljøvariablen RUNNINGCOACH_GARMIN_ENCRYPTION_KEY. Hver nøgle får
 * sin egen tilfældige nonce, og rækkens id og atletens brugernavn er associated data, så en krypteret nøgle ikke kan flyttes
 * til en anden række eller atlet. Nøglerne står ikke i events, fordi event store er append-only, og en afvist nøgle skal
 * kasseres; eventsene henviser til rækken med id.
 */
@Component
class GarminApiKeys(
    @Value("\${runningcoach.garmin.encryption-key}") encryptionKey: String,
    private val jdbcClient: JdbcClient,
) {
    private val secretKey: SecretKey = run {
        val bytes = runCatching { Base64.getDecoder().decode(encryptionKey.trim()) }.getOrNull()
        require(bytes != null && bytes.size == KEY_BYTES) {
            "RUNNINGCOACH_GARMIN_ENCRYPTION_KEY skal være $KEY_BYTES tilfældige bytes i base64 (44 tegn)"
        }
        SecretKeySpec(bytes, "AES")
    }
    private val random = SecureRandom()

    /** Krypterer og gemmer [key] for [athlete] og returnerer rækkens id, som eventsene henviser til. */
    fun store(athlete: Athlete, key: GarminApiKey): UUID {
        val id = UUID.randomUUID()
        jdbcClient.sql("INSERT INTO garmin_connect_keys (id, username, encrypted) VALUES (:id, :username, :encrypted)")
            .param("id", id)
            .param("username", athlete.username)
            .param("encrypted", encrypt(id, athlete, key))
            .update()
        return id
    }

    /**
     * Nøglen med [id] for [athlete], eller null, hvis den er kasseret, eller hvis den ikke kan dekrypteres (f.eks. fordi
     * RUNNINGCOACH_GARMIN_ENCRYPTION_KEY er skiftet; så skal atleten forbinde Garmin igen).
     */
    fun load(athlete: Athlete, id: UUID): GarminApiKey? {
        val encrypted = jdbcClient.sql("SELECT encrypted FROM garmin_connect_keys WHERE id = :id AND username = :username")
            .param("id", id)
            .param("username", athlete.username)
            .query(ByteArray::class.java)
            .optional()
            .orElse(null) ?: return null
        return decrypt(id, athlete, encrypted)
    }

    /** Kasserer nøglen med [id]. */
    fun delete(id: UUID) {
        jdbcClient.sql("DELETE FROM garmin_connect_keys WHERE id = :id").param("id", id).update()
    }

    private fun encrypt(id: UUID, athlete: Athlete, key: GarminApiKey): ByteArray {
        val nonce = ByteArray(NONCE_BYTES).also(random::nextBytes)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey, GCMParameterSpec(TAG_BITS, nonce))
        cipher.updateAAD(associatedData(id, athlete))
        return nonce + cipher.doFinal(key.value.toByteArray(StandardCharsets.UTF_8))
    }

    private fun decrypt(id: UUID, athlete: Athlete, encrypted: ByteArray): GarminApiKey? {
        if (encrypted.size <= NONCE_BYTES) return null
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(TAG_BITS, encrypted, 0, NONCE_BYTES))
            cipher.updateAAD(associatedData(id, athlete))
            GarminApiKey(String(cipher.doFinal(encrypted, NONCE_BYTES, encrypted.size - NONCE_BYTES), StandardCharsets.UTF_8))
        } catch (e: GeneralSecurityException) {
            null
        }
    }

    private fun associatedData(id: UUID, athlete: Athlete): ByteArray =
        "garmin-connect-key:$id:${athlete.username}".toByteArray(StandardCharsets.UTF_8)

    private companion object {
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val KEY_BYTES = 32
        const val NONCE_BYTES = 12
        const val TAG_BITS = 128
    }
}
