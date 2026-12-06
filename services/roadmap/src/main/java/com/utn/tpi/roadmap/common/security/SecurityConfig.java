package com.utn.tpi.roadmap.common.security;

import ar.edu.utn.frc.tup.p4.authz.AuthzAutoConfiguration;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.tpi.roadmap.common.organization.OrganizationContextFilter;
import com.utn.tpi.roadmap.common.web.RoadmapAuthzErrorResponder;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpMethod;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;

/**
 * Autorización con {@code @PreAuthorize}; sin sesión ni login propio.
 */
@Configuration
@EnableMethodSecurity
@ImportAutoConfiguration(AuthzAutoConfiguration.class)
@SuppressWarnings("PMD.CommentSize")
public class SecurityConfig {

    /**
     * Provides Roadmap's error contract for starter authorization failures.
     * @return error responder
     */
    @Bean
    @Primary
    public RoadmapAuthzErrorResponder authzErrorResponder() {
        return new RoadmapAuthzErrorResponder();
    }

    /** Security filter chain using Gateway identity headers.
     * @param http builder de seguridad
     * @param publicPath prefijo público ({@code app.api.public-path})
     * @param privatePath prefijo de los endpoints de negocio
     * @param objectMapper JSON mapper for security errors
     * @param authzErrorResponder Roadmap authorization error writer
     * @return la cadena de filtros
     */
    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http,
                                                   @Value("${app.api.public-path}") String publicPath,
                                                   @Value("${app.api.private-path}") String privatePath,
                                                   ObjectMapper objectMapper,
                                                   RoadmapAuthzErrorResponder authzErrorResponder) {
        ProblemJsonSecurityHandlers problemJsonHandlers = new ProblemJsonSecurityHandlers(objectMapper);
        return http
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .addFilterBefore(new GatewayHeadersFilter(), AnonymousAuthenticationFilter.class)
                        .addFilterAfter(new OrganizationContextFilter(authzErrorResponder, objectMapper),
                        GatewayHeadersFilter.class)
                .authorizeHttpRequests(a -> a
                        .requestMatchers("/actuator/**", "/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html",
                                publicPath + "/**").permitAll()
                        .requestMatchers(HttpMethod.GET,
                                privatePath + "/courses/*/students/*/nodes/*/eligibility")
                        .access((authentication, context) ->
                                new AuthorizationDecision(canReadGate(authentication.get())))
                        .requestMatchers(HttpMethod.GET,
                                privatePath + "/courses/*/students/*/health")
                        .access((authentication, context) -> new AuthorizationDecision(
                                canReadStudentHealth(authentication.get())))
                        .requestMatchers(HttpMethod.GET, privatePath + "/courses/*/progress",
                                privatePath + "/roadmaps/*/progress")
                        .access((authentication, context) ->
                                new AuthorizationDecision(canReadCohortProgress(authentication.get())))
                        .requestMatchers(HttpMethod.GET, privatePath + "/courses/*/challenges/*/window")
                        .access((authentication, context) ->
                                new AuthorizationDecision(canReadChallengeWindow(authentication.get())))
                        .requestMatchers(HttpMethod.PUT, privatePath + "/students/me/robot-skin")
                        .access((authentication, context) -> new AuthorizationDecision(
                                authentication.get().getPrincipal() instanceof java.util.UUID))
                        .requestMatchers(HttpMethod.GET, privatePath + "/students/*/robot-skin")
                        .access((authentication, context) -> new AuthorizationDecision(
                                isServiceWithScope(authentication.get(), RoadmapServiceScopes.ROBOT_SKIN_READ)))
                        .requestMatchers(HttpMethod.PUT, privatePath + "/students/*/robot-skin")
                        .access((authentication, context) -> new AuthorizationDecision(
                                isServiceWithScope(authentication.get(), RoadmapServiceScopes.ROBOT_SKIN_WRITE)))
                        .requestMatchers(privatePath + "/**")
                        .access((authentication, context) -> new AuthorizationDecision(
                                authentication.get().getPrincipal() instanceof java.util.UUID))
                        .anyRequest().authenticated())
                .exceptionHandling(e -> e
                        .authenticationEntryPoint(problemJsonHandlers)
                        .accessDeniedHandler(problemJsonHandlers))
                .build();
    }

    /**
     * Rutas solo de servicio: una persona nunca pasa, aunque tenga el permiso.
     * @param authentication identidad del Gateway
     * @param scope scope dedicado de la ruta
     * @return true si es un servicio con ese scope
     */
    private static boolean isServiceWithScope(Authentication authentication, String scope) {
        return authentication.getPrincipal() instanceof ServiceIdentity service
                && hasScope(service.scopes(), scope);
    }

    /**
     * Gate: solo un servicio con el scope dedicado. El Motor ya lo envía.
     * @param authentication identidad del Gateway
     * @return true si puede evaluar elegibilidad
     */
    private static boolean canReadGate(Authentication authentication) {
        Object principal = authentication.getPrincipal();
        return principal instanceof ServiceIdentity service
                && hasScope(service.scopes(), RoadmapServiceScopes.GATE_READ);
    }

    /**
     * Progreso agregado: servicio con el scope, o un usuario autenticado. El
     * ownership de las personas lo valida {@code ProgressController}.
     * @param authentication identidad del Gateway
     * @return true si puede intentar leer
     */
    private static boolean canReadCohortProgress(Authentication authentication) {
        Object principal = authentication.getPrincipal();
        if (principal instanceof ServiceIdentity service) {
            return hasScope(service.scopes(), RoadmapServiceScopes.PROGRESS_READ);
        }
        return principal instanceof java.util.UUID;
    }

    /**
     * Salud individual: permite usuarios identificados (la autorización fina
     * por rol/ownership está en el controller) o un servicio con scope dedicado.
     * @param authentication identidad del Gateway
     * @return si puede intentar la lectura
     */
    private static boolean canReadStudentHealth(Authentication authentication) {
        Object principal = authentication.getPrincipal();
        if (principal instanceof ServiceIdentity service) {
            return hasScope(service.scopes(), RoadmapServiceScopes.HEALTH_READ);
        }
        return principal instanceof java.util.UUID;
    }

    /**
     * Ventana de fechas de un desafío: servicio con scope o usuario.
     * @param authentication identidad del Gateway
     * @return true si puede intentar leer
     */
    private static boolean canReadChallengeWindow(Authentication authentication) {
        Object principal = authentication.getPrincipal();
        if (principal instanceof ServiceIdentity service) {
            return hasScope(service.scopes(), RoadmapServiceScopes.RESTRICTIONS_READ);
        }
        return principal instanceof java.util.UUID;
    }

    /**
     * {@code X-Service-Scopes} trae los scopes separados por coma.
     * @param scopes valor crudo del header
     * @param scope scope buscado
     * @return true si está informado
     */
    private static boolean hasScope(String scopes, String scope) {
        return scopes != null && java.util.Arrays.stream(scopes.split(","))
                .map(String::trim)
                .anyMatch(scope::equals);
    }
}
