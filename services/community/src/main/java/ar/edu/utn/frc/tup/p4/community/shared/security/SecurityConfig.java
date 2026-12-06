package ar.edu.utn.frc.tup.p4.community.shared.security;

import ar.edu.utn.frc.tup.p4.community.shared.exceptions.ErrorCode;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.ErrorTypes;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.ProblemJson;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

/**
 * Stateless chain behind the gateway (DEC-08: no JWT validation here). Public
 * routes come from {@code app.api.public-path}, never a literal; 401/403 are
 * application/problem+json. Listing the bare public path next to its {@code /**}
 * form is belt-and-braces.
 */
@Configuration(proxyBeanMethods = false)
@EnableMethodSecurity
public class SecurityConfig {

    /**
     * Builds the security filter chain.
     * @param http Spring Security builder
     * @param identityFilter filter that reads the gateway identity headers
     * @param publicPath anonymous prefix, from configuration
     * @return the configured filter chain
     * @throws Exception if Spring cannot build the chain
     */
    // HttpSecurity.build() declares throws Exception; the signature is not ours.
    @SuppressWarnings("PMD.SignatureDeclareThrowsException")
    @Bean
    SecurityFilterChain chain(final HttpSecurity http, final GatewayIdentityFilter identityFilter,
            @Value("${app.api.public-path}") final String publicPath) throws Exception {
        return http
                .csrf(csrf -> csrf.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .httpBasic(b -> b.disable())
                .formLogin(f -> f.disable())
                .addFilterBefore(identityFilter, UsernamePasswordAuthenticationFilter.class)
                .authorizeHttpRequests(a -> a
                        .requestMatchers(publicPath, publicPath + "/**").permitAll()
                        .requestMatchers("/actuator/health/**").permitAll()
                        .requestMatchers("/actuator/prometheus").permitAll()
                        .requestMatchers("/error").permitAll()
                        // Only served in dev: application-prod.properties disables springdoc.
                        .requestMatchers("/v3/api-docs/**", "/swagger-ui.html", "/swagger-ui/**").permitAll()
                        .anyRequest().authenticated())
                .exceptionHandling(e -> e
                        .authenticationEntryPoint((request, response, ex) -> {
                            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                            response.setContentType("application/problem+json");
                            response.getWriter().write(ProblemJson.body(ErrorTypes.NOT_AUTHENTICATED,
                                    ErrorCode.UNAUTHORIZED, HttpStatus.UNAUTHORIZED, "Not authenticated",
                                    "The request does not contain validated identity headers.",
                                    request.getRequestURI()));
                        })
                        .accessDeniedHandler((request, response, ex) -> {
                            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
                            response.setContentType("application/problem+json");
                            response.getWriter().write(ProblemJson.body(ErrorTypes.ACCESS_DENIED,
                                    ErrorCode.FORBIDDEN, HttpStatus.FORBIDDEN, "Access denied",
                                    "You do not have permission for this operation.",
                                    request.getRequestURI()));
                        }))
                .build();
    }
}
