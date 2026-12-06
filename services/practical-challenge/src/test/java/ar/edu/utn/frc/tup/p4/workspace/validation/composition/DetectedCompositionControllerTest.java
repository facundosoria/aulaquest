package ar.edu.utn.frc.tup.p4.workspace.validation.composition;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.authz.AuthzAutoConfiguration;
import ar.edu.utn.frc.tup.p4.composition.web.CompositionReadResponse.BaselineView;
import ar.edu.utn.frc.tup.p4.composition.web.ScaffoldPreviewResponse.ProposedFile;
import ar.edu.utn.frc.tup.p4.config.AuthzConfiguration;
import ar.edu.utn.frc.tup.p4.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.SecurityConfig;
import ar.edu.utn.frc.tup.p4.exceptions.EngineExceptionHandler;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeExceptionHandler;
import ar.edu.utn.frc.tup.p4.workspace.validation.composition.DetectedCompositionResponse.RoleQuestion;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.regex.Pattern;

/** Role gate and wire contract of the proposal of a composition from the detected projects. */
@WebMvcTest(DetectedCompositionController.class)
@ImportAutoConfiguration({SecurityFilterAutoConfiguration.class, AuthzAutoConfiguration.class})
@Import({EngineExceptionHandler.class, PracticalChallengeExceptionHandler.class, SecurityConfig.class,
        GatewayIdentityFilter.class, AuthzConfiguration.class})
class DetectedCompositionControllerTest {

    private static final String PROFESSOR_ID = "20000000-0000-4000-8000-000000000001";

    private static final String PATH = "/api/practical-challenge/challenges/c1/composition/detected-preview";

    private static final Pattern NOT_SNAKE = Pattern.compile("\"[a-z0-9_]*[A-Z][A-Za-z0-9_]*\"\\s*:");

    private static final String BODY = "{\"expected_refs\": [{\"ref\": \"refs/heads/main\", \"sha\": \"aaa\"},"
            + " {\"ref\": \"refs/heads/tests\", \"sha\": \"bbb\"}], \"draft\": {\"paths\": [\"pom.xml\"]},"
            + " \"choices\": [{\"root\": \"ui\", \"function\": \"FRONTEND\"}]}";

    @Autowired
    private MockMvc mockMvc;

    /** Enables the web security the production configuration builds on. */
    @TestConfiguration
    @EnableWebSecurity
    static class Wiring {
    }

    @MockitoBean
    private DetectedCompositionService detected;

    @Test
    void aProfessorGetsTheProposalInSnakeCaseWithNoStoreAndTheServiceReceivesTheCaller() throws Exception {
        when(detected.preview(eq("c1"), eq(PROFESSOR_ID), any())).thenReturn(new DetectedCompositionResponse(
                "NEEDS_CHOICES", new BaselineView("v1", "a".repeat(40), "b".repeat(40)), List.of(
                        new ProposedFile(".tpi/composition.json", "{}")),
                List.of(new RoleQuestion("ui", "FUNCTION", "Backend or frontend?", List.of("BACKEND", "FRONTEND"),
                        "FRONTEND")), List.of()));

        String json = mockMvc.perform(post(PATH).headers(user("PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                        .content(BODY))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, org.hamcrest.Matchers.containsString("no-store")))
                .andExpect(jsonPath("$.status").value("NEEDS_CHOICES"))
                .andExpect(jsonPath("$.baseline.main_sha").value("a".repeat(40)))
                .andExpect(jsonPath("$.proposed_files[0].path").value(".tpi/composition.json"))
                .andExpect(jsonPath("$.questions[0].suggested_option").value("FRONTEND"))
                .andReturn().getResponse().getContentAsString();

        assertThat(NOT_SNAKE.matcher(json).find()).as(json).isFalse();
        verify(detected).preview(eq("c1"), eq(PROFESSOR_ID), any());
    }

    @Test
    void studentsAnonymousCallersAndServicePrincipalsNeverReachTheService() throws Exception {
        mockMvc.perform(post(PATH).headers(user("STUDENT")).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().is4xxClientError());
        HttpHeaders service = new HttpHeaders();
        service.add(IdentityHeaders.PRINCIPAL_TYPE, "service");
        mockMvc.perform(post(PATH).headers(service).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().is4xxClientError());

        verifyNoInteractions(detected);
    }

    private static HttpHeaders user(String role) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, PROFESSOR_ID);
        headers.add(IdentityHeaders.USER_ROLES, role);
        headers.add(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        return headers;
    }
}
