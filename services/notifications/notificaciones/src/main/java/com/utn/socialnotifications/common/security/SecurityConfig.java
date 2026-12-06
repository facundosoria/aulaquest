package com.utn.socialnotifications.common.security;

import com.utn.socialnotifications.common.web.SecurityProblems;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    /** Comma-separated Ant patterns served without authentication (public path of the service). */
    @Value("${app.security.public-path:/v3/api-docs/**,/swagger-ui/**,/swagger-ui.html,"
            + "/actuator/health/**,/error}")
    private String[] publicPaths;

    @Bean
    public FilterRegistrationBean<MailBounceTokenFilter> mailBounceTokenRegistration(final MailBounceTokenFilter filter) {
        FilterRegistrationBean<MailBounceTokenFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    @Bean
    public SecurityFilterChain chain(final HttpSecurity http, final GatewayIdentityFilter identityFilter,
                                     final MailBounceTokenFilter bounceTokenFilter) throws Exception {
        return http
                .csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .httpBasic(httpBasic -> httpBasic.disable())
                .formLogin(form -> form.disable())
                .addFilterBefore(identityFilter, UsernamePasswordAuthenticationFilter.class)
                .addFilterBefore(bounceTokenFilter, GatewayIdentityFilter.class)
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(publicPaths).permitAll()
                        .anyRequest().authenticated())
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint(entryPoint())
                        .accessDeniedHandler(accessDenied()))
                .build();
    }

    @Bean
    public UserDetailsService userDetailsService() {
        return username -> {
            throw new UsernameNotFoundException(username);
        };
    }

    private AccessDeniedHandler accessDenied() {
        return (request, response, exception) -> {
            Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
            boolean anonymous = authentication == null || !authentication.isAuthenticated()
                    || authentication instanceof AnonymousAuthenticationToken;
            int status = anonymous ? HttpServletResponse.SC_UNAUTHORIZED : HttpServletResponse.SC_FORBIDDEN;
            AccessDenialLog.denied(request, response, status);
            if (response.isCommitted()) {
                return;
            }
            SecurityProblems.write(anonymous, request, response);
        };
    }

    private AuthenticationEntryPoint entryPoint() {
        return (request, response, exception) -> {
            AccessDenialLog.denied(request, response, HttpServletResponse.SC_UNAUTHORIZED);
            if (response.isCommitted()) {
                return;
            }
            SecurityProblems.write(true, request, response);
        };
    }
}
