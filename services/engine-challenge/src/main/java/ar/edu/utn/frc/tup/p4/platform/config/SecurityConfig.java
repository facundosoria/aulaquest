package ar.edu.utn.frc.tup.p4.platform.config;

import ar.edu.utn.frc.tup.p4.platform.web.ProblemDetailsFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

/**
 * Stateless security configuration for the microservice.
 * <p>
 * The API Gateway validates incoming client JWT tokens and propagates caller identity
 * using trusted {@code X-User-Id} and {@code X-Roles} headers, which are converted into
 * Spring Security authentication tokens by {@link GatewayIdentityFilter}.
 * </p>
 * <p>
 * To prevent unauthenticated or unauthorized requests with malformed or empty payloads
 * from reaching Spring MVC's body argument resolution (which triggers 400 Bad Request
 * bean validation before method-level {@code @PreAuthorize} evaluation), sensitive mutating
 * routes enforce role constraints directly at the HTTP security filter chain level.
 * </p>
 */
@Configuration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@EnableMethodSecurity
@SuppressWarnings("PMD.CommentSize")
public class SecurityConfig {

    /** Public API paths. */
    private final String publicPath;

    /** Private API paths. */
    private final String privatePath;

    /** Attempts API paths. */
    private final String attemptsPath;

    /** Whether the HU04 development stubs are enabled (dev profile only). */
    private final boolean stubsEnabled;
    /** Whether the external authorization catalogue is enabled. */
    private final boolean authzEnabled;

    /**
     * Creates the security configuration.
     *
     * @param configuredPublicPath public endpoint prefix
     * @param configuredPrivatePath private endpoint prefix
     * @param configuredAttemptsPath attempts endpoint prefix
     * @param configuredStubsEnabled whether development stubs are enabled
     * @param authzMode authorization catalogue mode
     */
    public SecurityConfig(
            @Value("${app.api.public-path}") String configuredPublicPath,
            @Value("${app.api.private-path}") String configuredPrivatePath,
            @Value("${app.api.attempts-path}") String configuredAttemptsPath,
            @Value("${challenge.stubs.enabled:false}") boolean configuredStubsEnabled,
            @Value("${authz.mode:off}") String authzMode) {
        this.publicPath = configuredPublicPath;
        this.privatePath = configuredPrivatePath;
        this.attemptsPath = configuredAttemptsPath;
        this.stubsEnabled = configuredStubsEnabled;
        this.authzEnabled = "on".equalsIgnoreCase(authzMode);
    }

    /**
     * Security filter chain for the microservice.
     * @param http Spring Security configuration
     * @param identityFilter gateway identity filter
     * @param correctionSignatureFilter callback HMAC filter
     * @param problems RFC 9457 response writer
     * @param environment active deployment profiles
     * @return configured filter chain
     */
    @Bean
    SecurityFilterChain chain(
            HttpSecurity http,
            GatewayIdentityFilter identityFilter,
            CorrectionSignatureFilter correctionSignatureFilter,
            ProblemDetailsFactory problems, Environment environment) {
        try {
            return http.csrf(csrf -> csrf.disable())
                // FOLLOW-UP (demo-only): enables the DevCorsConfig source when
                // that bean exists (dev profile only). Without the bean this
                // is a no-op and CORS stays untouched. Delete this line with
                // DevCorsConfig once the Gateway resolves CORS centrally.
                .cors(Customizer.withDefaults())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .httpBasic(b -> b.disable())
                .formLogin(f -> f.disable())
                .addFilterBefore(identityFilter, UsernamePasswordAuthenticationFilter.class)
                .addFilterBefore(correctionSignatureFilter, UsernamePasswordAuthenticationFilter.class)
                .authorizeHttpRequests(a -> {
                        a.requestMatchers(publicPath, publicPath + "/**")
                        .permitAll()
                        .requestMatchers("/actuator/health/**", "/actuator/info", "/actuator/prometheus")
                        .permitAll()
                        .requestMatchers("/error")
                        .permitAll()
                        // Direct HMAC callback, never via the gateway: the gateway
                        // has no route for attempts-path, corrector calls it
                        // over the internal network. HMAC filter is sole auth.
                        .requestMatchers(attemptsPath + "/*/resultado")
                        .permitAll()
                        // Service-to-service AI evaluation forwarding requires MS role before body parsing
                        .requestMatchers(HttpMethod.POST, privatePath + "/attempts/*/ai-evaluation")
                        .hasRole("MS");
                        if (!authzEnabled) {
                            a.requestMatchers(HttpMethod.POST,
                                    privatePath + "/challenges/*/intentos/*/calificacion",
                                    privatePath + "/challenges/*/intentos/*/anulacion")
                                    .hasAnyRole("PROFESSOR", "ADMIN");
                        }
                        // FOLLOW-UP (demo-only, do not promote beyond develop):
                        // partially relaxes 60d7ce9 "restrict direct service
                        // endpoints" ONLY while the HU04 stubs are enabled (dev
                        // profile). Everywhere else the restriction stands.
                        // Delete this block together with the stubs when the
                        // Gateway fronts them.
                        if (stubsEnabled && environment.acceptsProfiles(Profiles.of("dev & !prod"))) {
                            a.requestMatchers(
                                    "/autorizaciones/apertura", "/api/roadmap/**", "/correccion/**", "/stubs/**")
                                    .permitAll();
                        }
                        a.anyRequest().authenticated();
                    })
                .exceptionHandling(e -> e.authenticationEntryPoint((rq, rs, ex) -> {
                            problems.write(rs, rq, HttpStatus.UNAUTHORIZED,
                                    "not-authenticated", "Not authenticated",
                                    "A valid identity is required for this request.");
                        })
                        .accessDeniedHandler((rq, rs, ex) -> {
                            problems.write(rs, rq, HttpStatus.FORBIDDEN,
                                    "access-denied", "Access denied",
                                    "You do not have permission for this operation.");
                        }))
                .build();
        } catch (Exception e) {
            throw new IllegalStateException("Security configuration failed", e);
        }
    }
}
