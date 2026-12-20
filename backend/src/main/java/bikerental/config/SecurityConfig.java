package bikerental.config;

import java.nio.charset.StandardCharsets;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import jakarta.servlet.DispatcherType;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
public class SecurityConfig {

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public SecretKey jwtSecretKey(
            @Value("${app.jwt.secret:}") String secret) {

        if (secret == null ||
                secret.getBytes(StandardCharsets.UTF_8).length < 32) {

            throw new IllegalStateException(
                    "JWT_SECRET must be configured and contain at least 32 bytes for HS256");
        }

        return new SecretKeySpec(
                secret.getBytes(StandardCharsets.UTF_8),
                "HmacSHA256");
    }

    @Bean
    public JwtEncoder jwtEncoder(SecretKey secretKey) {
        return NimbusJwtEncoder
                .withSecretKey(secretKey)
                .algorithm(MacAlgorithm.HS256)
                .build();
    }

    @Bean
    public JwtDecoder jwtDecoder(SecretKey secretKey, bikerental.repository.UserAccountRepository accounts, bikerental.security.AdminGuard guard) {
        var decoder = NimbusJwtDecoder
                .withSecretKey(secretKey)
                .macAlgorithm(MacAlgorithm.HS256)
                .build();
        return token -> {
            var jwt = decoder.decode(token);
            String scope = jwt.getClaimAsString("scope");
            String subject = jwt.getSubject();
            if (!"bike-rental-backend".equals(jwt.getClaimAsString("iss"))
                    || jwt.getExpiresAt() == null || jwt.getIssuedAt() == null
                    || !jwt.getExpiresAt().isAfter(jwt.getIssuedAt())
                    || jwt.getIssuedAt().isAfter(java.time.Instant.now().plusSeconds(60)))
                throw new org.springframework.security.oauth2.jwt.BadJwtException("Invalid token");
            if ("user".equals(scope)) {
                Object version = jwt.getClaim("sv");
                if (!(version instanceof Number number) || subject == null
                        || !subject.matches("[1-9][0-9]{0,17}")
                        || !accounts.activeSessionVersion(Long.valueOf(subject)).filter(v -> v == number.longValue()).isPresent())
                    throw new org.springframework.security.oauth2.jwt.BadJwtException("Session expired");
            } else if (!"admin".equals(scope) || !"admin".equals(subject) || !guard.valid(jwt.getClaim("av"))) {
                throw new org.springframework.security.oauth2.jwt.BadJwtException("Invalid role");
            }
            return jwt;
        };
    }

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http) throws Exception {

        http
                .csrf(csrf -> csrf.disable())

                .cors(Customizer.withDefaults())

                .sessionManagement(session ->
                        session.sessionCreationPolicy(
                                SessionCreationPolicy.STATELESS))

                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/api/push/**").hasAuthority("SCOPE_user")
                        .requestMatchers("/api/access/admin/**").hasAuthority("SCOPE_admin")
                        .requestMatchers("/api/access/revoke").authenticated()

                        .requestMatchers(HttpMethod.GET, "/api/bookings/calendar/*").hasAuthority("SCOPE_user")
                        .requestMatchers(HttpMethod.PUT, "/api/bookings/*/reschedule","/api/bookings/*/extend","/api/bookings/*/pass","/api/bookings/assistant").hasAuthority("SCOPE_user")
                        .requestMatchers(HttpMethod.PUT, "/api/bookings/*/cancel").hasAuthority("SCOPE_user")
                        .requestMatchers(HttpMethod.GET, "/api/bookings/fleet-availability").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/bookings/reviews").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/bookings/*/review").hasAuthority("SCOPE_user")
                        .requestMatchers("/api/bookings/manage/**").hasAuthority("SCOPE_admin")
                        .requestMatchers(HttpMethod.GET, "/api/bookings/coupon/*").hasAuthority("SCOPE_user")
                        // Allow Spring error responses without requiring JWT
                        .dispatcherTypeMatchers(
                                DispatcherType.ERROR)
                        .permitAll()

                        .requestMatchers("/error")
                        .permitAll()

                        // CORS preflight
                        .requestMatchers(
                                HttpMethod.OPTIONS,
                                "/**")
                        .permitAll()

                        // Public endpoints
                        .requestMatchers(
                                "/api/health",
                                "/api/auth/login",
                                "/api/user-auth/**",
                                "/uploads/**")
                        .permitAll()

                        // Public bike browsing
                        .requestMatchers(
                                HttpMethod.GET,
                                "/api/bikes",
                                "/api/bikes/**")
                        .permitAll()

                        // Admin-only customer/user directory.
                        // Returns a safe DTO only; password hashes, OTP values
                        // and authentication secrets are never exposed.
                        .requestMatchers(
                                HttpMethod.GET,
                                "/api/admin/users")
                        .hasAuthority("SCOPE_admin")

                        // User protected routes
                        .requestMatchers(
                                HttpMethod.GET,
                                "/api/users/me")
                        .hasAuthority("SCOPE_user")

                        .requestMatchers(
                                HttpMethod.POST,
                                "/api/bookings")
                        .hasAuthority("SCOPE_user")

                        .requestMatchers(
                                HttpMethod.GET,
                                "/api/bookings/my")
                        .hasAuthority("SCOPE_user")

                        // Admin protected booking routes
                        .requestMatchers(
                                HttpMethod.GET,
                                "/api/bookings")
                        .hasAuthority("SCOPE_admin")

                        .requestMatchers(
                                HttpMethod.PUT,
                                "/api/bookings/*/paid",
                                "/api/bookings/*/approve",
                                "/api/bookings/*/reject")
                        .hasAuthority("SCOPE_admin")

                        .requestMatchers(
                                HttpMethod.DELETE,
                                "/api/bookings/clear")
                        .hasAuthority("SCOPE_admin")

                        // Single booking:
                        // actual ownership validation is also performed
                        // inside the booking backend logic.
                        .requestMatchers(
                                HttpMethod.GET,
                                "/api/bookings/*")
                        .authenticated()

                        // Admin AI specification generation.
                        // The Gemini API key remains server-side and is never
                        // returned to the browser.
                        .requestMatchers(
                                HttpMethod.POST,
                                "/api/admin/bikes/specifications/generate")
                        .hasAuthority("SCOPE_admin")

                        // Admin bike management
                        .requestMatchers(
                                HttpMethod.POST,
                                "/api/bikes",
                                "/api/bikes/upload")
                        .hasAuthority("SCOPE_admin")

                        .requestMatchers(
                                HttpMethod.PUT,
                                "/api/bikes/**")
                        .hasAuthority("SCOPE_admin")

                        .requestMatchers(
                                HttpMethod.DELETE,
                                "/api/bikes/**")
                        .hasAuthority("SCOPE_admin")

                        // Everything else requires authentication
                        .anyRequest()
                        .authenticated()
                )

                .oauth2ResourceServer(
                        oauth2 ->
                                oauth2.jwt(
                                        Customizer.withDefaults()));

        return http.build();
    }
}
