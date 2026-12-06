package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.authz.AuthzAutoConfiguration;
import ar.edu.utn.frc.tup.p4.controllers.ErrorTypes;
import ar.edu.utn.frc.tup.p4.controllers.ProblemResponses;
import ar.edu.utn.frc.tup.p4.dtos.CourseErrorCodeDto;
import ar.edu.utn.frc.tup.p4.security.GatewayAuthenticationFilter;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.security.autoconfigure.actuate.web.servlet.EndpointRequest;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.net.URI;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Configures stateless authorization for identities validated by the API Gateway.
 */
@Configuration
@EnableMethodSecurity
@ImportAutoConfiguration(AuthzAutoConfiguration.class)
@SuppressWarnings("PMD.CommentSize")
public class SecurityConfig {

    /** Actuator endpoints open without identity: probes and metrics. */
    private static final String[] PUBLIC_ACTUATOR_ENDPOINTS = {"health", "info", "prometheus"};

    /** Logger for the trust-boundary warning at startup. */
    private static final Logger LOGGER = LoggerFactory.getLogger(SecurityConfig.class);

    /**
     * Builds the Actuator chain, evaluated before the application one.
     * Only health, info and prometheus stay open for probes and the
     * metrics scrape; any other endpoint is denied even if configuration
     * exposes it (env, beans, heapdump).
     * @param http Spring Security HTTP configuration
     * @return configured security filter chain for Actuator
     */
    @Bean
    @Order(Ordered.HIGHEST_PRECEDENCE)
    public SecurityFilterChain actuatorSecurityFilterChain(HttpSecurity http) {
        try {
            return http
                    .securityMatcher(EndpointRequest.toAnyEndpoint())
                    .csrf(AbstractHttpConfigurer::disable)
                    .sessionManagement(session ->
                            session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                    .httpBasic(AbstractHttpConfigurer::disable)
                    .formLogin(AbstractHttpConfigurer::disable)
                    .authorizeHttpRequests(requests -> requests
                            .requestMatchers(EndpointRequest.to(PUBLIC_ACTUATOR_ENDPOINTS)).permitAll()
                            .anyRequest().denyAll())
                    .build();
        } catch (Exception exception) {
            throw new IllegalStateException("Unable to configure Actuator security", exception);
        }
    }

    /**
     * Builds the application security filter chain.
     * @param http Spring Security HTTP configuration
     * @param objectMapper JSON serializer for security error responses
     * @param publicPath ruta publica tomada de app.api.public-path
     * @param gatewaySecret optional shared secret expected on gateway requests
     * @param environment active profiles, to warn when prod runs without the origin check
     * @return configured security filter chain
     */
    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, ObjectMapper objectMapper,
            @Value("${app.api.public-path}") String publicPath,
            @Value("${app.security.gateway-secret:${GATEWAY_SHARED_SECRET:}}") String gatewaySecret,
            Environment environment) {
        if (!StringUtils.hasText(gatewaySecret) && environment.matchesProfiles("prod")) {
            LOGGER.warn("Profile prod: the Gateway origin check is OFF because "
                    + "GATEWAY_SHARED_SECRET is empty (the Gateway sends none). "
                    + "Network isolation is the only trust boundary: do not expose "
                    + "this service's port outside the Gateway network.");
        }
        try {
            return http
                    .csrf(AbstractHttpConfigurer::disable)
                    .sessionManagement(session ->
                            session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                    .httpBasic(AbstractHttpConfigurer::disable)
                    .formLogin(AbstractHttpConfigurer::disable)
                    .authorizeHttpRequests(requests -> requests
                            // La ruta publica sale de app.api.public-path, nunca de un
                            // literal: si cambia el segmento, cambia sola.
                            .requestMatchers(publicPath, publicPath + "/**").permitAll()
                            // El dispatch ERROR no pasa por el filtro de identidad.
                            .requestMatchers("/error").permitAll()
                            // Documentacion: solo existe en dev (prod la apaga) y el
                            // gateway no la rutea.
                            .requestMatchers("/swagger-ui.html", "/swagger-ui/**",
                                    "/v3/api-docs/**").permitAll()
                            .anyRequest().authenticated())
                    .exceptionHandling(errors -> errors
                            .authenticationEntryPoint((request, response, exception) ->
                                    writeProblem(response, objectMapper, request, HttpStatus.UNAUTHORIZED,
                                            ErrorTypes.NOT_AUTHENTICATED,
                                            CourseErrorCodeDto.UNAUTHENTICATED.getValue(),
                                            "Authentication is required"))
                            .accessDeniedHandler((request, response, exception) ->
                                    writeProblem(response, objectMapper, request, HttpStatus.FORBIDDEN,
                                            ErrorTypes.ACCESS_DENIED,
                                            CourseErrorCodeDto.FORBIDDEN.getValue(),
                                            "Access is denied")))
                    .addFilterBefore(
                            new GatewayAuthenticationFilter(gatewaySecret),
                            AnonymousAuthenticationFilter.class)
                    .build();
        } catch (Exception exception) {
            throw new IllegalStateException("Unable to configure Spring Security", exception);
        }
    }

    private void writeProblem(HttpServletResponse response, ObjectMapper objectMapper,
                              HttpServletRequest request, HttpStatus status, URI type, String code,
                              String message) throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("type", type.toString());
        body.put("title", status.getReasonPhrase());
        body.put("status", status.value());
        body.put("detail", message);
        body.put("instance", request.getRequestURI());
        body.put("code", code);
        body.put("params", Map.of());
        body.put("errors", List.of());
        body.put("message", message);
        body.put("timestamp", DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(ProblemResponses.now()));
        String requestId = request.getHeader(IdentityHeaders.REQUEST_ID);
        if (requestId != null && !requestId.isBlank()) {
            body.put("request_id", requestId);
        }
        objectMapper.writeValue(response.getOutputStream(), body);
    }
}
