package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.configs.filters.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * Spring Security configuration that integrates with API Gateway
 * identity and header propagation.
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
@RequiredArgsConstructor
public class SecurityConfig {

    /**
     * Mapper writing the 401/403 bodies, like the REST layer: no naming
     * strategy, the DTO's explicit {@code @JsonProperty} names drive the wire.
     */
    private static final JsonMapper ERROR_MAPPER = JsonMapper.builder().build();

    /**
     * Filter that parses API Gateway identity headers.
     */
    private final GatewayIdentityFilter gatewayIdentityFilter;

    /**
     * Public API base path configured in application properties.
     */
    @Value("${app.api.public-path:/api/market/public}")
    private String publicPath;

    /**
     * Configures the security filter chain. The 401 and 403 answers use the
     * common {@link ErrorApiFactory} body (US-9515), so they carry
     * {@code code}, {@code params}, {@code errors}, {@code request_id} and a
     * zoned {@code timestamp}, with the same slugs, titles and details as before.
     *
     * @param http HttpSecurity builder
     * @return configured SecurityFilterChain
     * @throws IllegalStateException in case of configuration errors
     */
    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) {
        try {
            http
                    .csrf(AbstractHttpConfigurer::disable)
                    .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                    .authorizeHttpRequests(auth -> auth
                            .requestMatchers(publicPath + "/**").permitAll()
                            .requestMatchers("/actuator/health/**", "/actuator/info", "/actuator/prometheus").permitAll()
                            .requestMatchers("/swagger-ui/**", "/v3/api-docs/**", "/swagger-ui.html",
                                    "/api/market/swagger-ui/**", "/api/market/v3/api-docs/**",
                                    "/api/market/swagger-ui.html").permitAll()
                            .anyRequest().authenticated()
                    )
                    .addFilterBefore(gatewayIdentityFilter, UsernamePasswordAuthenticationFilter.class)
                    .exceptionHandling(e -> e
                            .authenticationEntryPoint((request, response, ex) -> writeProblem(request, response,
                                    "not-authenticated", HttpStatus.UNAUTHORIZED, MarketErrorCode.UNAUTHENTICATED,
                                    "Not authenticated", "The request does not contain validated identity headers."))
                            .accessDeniedHandler((request, response, ex) -> writeProblem(request, response,
                                    "access-denied", HttpStatus.FORBIDDEN, MarketErrorCode.FORBIDDEN,
                                    "Access denied", "You do not have permission for this operation.")));

            return http.build();
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to configure security filter chain", ex);
        }
    }

    /**
     * Writes a security problem with the common builder and the JSON mapper,
     * so {@code instance} is always escaped.
     *
     * @param request current request
     * @param response response to write
     * @param typeSlug relative error type slug
     * @param status HTTP status
     * @param code stable error code
     * @param title problem title kept from the previous body
     * @param detail problem detail kept from the previous body
     * @throws IOException when the body cannot be written
     */
    static void writeProblem(HttpServletRequest request, HttpServletResponse response, String typeSlug,
                             HttpStatus status, MarketErrorCode code, String title, String detail) throws IOException {
        ErrorApi body = ErrorApiFactory.build(typeSlug, status, code, Map.of(), detail, request);
        body.setTitle(title);
        response.setStatus(status.value());
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(ErrorApiFactory.PROBLEM_JSON_MEDIA_TYPE.toString());
        response.getWriter().write(ERROR_MAPPER.writeValueAsString(body));
    }
}
