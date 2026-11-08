package dk.nextstep.runningcoach.usermanagement

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import java.time.Duration
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpStatus
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.annotation.web.invoke
import org.springframework.security.core.userdetails.User
import org.springframework.security.core.userdetails.UserDetailsService
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.security.provisioning.InMemoryUserDetailsManager
import org.springframework.security.web.AuthenticationEntryPoint
import org.springframework.security.web.SecurityFilterChain
import org.springframework.security.web.authentication.HttpStatusEntryPoint
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint
import org.springframework.security.web.csrf.CsrfFilter
import org.springframework.security.web.csrf.CsrfToken
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher
import org.springframework.web.filter.OncePerRequestFilter

/**
 * Static login fra Feature-001 "Create new athlete" (bounded context User Management): Create user
 * (VIEW-01, CMD-02) er slået fra, og appen har én foruddefineret bruger. Passwordet findes ikke i repoet,
 * kun som BCrypt-hash i miljøvariablen RUNNINGCOACH_LOGIN_PASSWORD_HASH.
 *
 * Atleten logger ind på login-siden (/login) og forbliver logget ind med en cookie (Feature-001, B3):
 * remember-me-cookien er signeret med nøglen i RUNNINGCOACH_REMEMBER_ME_KEY og passwordets hash, så den
 * bliver ugyldig, hvis passwordet skiftes.
 */
@Configuration
class StaticLoginConfig(
    @Value("\${runningcoach.login.password-hash}") private val passwordHash: String,
    @Value("\${runningcoach.login.remember-me-key}") private val rememberMeKey: String,
) {

    @Bean
    fun passwordEncoder(): PasswordEncoder = BCryptPasswordEncoder()

    @Bean
    fun userDetailsService(): UserDetailsService {
        require(BCRYPT_HASH.matches(passwordHash)) {
            "RUNNINGCOACH_LOGIN_PASSWORD_HASH skal være en BCrypt-hash (\$2a\$, \$2b\$ eller \$2y\$)"
        }
        return InMemoryUserDetailsManager(User.withUsername(USERNAME).password(passwordHash).build())
    }

    /**
     * Login-side og remember-me-cookie. API'et (/api/…) svarer 401 uden login; alt andet sender til login-siden.
     *
     * CSRF er sat op til en single-page app på samme origin: tokenet ligger i cookien XSRF-TOKEN, som web-appen
     * læser og sender tilbage i headeren X-XSRF-TOKEN. Login-formularen sender tokenet som skjult felt.
     */
    @Bean
    fun securityFilterChain(http: HttpSecurity, userDetailsService: UserDetailsService): SecurityFilterChain {
        require(rememberMeKey.length >= 32) { "RUNNINGCOACH_REMEMBER_ME_KEY skal være mindst 32 tegn" }
        http.csrf { it.spa() }
        http {
            authorizeHttpRequests {
                authorize("/login", permitAll)
                authorize("/app.css", permitAll)
                authorize("/favicon.svg", permitAll)
                authorize("/manifest.webmanifest", permitAll)
                authorize("/icons/**", permitAll)
                authorize("/error", permitAll)
                authorize(anyRequest, authenticated)
            }
            formLogin {
                loginPage = "/login"
                failureUrl = "/login?error"
                defaultSuccessUrl("/", false)
            }
            rememberMe {
                key = rememberMeKey
                this.userDetailsService = userDetailsService
                alwaysRemember = true
                tokenValiditySeconds = REMEMBER_ME_VALIDITY.seconds.toInt()
                rememberMeCookieName = REMEMBER_ME_COOKIE
            }
            exceptionHandling {
                authenticationEntryPoint = entryPoint()
            }
            addFilterAfter<CsrfFilter>(CsrfCookieFilter())
        }
        return http.build()
    }

    /** /api/… svarer 401 Unauthorized; alle andre sider sender til login-siden. */
    private fun entryPoint(): AuthenticationEntryPoint {
        val api = PathPatternRequestMatcher.withDefaults().matcher("/api/**")
        val unauthorized = HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)
        val loginPage = LoginUrlAuthenticationEntryPoint("/login")
        return AuthenticationEntryPoint { request, response, exception ->
            (if (api.matches(request)) unauthorized else loginPage).commence(request, response, exception)
        }
    }

    /**
     * Spring Security indlæser CSRF-tokenet først, når nogen beder om det. Filteret indlæser det på hver
     * request, så cookien XSRF-TOKEN altid er sat, før web-appen sender en kommando.
     */
    private class CsrfCookieFilter : OncePerRequestFilter() {
        override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, filterChain: FilterChain) {
            (request.getAttribute(CsrfToken::class.java.name) as? CsrfToken)?.token
            filterChain.doFilter(request, response)
        }
    }

    companion object {
        /** Den foruddefinerede bruger i Feature-001. */
        const val USERNAME = "toke@loenbro.dk"

        const val REMEMBER_ME_COOKIE = "remember-me"

        /** Hvor længe atleten forbliver logget ind uden at logge ind igen. */
        val REMEMBER_ME_VALIDITY: Duration = Duration.ofDays(365)

        private val BCRYPT_HASH = Regex("""^\$2[aby]\$\d{2}\$[./0-9A-Za-z]{53}$""")
    }
}
