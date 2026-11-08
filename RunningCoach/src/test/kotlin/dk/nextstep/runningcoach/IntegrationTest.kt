package dk.nextstep.runningcoach

import dk.nextstep.runningcoach.garminconnect.FakeGarminConnect
import dk.nextstep.runningcoach.usermanagement.StaticLoginConfig
import jakarta.servlet.http.Cookie
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.RequestPostProcessor

/**
 * Fælles opsætning: hele appen mod Postgres i Testcontainers. Alle testklasser deler samme
 * Spring-kontekst og database, så hver test bruger sine egne streams og training plans.
 * Ved opstart importeres training planen 5k-2026 (Feature-001), som testene kun læser.
 *
 * Garmin Connect (EXT-01) er den falske Garmin i [FakeGarminConnect]; testene kalder aldrig den rigtige Garmin.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class)
abstract class IntegrationTest {

    @Autowired
    protected lateinit var mockMvc: MockMvc

    /** Logget ind som den foruddefinerede atlet (Feature-001). Selve login testes i StaticLoginTest. */
    protected fun athlete(): RequestPostProcessor = user(StaticLoginConfig.USERNAME)

    /**
     * CSRF som web-appen sender det: samme token i cookien XSRF-TOKEN og headeren X-XSRF-TOKEN.
     * (spring-security-tests csrf() bruges ikke: den udskifter token-repository i den fælles CsrfFilter.)
     */
    protected fun csrfToken(): RequestPostProcessor = RequestPostProcessor { request ->
        val token = UUID.randomUUID().toString()
        request.setCookies(*request.cookies.orEmpty(), Cookie("XSRF-TOKEN", token))
        request.addHeader("X-XSRF-TOKEN", token)
        request
    }

    companion object {
        /** Tilfældigt password, der kun findes, mens testene kører. */
        val password: String = UUID.randomUUID().toString()

        private val rememberMeKey: String = UUID.randomUUID().toString() + UUID.randomUUID().toString()

        /** Tilfældig krypteringsnøgle til Garmin Connect API keys (Feature-008), som kun findes, mens testene kører. */
        private val garminEncryptionKey: String = Base64.getEncoder().encodeToString(ByteArray(32).also(SecureRandom()::nextBytes))

        @JvmStatic
        @DynamicPropertySource
        fun loginProperties(registry: DynamicPropertyRegistry) {
            registry.add("runningcoach.login.password-hash") { checkNotNull(BCryptPasswordEncoder().encode(password)) }
            registry.add("runningcoach.login.remember-me-key") { rememberMeKey }
            registry.add("runningcoach.garmin.encryption-key") { garminEncryptionKey }
            registry.add("runningcoach.garmin.base-url") { FakeGarminConnect.baseUrl }
        }
    }
}
