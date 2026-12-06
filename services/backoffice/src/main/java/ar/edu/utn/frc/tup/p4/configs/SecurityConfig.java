package ar.edu.utn.frc.tup.p4.configs;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

/**
 * Borde de seguridad del Backoffice (US-03 T1).
 * El Gateway de T01 autentica y propaga headers de confianza; este
 * microservicio solo autoriza localmente con @PreAuthorize sobre el rol
 * ya validado. Nunca valida firmas ni expiracion de JWT.
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
@EnableConfigurationProperties(GatewayTrustProperties.class)
@RequiredArgsConstructor
public class SecurityConfig {

    /** Parametros de verificacion de origen del Gateway. */
    private final GatewayTrustProperties gatewayTrustProperties;

    /**
     * Declara la cadena de filtros del borde de seguridad.
     * @param http el builder de configuracion HTTP de Spring Security.
     * @param objectMapper serializador para responder ErrorApi.
     * @param publicPath anonymous prefix of the API Gateway contract v3, read
     *     from app.api.public-path; its default is the contract value.
     * @return la cadena de filtros configurada.
     */
    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, ObjectMapper objectMapper,
            @Value("${app.api.public-path:/api/backoffice/public}") String publicPath) {
        ErrorApiSecurityHandler securityHandler = new ErrorApiSecurityHandler(objectMapper);
        try {
            http
                    .csrf(csrf -> csrf.disable())
                    .sessionManagement(session ->
                            session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                    .authorizeHttpRequests(auth -> auth
                            .requestMatchers("/ping", publicPath + "/**").permitAll()
                            .requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
                            .requestMatchers("/actuator/info").permitAll()
                            // The scraper sends no Gateway headers.
                            // /actuator/** never leaves by the public port.
                            .requestMatchers("/actuator/prometheus").permitAll()
                            .requestMatchers("/v3/api-docs", "/v3/api-docs/**").permitAll()
                            .requestMatchers("/swagger-ui.html", "/swagger-ui/**").permitAll()
                            .anyRequest().authenticated())
                    .exceptionHandling(exceptions -> exceptions
                            .authenticationEntryPoint(securityHandler)
                            .accessDeniedHandler(securityHandler))
                    .addFilterBefore(new GatewayAuthenticationFilter(gatewayTrustProperties),
                            UsernamePasswordAuthenticationFilter.class);
            return http.build();
        } catch (Exception buildException) {
            throw new IllegalStateException("Could not build the security filter chain", buildException);
        }
    }
}
