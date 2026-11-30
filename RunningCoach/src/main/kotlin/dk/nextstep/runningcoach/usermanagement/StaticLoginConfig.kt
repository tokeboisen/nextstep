package dk.nextstep.runningcoach.usermanagement

import org.springframework.context.annotation.Profile
import dk.nextstep.runningcoach.platform.Apps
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
import org.springframework.security.core.userdetails.UsernameNotFoundException
import org.springframework.security.web.AuthenticationEntryPoint
import org.springframework.security.web.SecurityFilterChain
import org.springframework.security.web.authentication.HttpStatusEntryPoint
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint
import org.springframework.security.web.csrf.CsrfFilter
import org.springframework.security.web.csrf.CsrfToken
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher
import org.springframework.web.filter.OncePerRequestFilter

/**
 * Login from Feature-001 "Create new athlete" (bounded context User Management): the predefined user with the static
 * login, whose password is not in the repo, only as a BCrypt hash in the environment variable
 * RUNNINGCOACH_LOGIN_PASSWORD_HASH, and the users created with Create user (VIEW-01 "New user", CMD-02), whose password
 * hash is in EVT-02 "User created".
 *
 * The athlete logs in on the login page (/login) and stays logged in with a cookie (Feature-001, B3):
 * the remember-me cookie is signed with the key in RUNNINGCOACH_REMEMBER_ME_KEY and the password's hash, so it
 * becomes invalid if the password is changed.
 */
@Configuration
@Profile(Apps.ADMINISTRATION)
class StaticLoginConfig(
    @Value("\${runningcoach.login.password-hash}") private val passwordHash: String,
    @Value("\${runningcoach.login.remember-me-key}") private val rememberMeKey: String,
) {

    @Bean
    fun passwordEncoder(): PasswordEncoder = BCryptPasswordEncoder()

    /** The predefined user from the environment, otherwise a created user from the event store (EVT-02). */
    @Bean
    fun userDetailsService(users: Users): UserDetailsService {
        require(BCRYPT_HASH.matches(passwordHash)) {
            "RUNNINGCOACH_LOGIN_PASSWORD_HASH must be a BCrypt hash (\$2a\$, \$2b\$ or \$2y\$)"
        }
        // Feature-010 (resolved question "Who is the admin"): the predefined user is the admin.
        val predefined = User.withUsername(USERNAME).password(passwordHash).roles(ADMIN).build()
        return UserDetailsService { username ->
            if (username == USERNAME) {
                User.withUserDetails(predefined).build()
            } else {
                val user = users.user(username) ?: throw UsernameNotFoundException("No user")
                User.withUsername(user.username).password(user.passwordHash).build()
            }
        }
    }

    /**
     * Login page and remember-me cookie. The API (/api/…) answers 401 without login; everything else redirects to the
     * login page.
     *
     * CSRF is set up for a single-page app on the same origin: the token is in the cookie XSRF-TOKEN, which the web app
     * reads and sends back in the header X-XSRF-TOKEN. The login form sends the token as a hidden field.
     */
    @Bean
    fun securityFilterChain(http: HttpSecurity, userDetailsService: UserDetailsService): SecurityFilterChain {
        require(rememberMeKey.length >= 32) { "RUNNINGCOACH_REMEMBER_ME_KEY must be at least 32 characters" }
        http.csrf { it.spa() }
        http {
            authorizeHttpRequests {
                authorize("/login", permitAll)
                authorize("/new-user", permitAll)
                authorize("/privacy", permitAll)
                // The shared login: Caddy asks who is logged in (platform/SharedLogin.kt).
                authorize("/auth/check", permitAll)
                authorize("/admin/**", hasRole(ADMIN))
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

    /** /api/… answers 401 Unauthorized; all other pages redirect to the login page. */
    private fun entryPoint(): AuthenticationEntryPoint {
        val api = PathPatternRequestMatcher.withDefaults().matcher("/api/**")
        val unauthorized = HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)
        val loginPage = LoginUrlAuthenticationEntryPoint("/login")
        return AuthenticationEntryPoint { request, response, exception ->
            (if (api.matches(request)) unauthorized else loginPage).commence(request, response, exception)
        }
    }

    /**
     * Spring Security only loads the CSRF token when someone asks for it. The filter loads it on every
     * request, so the cookie XSRF-TOKEN is always set before the web app sends a command.
     */
    private class CsrfCookieFilter : OncePerRequestFilter() {
        override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, filterChain: FilterChain) {
            (request.getAttribute(CsrfToken::class.java.name) as? CsrfToken)?.token
            filterChain.doFilter(request, response)
        }
    }

    companion object {
        /** The predefined user in Feature-001. */
        const val USERNAME = "toke@loenbro.dk"

        /** The role of the admin (Feature-010). */
        const val ADMIN = "ADMIN"

        const val REMEMBER_ME_COOKIE = "remember-me"

        /** How long the athlete stays logged in without logging in again. */
        val REMEMBER_ME_VALIDITY: Duration = Duration.ofDays(365)

        private val BCRYPT_HASH = Regex("""^\$2[aby]\$\d{2}\$[./0-9A-Za-z]{53}$""")
    }
}
