package dk.nextstep.runningcoach

import dk.nextstep.runningcoach.usermanagement.Athlete
import org.junit.jupiter.api.BeforeEach
import dk.nextstep.runningcoach.usermanagement.Athletes
import dk.nextstep.runningcoach.athleteprofile.managehealthdataconsent.HealthDataConsentService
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
 * Shared setup: the whole app against Postgres in Testcontainers. All test classes share the same
 * Spring context and database, so each test uses its own streams and training plans.
 *
 * Garmin Connect (EXT-01) is the fake Garmin in [FakeGarminConnect]; the tests never call the real Garmin.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class, FakeFeedbackAiConfiguration::class)
abstract class IntegrationTest {

    @Autowired
    protected lateinit var mockMvc: MockMvc

    @Autowired
    private lateinit var healthDataConsentService: HealthDataConsentService

    /**
     * Feature-016: the predefined athlete has consented to health data, so the health features are on, as before the
     * consent existed. Tests of the paused health features withdraw it themselves and give it back afterwards.
     */
    @BeforeEach
    fun consentToHealthData() {
        healthDataConsentService.setConsent(Athletes.PREDEFINED, true)
    }

    /** A test athlete that has consented to health data (Feature-016). */
    protected fun consented(athlete: Athlete): Athlete {
        healthDataConsentService.setConsent(athlete, true)
        return athlete
    }

    /** Logged in as the predefined athlete (Feature-001). The login itself is tested in StaticLoginTest. */
    protected fun athlete(): RequestPostProcessor = user(StaticLoginConfig.USERNAME)

    /**
     * CSRF as the web app sends it: the same token in the cookie XSRF-TOKEN and the header X-XSRF-TOKEN.
     * (spring-security-test's csrf() is not used: it replaces the token repository in the shared CsrfFilter.)
     */
    protected fun csrfToken(): RequestPostProcessor = RequestPostProcessor { request ->
        val token = UUID.randomUUID().toString()
        request.setCookies(*request.cookies.orEmpty(), Cookie("XSRF-TOKEN", token))
        request.addHeader("X-XSRF-TOKEN", token)
        request
    }

    companion object {
        /** Random password that only exists while the tests run. */
        val password: String = UUID.randomUUID().toString()

        private val rememberMeKey: String = UUID.randomUUID().toString() + UUID.randomUUID().toString()

        /** Random encryption key for Garmin Connect API keys (Feature-008) that only exists while the tests run. */
        private val garminEncryptionKey: String = Base64.getEncoder().encodeToString(ByteArray(32).also(SecureRandom()::nextBytes))

        @JvmStatic
        @DynamicPropertySource
        fun loginProperties(registry: DynamicPropertyRegistry) {
            registry.add("runningcoach.login.password-hash") { checkNotNull(BCryptPasswordEncoder().encode(password)) }
            registry.add("runningcoach.login.remember-me-key") { rememberMeKey }
            registry.add("runningcoach.garmin.encryption-key") { garminEncryptionKey }
            registry.add("runningcoach.garmin.base-url") { FakeGarminConnect.baseUrl }
            // Feature-012: the tests give coach feedback themselves, so it does not run in the background during other tests.
            registry.add("runningcoach.coach-feedback.automatic") { "false" }
            // Feature-003: the tests calculate training plans when they read them, as before; the engine does not react in the background.
            registry.add("runningcoach.training-plan.automatic") { "false" }
        }
    }
}
