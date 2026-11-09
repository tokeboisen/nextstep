package dk.nextstep.runningcoach.athleteprofile.manageappsettings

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
 * Feature-008's rule "The key is stored encrypted and is never shown again": the athlete's Garmin Connect API keys in the
 * table `garmin_connect_keys` (V2__garmin_connect_keys.sql), encrypted with AES-256-GCM.
 *
 * The keys are encrypted by [ApiKeyCipher]. They are not in events, because the event store is append-only and a rejected
 * key must be discarded; the events refer to the row by id.
 */
@Component
class GarminApiKeys(
    private val cipher: ApiKeyCipher,
    private val jdbcClient: JdbcClient,
) {

    /** Encrypts and stores [key] for [athlete] and returns the row's id, which the events refer to. */
    fun store(athlete: Athlete, key: GarminApiKey): UUID {
        val id = UUID.randomUUID()
        jdbcClient.sql("INSERT INTO garmin_connect_keys (id, username, encrypted) VALUES (:id, :username, :encrypted)")
            .param("id", id)
            .param("username", athlete.username)
            .param("encrypted", cipher.encrypt(associatedData(id, athlete), key.value))
            .update()
        return id
    }

    /**
     * The key with [id] for [athlete], or null if it has been discarded or cannot be decrypted (e.g. because
     * RUNNINGCOACH_GARMIN_ENCRYPTION_KEY has changed; then the athlete must connect Garmin again).
     */
    fun load(athlete: Athlete, id: UUID): GarminApiKey? {
        val encrypted = jdbcClient.sql("SELECT encrypted FROM garmin_connect_keys WHERE id = :id AND username = :username")
            .param("id", id)
            .param("username", athlete.username)
            .query(ByteArray::class.java)
            .optional()
            .orElse(null) ?: return null
        return cipher.decrypt(associatedData(id, athlete), encrypted)?.let(::GarminApiKey)
    }

    /** Discards the key with [id]. */
    fun delete(id: UUID) {
        jdbcClient.sql("DELETE FROM garmin_connect_keys WHERE id = :id").param("id", id).update()
    }

    private fun associatedData(id: UUID, athlete: Athlete) = "garmin-connect-key:$id:${athlete.username}"
}

/**
 * Encrypts the athlete's API keys with AES-256-GCM. The encryption key is 32 random bytes in base64 from the environment
 * variable RUNNINGCOACH_GARMIN_ENCRYPTION_KEY. Each key gets its own random nonce, and the associated data names the row
 * and the athlete, so an encrypted key cannot be moved to another row or athlete.
 */
@Component
class ApiKeyCipher(@Value("\${runningcoach.garmin.encryption-key}") encryptionKey: String) {

    private val secretKey: SecretKey = run {
        val bytes = runCatching { Base64.getDecoder().decode(encryptionKey.trim()) }.getOrNull()
        require(bytes != null && bytes.size == KEY_BYTES) {
            "RUNNINGCOACH_GARMIN_ENCRYPTION_KEY must be $KEY_BYTES random bytes in base64 (44 characters)"
        }
        SecretKeySpec(bytes, "AES")
    }
    private val random = SecureRandom()

    fun encrypt(associatedData: String, value: String): ByteArray {
        val nonce = ByteArray(NONCE_BYTES).also(random::nextBytes)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey, GCMParameterSpec(TAG_BITS, nonce))
        cipher.updateAAD(associatedData.toByteArray(StandardCharsets.UTF_8))
        return nonce + cipher.doFinal(value.toByteArray(StandardCharsets.UTF_8))
    }

    /** The decrypted value, or null if it cannot be decrypted (another encryption key, row or athlete). */
    fun decrypt(associatedData: String, encrypted: ByteArray): String? {
        if (encrypted.size <= NONCE_BYTES) return null
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(TAG_BITS, encrypted, 0, NONCE_BYTES))
            cipher.updateAAD(associatedData.toByteArray(StandardCharsets.UTF_8))
            String(cipher.doFinal(encrypted, NONCE_BYTES, encrypted.size - NONCE_BYTES), StandardCharsets.UTF_8)
        } catch (e: GeneralSecurityException) {
            null
        }
    }

    private companion object {
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val KEY_BYTES = 32
        const val NONCE_BYTES = 12
        const val TAG_BITS = 128
    }
}
