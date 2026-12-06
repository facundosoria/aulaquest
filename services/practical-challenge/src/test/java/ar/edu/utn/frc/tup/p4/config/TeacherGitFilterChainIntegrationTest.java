package ar.edu.utn.frc.tup.p4.config;

import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.TeacherGitAccessMode;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.TeacherGitChallengeAccess;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.TeacherGitChallengeAccessPort;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.TeacherGitCredentialPort;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.TeacherGitPrincipal;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity.TeacherGitActivityRecorder;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.web.TeacherGitAuthenticationFilter;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.web.TeacherGitRouteValidator;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Exercises the actual shared security chain, including the teacher filter order. */
@WebMvcTest(controllers = TeacherGitFilterChainIntegrationTest.RouteProbe.class,
        properties = "app.api.private-path=/private-test")
@ImportAutoConfiguration(SecurityFilterAutoConfiguration.class)
@Import({SecurityConfig.class, GatewayIdentityFilter.class,
        TeacherGitFilterChainIntegrationTest.FilterBeans.class,
        TeacherGitFilterChainIntegrationTest.RouteProbe.class})
class TeacherGitFilterChainIntegrationTest {

    private static final String REPOSITORY = "/private-test/challenges/challenge/git-local/repository.git";
    private static final String TOKEN = "test-only-opaque-credential";
    private static final String UPSTREAM = "https://github.com/course/template.git";

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private TeacherGitCredentialPort credentials;

    @MockitoBean
    private TeacherGitChallengeAccessPort challenges;

    @MockitoBean
    private TeacherGitActivityRecorder recorder;

    @TestConfiguration
    @EnableWebSecurity
    static class FilterBeans {
        @Bean
        TeacherGitAuthenticationFilter teacherFilter(TeacherGitCredentialPort credentials,
                TeacherGitChallengeAccessPort challenges, TeacherGitActivityRecorder recorder) {
            return new TeacherGitAuthenticationFilter(new TeacherGitRouteValidator("/private-test"),
                    credentials, challenges, recorder);
        }

        @Bean
        FilterRegistrationBean<TeacherGitAuthenticationFilter> teacherFilterRegistration(
                TeacherGitAuthenticationFilter filter) {
            FilterRegistrationBean<TeacherGitAuthenticationFilter> registration = new FilterRegistrationBean<>(filter);
            registration.setEnabled(false);
            return registration;
        }
    }

    @RestController
    static class RouteProbe {
        @GetMapping(REPOSITORY + "/info/refs")
        @PreAuthorize("hasAuthority('AUTHORING_GIT')")
        void advertise() {
            // Authentication is exercised without an upstream dependency.
        }

        @GetMapping("/private-test/professor-probe")
        @PreAuthorize("hasRole('PROFESSOR')")
        void professor() {
            // A Git credential must not authenticate an unrelated private route.
        }
    }

    @BeforeEach
    void authorizeOwner() {
        when(credentials.authenticate(TOKEN)).thenReturn(Optional.of(new TeacherGitPrincipal(
                UUID.randomUUID(), "professor", "challenge", "laptop", UPSTREAM,
                Instant.parse("2030-01-01T00:00:00Z"), TeacherGitAccessMode.READ_WRITE)));
        when(challenges.resolve("challenge", "professor")).thenReturn(Optional.of(
                new TeacherGitChallengeAccess("challenge", "professor", UPSTREAM, "template")));
    }

    @Test
    void validCredentialReplacesGatewayIdentityWithTheGitAuthority() throws Exception {
        mvc.perform(get(REPOSITORY + "/info/refs").queryParam("service", "git-upload-pack")
                .header("Authorization", basic())
                .header("X-Principal-Type", "user").header("X-User-Id", "gateway-user")
                .header("X-User-Roles", "PROFESSOR")
                .header(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001"))
                .andExpect(status().isOk());
    }

    @Test
    void professorGatewayIdentityCannotBypassTheGitCredential() throws Exception {
        mvc.perform(get(REPOSITORY + "/info/refs").queryParam("service", "git-upload-pack")
                .header("X-Principal-Type", "user").header("X-User-Id", "professor")
                .header("X-User-Roles", "PROFESSOR")
                .header(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void invalidatedCredentialIsRejectedEvenWithGatewayIdentity() throws Exception {
        when(credentials.authenticate(TOKEN)).thenReturn(Optional.empty());
        mvc.perform(get(REPOSITORY + "/info/refs").queryParam("service", "git-upload-pack")
                .header("Authorization", basic()).header("X-Principal-Type", "user")
                .header("X-User-Id", "professor").header("X-User-Roles", "PROFESSOR")
                .header(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void reboundRepositoryCannotUseTheOldCredential() throws Exception {
        when(challenges.resolve("challenge", "professor")).thenReturn(Optional.of(
                new TeacherGitChallengeAccess("challenge", "professor", "https://github.com/course/other.git",
                        "other")));
        mvc.perform(get(REPOSITORY + "/info/refs").queryParam("service", "git-upload-pack")
                .header("Authorization", basic())).andExpect(status().isForbidden());
    }

    @Test
    void gitCredentialDoesNotAuthenticateOtherPrivateRoutes() throws Exception {
        mvc.perform(get("/private-test/professor-probe").header("Authorization", basic()))
                .andExpect(status().isUnauthorized());
    }

    private static String basic() {
        return "Basic " + Base64.getEncoder().encodeToString(
                ("teacher-git:" + TOKEN).getBytes(StandardCharsets.UTF_8));
    }
}
