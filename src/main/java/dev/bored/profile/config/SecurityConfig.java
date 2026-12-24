package dev.bored.profile.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;

/**
 * Spring Security configuration for the Profile REST API.
 * <p>
 * Validates the JWTs issued by the auth service on every request. The decoder is built by Spring Boot from
 * {@code spring.security.oauth2.resourceserver.jwt.*} (ES256 signature, issuer and the {@code bored-api} audience);
 * common-lib adds the {@code roles} claim as {@code ROLE_*} authorities and the revoked-session check. Read endpoints
 * are public so anyone can view the portfolio; every write needs the {@code OWNER} role.
 * </p>
 *
 * @author Bored Software Developer
 * @since 2026-02-15
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    /**
     * Defines the HTTP security filter chain.
     *
     * @param http the {@link HttpSecurity} to configure
     * @return the built {@link SecurityFilterChain}
     * @throws Exception if configuration fails
     */
    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        return http
                .cors(Customizer.withDefaults())
                .csrf(csrf -> csrf.disable())
                .headers(headers -> headers
                        .frameOptions(f -> f.deny())
                        .contentTypeOptions(Customizer.withDefaults())
                        .referrerPolicy(r -> r.policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.NO_REFERRER))
                        .httpStrictTransportSecurity(h -> h.includeSubDomains(true).maxAgeInSeconds(31_536_000)))
                .authorizeHttpRequests(auth -> auth
                        // Public: all GET requests (portfolio is read-only for visitors)
                        .requestMatchers(HttpMethod.GET, "/api/**").permitAll()
                        // Public: actuator health + info
                        .requestMatchers("/actuator/health", "/actuator/info").permitAll()
                        // Public: Swagger / OpenAPI docs
                        .requestMatchers("/swagger-ui/**", "/api-docs/**", "/v3/api-docs/**").permitAll()
                        // Everything else (POST, PUT, DELETE) requires a valid JWT
                        .anyRequest().authenticated()
                )
                .oauth2ResourceServer(oauth2 -> oauth2
                        .bearerTokenResolver(forwardedFirstBearerResolver())
                        .jwt(Customizer.withDefaults()))
                .sessionManagement(session ->
                        session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .build();
    }

    /**
     * Resolves the bearer token for Spring Security.
     * <p>
     * When routed through the API Gateway on Cloud Run, the {@code Authorization}
     * header carries the Google-signed OIDC ID token used by Cloud Run for
     * service-to-service ingress auth — that token is meant for Cloud Run, not
     * for us. The gateway stashes the signed-in user's access token in
     * {@code X-Forwarded-Authorization}; we read from that header first so
     * Spring Security never sees the Google ID token. We fall back to the
     * standard {@code Authorization} header for local development and any
     * client that reaches the service without going through the gateway.
     * </p>
     *
     * @return a {@link BearerTokenResolver} that prefers {@code X-Forwarded-Authorization}
     */
    @Bean
    public BearerTokenResolver forwardedFirstBearerResolver() {
        return request -> {
            String forwarded = request.getHeader("X-Forwarded-Authorization");
            if (forwarded != null) {
                return extractBearer(forwarded);
            }
            return extractBearer(request.getHeader(HttpHeaders.AUTHORIZATION));
        };
    }

    private static String extractBearer(String headerValue) {
        if (headerValue == null || headerValue.isBlank()) {
            return null;
        }
        if (!headerValue.regionMatches(true, 0, "Bearer ", 0, 7)) {
            return null;
        }
        String token = headerValue.substring(7).trim();
        return token.isEmpty() ? null : token;
    }
}
