package ar.edu.utn.frc.tup.p4.config;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.web.servlet.MockMvc;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The new profile routes stay private and are never opened by the desktop exchange exception. */
@WebMvcTest(controllers = TeacherGitProfileSecurityTest.ProfileProbe.class,
        properties = "app.api.private-path=/private-test")
@ImportAutoConfiguration(SecurityFilterAutoConfiguration.class)
@Import({SecurityConfig.class, GatewayIdentityFilter.class, TeacherGitProfileSecurityTest.ProfileProbe.class})
class TeacherGitProfileSecurityTest {

    private static final String AUTHORIZATIONS = "/private-test/git-local/authorizations";
    private static final String ACTIVITY = "/private-test/git-local/activity";

    @Autowired
    private MockMvc mvc;

    @TestConfiguration
    @EnableWebSecurity
    static class SecuritySlice {
    }

    @RestController
    static class ProfileProbe {
        @GetMapping("/private-test/git-local/authorizations")
        java.util.List<String> authorizations() {
            return java.util.List.of();
        }

        @GetMapping("/private-test/git-local/activity")
        java.util.List<String> activity() {
            return java.util.List.of();
        }
    }

    @Test
    void profileRoutesRequireATrustedPersonIdentity() throws Exception {
        mvc.perform(get(AUTHORIZATIONS))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"));
        mvc.perform(get(ACTIVITY))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"));
    }

    @Test
    void teacherGitBasicCredentialDoesNotAuthenticateProfileRoutes() throws Exception {
        String basic = "Basic " + Base64.getEncoder().encodeToString(
                "teacher-git:opaque".getBytes(StandardCharsets.UTF_8));
        mvc.perform(get(AUTHORIZATIONS).header("Authorization", basic)).andExpect(status().isUnauthorized());
        mvc.perform(get(ACTIVITY).header("Authorization", basic)).andExpect(status().isUnauthorized());
    }

    @Test
    void gatewayPersonReachesOnlyThePrivateRoute() throws Exception {
        mvc.perform(get(AUTHORIZATIONS)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, "professor-1")
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .header(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001"))
                .andExpect(status().isOk());
        mvc.perform(get(AUTHORIZATIONS)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/practical-challenge/git-local/authorizations"))
                .andExpect(status().isUnauthorized());
    }
}
