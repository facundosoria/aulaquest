package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.security.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.security.AccessDeniedResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

/**
 * Politica de acceso del microservicio.
 *
 * <p>Sin sesion y sin CSRF porque no hay: cada request trae su propia identidad
 * en los headers del gateway (DEC-08) y no guardamos nada entre una y otra. Por
 * la misma razon se apagan el formulario de login y el basic auth, que si no
 * Spring Security los levanta solo y contesta con una pantalla de login a un
 * microservicio que solo habla JSON.</p>
 *
 * <p>Queda abierto lo que tiene que estar abierto para operar: el health que
 * consulta Eureka y la documentacion del API. Todo lo demas pide identidad.</p>
 *
 * <p>Que rol hace falta para cada operacion no se decide aca sino en el metodo,
 * con {@code @PreAuthorize}: los paths salen de properties y un matcher por path
 * se desincronizaria del controller el dia que cambien.</p>
 */
@Configuration(proxyBeanMethods = false)
@EnableWebSecurity
@EnableMethodSecurity
public final class SecurityConfig {

    /**
     * Arma la cadena de filtros de seguridad.
     *
     * @param http             el builder que provee Spring Security
     * @param accessDenied quien contesta los 401 y 403 con el ErrorApi del resto del API
     * @param publicPath   el prefijo anonimo, {@code app.api.public-path}
     * @return la cadena configurada
     * @throws Exception si la configuracion no se puede construir
     */
    // throws Exception no es nuestro: es la firma de HttpSecurity.build().
    @SuppressWarnings("PMD.SignatureDeclareThrowsException")
    @Bean
    public SecurityFilterChain filterChain(final HttpSecurity http,
                                           final AccessDeniedResponse accessDenied,
                                           @Value("${app.api.public-path}") final String publicPath)
            throws Exception {
        return http
                .csrf(csrf -> csrf.disable())
                .formLogin(login -> login.disable())
                .httpBasic(basic -> basic.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(requests -> requests
                        // Que endpoints de actuator existen lo decide la lista de
                        // exposicion (hoy health, info y prometheus), no la seguridad. El resto
                        // ya responde 404, y HealthEndpointTest cuida que siga asi.
                        // Ademas Eureka consulta el health sin headers de identidad.
                        .requestMatchers("/actuator/**").permitAll()
                        // El mismo prefijo que el gateway deja pasar sin token.
                        .requestMatchers(publicPath + "/**").permitAll()
                        .anyRequest().authenticated())
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(accessDenied)
                        .accessDeniedHandler(accessDenied))
                .addFilterBefore(new GatewayIdentityFilter(), UsernamePasswordAuthenticationFilter.class)
                .build();
    }
}
