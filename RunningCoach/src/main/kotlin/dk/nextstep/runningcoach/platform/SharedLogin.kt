package dk.nextstep.runningcoach.platform

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Profile
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.authentication.AnonymousAuthenticationToken
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.annotation.web.invoke
import org.springframework.security.core.Authentication
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.core.userdetails.UserDetailsService
import org.springframework.security.provisioning.InMemoryUserDetailsManager
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.web.SecurityFilterChain
import org.springframework.security.web.authentication.HttpStatusEntryPoint
import org.springframework.security.web.authentication.preauth.AbstractPreAuthenticatedProcessingFilter
import org.springframework.security.web.csrf.CsrfToken
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.filter.OncePerRequestFilter

/** The Spring profiles of the three NextStep apps. Without a profile all three run together on one database. */
object Apps {
    const val ADMINISTRATION = "administration"
    const val ATHLETE = "athlete"
    const val COACH = "coach"
}

/**
 * The shared login for the NextStep apps behind Caddy. Administration owns the users and the login (Create user,
 * Reset password). For every request to Athlete and Coach, Caddy asks Administration (forward_auth to [AuthCheckController])
 * and passes the logged-in user on in these headers; Caddy removes them from the browser's request first.
 */
object SharedLogin {
    const val USER_HEADER = "X-NextStep-User"
    const val ROLES_HEADER = "X-NextStep-Roles"
}

/**
 * Administration: tells Caddy who is logged in (the session or the remember-me cookie). Without a login, the API
 * answers 401 and pages are sent to the login page, as in the app itself.
 */
@RestController
@Profile(Apps.ADMINISTRATION)
class AuthCheckController {

    @GetMapping("/auth/check")
    fun check(authentication: Authentication?, @RequestHeader("X-Forwarded-Uri", required = false) uri: String?): ResponseEntity<Void> {
        if (authentication == null || authentication is AnonymousAuthenticationToken || !authentication.isAuthenticated) {
            return if (uri.orEmpty().startsWith("/api/")) {
                ResponseEntity.status(HttpStatus.UNAUTHORIZED).build()
            } else {
                ResponseEntity.status(HttpStatus.FOUND).header(HttpHeaders.LOCATION, "/login").build()
            }
        }
        val roles = authentication.authorities.mapNotNull { it.authority?.removePrefix("ROLE_") }.joinToString(",")
        return ResponseEntity.ok()
            .header(SharedLogin.USER_HEADER, authentication.name)
            .header(SharedLogin.ROLES_HEADER, roles)
            .build()
    }
}

/**
 * Athlete and Coach without Administration: the user comes from Caddy's headers. The apps are only reachable through
 * Caddy. CSRF is the same as in Administration: the token in the cookie XSRF-TOKEN and the header X-XSRF-TOKEN.
 */
@Configuration
@Profile("!${Apps.ADMINISTRATION}")
class TrustedHeaderSecurityConfig {

    @Bean
    fun trustedHeaderFilterChain(http: HttpSecurity): SecurityFilterChain {
        http.csrf { it.spa() }
        http {
            authorizeHttpRequests {
                authorize("/app.css", permitAll)
                authorize("/favicon.svg", permitAll)
                authorize("/manifest.webmanifest", permitAll)
                authorize("/icons/**", permitAll)
                authorize("/error", permitAll)
                authorize(anyRequest, authenticated)
            }
            // No session of its own: a JSESSIONID cookie from Athlete or Coach would replace Administration's login session.
            sessionManagement { sessionCreationPolicy = SessionCreationPolicy.STATELESS }
            exceptionHandling { authenticationEntryPoint = HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED) }
            addFilterBefore<AbstractPreAuthenticatedProcessingFilter>(TrustedHeaderFilter())
            addFilterAfter<org.springframework.security.web.csrf.CsrfFilter>(CsrfCookieFilter())
        }
        return http.build()
    }

    /** No users of its own: the users are in Administration. Without this bean Spring Boot would create a default user. */
    @Bean
    fun noUsers(): UserDetailsService = InMemoryUserDetailsManager()

    private class TrustedHeaderFilter : OncePerRequestFilter() {
        override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, filterChain: FilterChain) {
            val user = request.getHeader(SharedLogin.USER_HEADER)?.takeIf { it.isNotBlank() }
            if (user != null) {
                val roles = request.getHeader(SharedLogin.ROLES_HEADER).orEmpty().split(',').filter { it.isNotBlank() }
                val authentication = UsernamePasswordAuthenticationToken.authenticated(user, null, roles.map { SimpleGrantedAuthority("ROLE_$it") })
                SecurityContextHolder.getContext().authentication = authentication
            }
            filterChain.doFilter(request, response)
        }
    }

    /** Loads the CSRF token on every request, so the cookie XSRF-TOKEN is set before the web app sends a command. */
    private class CsrfCookieFilter : OncePerRequestFilter() {
        override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, filterChain: FilterChain) {
            (request.getAttribute(CsrfToken::class.java.name) as? CsrfToken)?.token
            filterChain.doFilter(request, response)
        }
    }
}
