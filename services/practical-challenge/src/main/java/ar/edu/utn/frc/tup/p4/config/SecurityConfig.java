package ar.edu.utn.frc.tup.p4.config;

import ar.edu.utn.frc.tup.p4.assessment.git.web.GitProxyAuthenticationFilter;
import ar.edu.utn.frc.tup.p4.assessment.session.web.AssessmentGatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.demo.DemoCorsConfigurationSource;
import ar.edu.utn.frc.tup.p4.demo.DemoIdentityFilter;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.ProblemResponses;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.web.TeacherGitAuthenticationFilter;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/**
 * Stateless, no CSRF/basic/form. The public paths come from
 * `${app.api.public-path}` via @Value, NEVER literal. 401/403 in
 * application/problem+json with `type`. DEC-08: there is NO
 * `.oauth2ResourceServer(...)`. The gateway validates the JWT.
 */
@Configuration
@EnableMethodSecurity
@SuppressWarnings("PMD.CommentSize")
public class SecurityConfig {

    /** Serializes the 401/403 bodies written outside of Spring MVC. */
    private static final JsonMapper PROBLEM_MAPPER = JsonMapper.builder().build();

    /** Public prefix configured by the application. */
    private final String publicPath;

    /** Private prefix containing the desktop bootstrap exchange. */
    private final String privatePath;

    /**
     * Creates the security policy for the configured API prefixes.
     * @param configuredPublicPath public API prefix
     * @param configuredPrivatePath private API prefix
     */
    public SecurityConfig(@Value("${app.api.public-path}") String configuredPublicPath,
            @Value("${app.api.private-path}") String configuredPrivatePath) {
        this.publicPath = configuredPublicPath;
        this.privatePath = configuredPrivatePath;
    }

    /**
     * Resolves optional security filters for runtime features and narrow web slices.
     * @param demoIdentityFilter the demo principal filter, when demo mode is enabled
     * @param demoCors the demo CORS policy, when demo mode is enabled
     * @param assessmentIdentityFilter gateway assessment identity for private routes
     * @param gitProxyFilter assessment Git proxy authentication filter
     * @param teacherGitFilter teacher Git route authentication filter
     * @return the optional filters available in this application context
     */
    @Bean
    OptionalSecurityFilters optionalSecurityFilters(
            ObjectProvider<DemoIdentityFilter> demoIdentityFilter,
            ObjectProvider<DemoCorsConfigurationSource> demoCors,
            ObjectProvider<AssessmentGatewayIdentityFilter> assessmentIdentityFilter,
            ObjectProvider<GitProxyAuthenticationFilter> gitProxyFilter,
            ObjectProvider<TeacherGitAuthenticationFilter> teacherGitFilter) {
        return new OptionalSecurityFilters(demoIdentityFilter, demoCors, assessmentIdentityFilter,
                gitProxyFilter, teacherGitFilter);
    }

    /**
     * Builds the service security chain.
     * @param http Spring Security builder
     * @param identityFilter filter that translates the gateway headers
     * @param organizationRequestFilter verifies the requested tenant against the authenticated identity
     * @param optionalFilters optional feature filters available in this application context
     * @return the ready-to-use filter chain
     */
    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, GatewayIdentityFilter identityFilter,
            OrganizationRequestFilter organizationRequestFilter, OptionalSecurityFilters optionalFilters) {
        try {
            http.addFilterBefore(identityFilter, UsernamePasswordAuthenticationFilter.class);
            http.addFilterAfter(organizationRequestFilter, GatewayIdentityFilter.class);
            optionalFilters.demoIdentityFilter()
                    .ifAvailable(filter -> http.addFilterBefore(filter, GatewayIdentityFilter.class));
            optionalFilters.demoCors().ifAvailable(source -> http.cors(cors -> cors.configurationSource(source)));
            optionalFilters.assessmentIdentityFilter()
                    .ifAvailable(filter -> http.addFilterAfter(filter, OrganizationRequestFilter.class));
            optionalFilters.gitProxyFilter()
                    .ifAvailable(filter -> http.addFilterBefore(filter, GatewayIdentityFilter.class));
            optionalFilters.teacherGitFilter()
                    .ifAvailable(filter -> http.addFilterAfter(filter, OrganizationRequestFilter.class));
            return http
                    .csrf(csrf -> csrf.disable())
                    .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                    .httpBasic(b -> b.disable())
                    .formLogin(f -> f.disable())
                    .authorizeHttpRequests(a -> a
                            .requestMatchers(HttpMethod.POST,
                                    privatePath + "/git-local/bootstrap/exchange").permitAll()
                            .requestMatchers(publicPath, publicPath + "/**").permitAll()
                            .requestMatchers("/v3/api-docs", "/v3/api-docs/**",
                                    "/swagger-ui/**", "/swagger-ui.html").permitAll()
                            .requestMatchers("/actuator/health/**").permitAll()
                            .requestMatchers("/actuator/prometheus").permitAll()
                            .requestMatchers("/error").permitAll()
                            .anyRequest().authenticated())
                    .exceptionHandling(e -> e
                            .authenticationEntryPoint((request, response, ex) -> writeProblem(response,
                                    HttpStatus.UNAUTHORIZED, PracticalErrorCode.UNAUTHENTICATED, "unauthenticated",
                                    "Unauthenticated", "The request does not carry validated identity headers."))
                            .accessDeniedHandler((request, response, ex) -> writeProblem(response,
                                    HttpStatus.FORBIDDEN, PracticalErrorCode.FORBIDDEN, "access-denied",
                                    "Access denied", "You do not have permission for this operation.")))
                    .build();
        } catch (Exception e) {
            throw new IllegalStateException("Could not build the SecurityFilterChain", e);
        }
    }

    record OptionalSecurityFilters(ObjectProvider<DemoIdentityFilter> demoIdentityFilter,
                                   ObjectProvider<DemoCorsConfigurationSource> demoCors,
                                   ObjectProvider<AssessmentGatewayIdentityFilter> assessmentIdentityFilter,
                                   ObjectProvider<GitProxyAuthenticationFilter> gitProxyFilter,
                                   ObjectProvider<TeacherGitAuthenticationFilter> teacherGitFilter) {
    }

    private static void writeProblem(HttpServletResponse response, HttpStatus status, PracticalErrorCode code,
            String typeSlug, String title, String detail) throws IOException {
        ErrorApi body = ProblemResponses.body(status, code, typeSlug, title, detail, Map.of(), List.of());
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write(PROBLEM_MAPPER.writeValueAsString(body));
    }
}
