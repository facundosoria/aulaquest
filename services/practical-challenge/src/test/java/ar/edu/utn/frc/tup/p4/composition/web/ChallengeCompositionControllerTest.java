package ar.edu.utn.frc.tup.p4.composition.web;

import ar.edu.utn.frc.tup.p4.composition.application.ComponentScaffoldService;
import ar.edu.utn.frc.tup.p4.composition.application.CompositionDraftValidationService;
import ar.edu.utn.frc.tup.p4.composition.application.CompositionReadService;
import ar.edu.utn.frc.tup.p4.composition.web.CompositionReadResponse.BaselineView;
import ar.edu.utn.frc.tup.p4.composition.web.ScaffoldPreviewResponse.DiagnosticView;
import ar.edu.utn.frc.tup.p4.authz.AuthzAutoConfiguration;
import ar.edu.utn.frc.tup.p4.config.AuthzConfiguration;
import ar.edu.utn.frc.tup.p4.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.SecurityConfig;
import ar.edu.utn.frc.tup.p4.exceptions.EngineExceptionHandler;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeExceptionHandler;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Role gate and emitted wire contract of the per-challenge composition read. */
@WebMvcTest(ChallengeCompositionController.class)
@ImportAutoConfiguration({SecurityFilterAutoConfiguration.class, AuthzAutoConfiguration.class})
@Import({EngineExceptionHandler.class, PracticalChallengeExceptionHandler.class, SecurityConfig.class,
        GatewayIdentityFilter.class, AuthzConfiguration.class})
class ChallengeCompositionControllerTest {

    private static final String PATH = "/api/practical-challenge/challenges/c1/composition";
    private static final Pattern NOT_SNAKE = Pattern.compile("\"[a-z0-9_]*[A-Z][A-Za-z0-9_]*\"\\s*:");

    @Autowired
    private MockMvc mockMvc;

    /** Enables the web security the production configuration builds on. */
    @TestConfiguration
    @EnableWebSecurity
    static class Wiring {
    }

    @MockitoBean
    private CompositionReadService reads;

    @MockitoBean
    private ComponentScaffoldService scaffolds;

    @MockitoBean
    private CompositionDraftValidationService drafts;

    @MockitoBean
    private ar.edu.utn.frc.tup.p4.composition.application.InitialCompositionService initials;

    private static final String INITIAL_BODY = "{\"expected_refs\": [{\"ref\": \"refs/heads/main\", \"sha\": \"aaa\"},"
            + " {\"ref\": \"refs/heads/tests\", \"sha\": \"bbb\"}], \"draft\": {\"paths\": [\"pom.xml\"]}}";

    @Test
    void initialPreviewIsProfessorOnlyAndReadsSnakeCase() throws Exception {
        when(initials.preview(eq("c1"), eq("20000000-0000-4000-8000-000000000001"), any())).thenReturn(new ScaffoldPreviewResponse("REJECTED",
                null, null, List.of(), List.of(), List.of()));

        mockMvc.perform(post(PATH + "/initial-preview").headers(user("STUDENT"))
                .contentType(MediaType.APPLICATION_JSON).content(INITIAL_BODY)).andExpect(status().isForbidden());
        mockMvc.perform(post(PATH + "/initial-preview").headers(user("PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON).content(INITIAL_BODY))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REJECTED"));

        org.mockito.Mockito.verify(initials).preview(eq("c1"), eq("20000000-0000-4000-8000-000000000001"), any());
        org.mockito.Mockito.verifyNoMoreInteractions(initials);
    }

    private static final String PREVIEW = PATH + "/scaffold-preview";

    private static final String PREVIEW_BODY = "{\"expected_refs\": [{\"ref\": \"refs/heads/main\", \"sha\": \"aaa\"},"
            + " {\"ref\": \"refs/heads/tests\", \"sha\": \"bbb\"}],"
            + " \"intent\": {\"technology_id\": \"angular\", \"function\": \"FRONTEND\", \"name\": \"web-2\","
            + " \"root_path\": \"components/web-2\"},"
            + " \"draft\": {\"composition_json\": \"{}\", \"paths\": [\"pom.xml\"]}}";

    private static HttpHeaders user(String role) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, "20000000-0000-4000-8000-000000000001");
        headers.add(IdentityHeaders.USER_ROLES, role);
        headers.add(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        return headers;
    }

    @Test
    void aProfessorReadsTheCompositionInSnakeCaseAndTheServiceReceivesTheCaller() throws Exception {
        when(reads.read("c1", "20000000-0000-4000-8000-000000000001")).thenReturn(new CompositionReadResponse("c1",
                new BaselineView("v1", "a".repeat(40), null), "ABSENT", null, null, null, false, null, null,
                List.of(), List.of(), List.of()));

        String json = mockMvc.perform(get(PATH).headers(user("PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.challenge_id").value("c1"))
                .andExpect(jsonPath("$.baseline.main_sha").value("a".repeat(40)))
                .andExpect(jsonPath("$.baseline.tests_sha").doesNotExist())
                .andExpect(jsonPath("$.status").value("ABSENT"))
                .andReturn().getResponse().getContentAsString();

        assertThat(NOT_SNAKE.matcher(json).find()).as(json).isFalse();
    }

    @Test
    void studentsAndAnonymousCallersNeverReachTheService() throws Exception {
        mockMvc.perform(get(PATH).headers(user("STUDENT"))).andExpect(status().isForbidden());
        mockMvc.perform(get(PATH)).andExpect(status().is4xxClientError());
        mockMvc.perform(post(PREVIEW).headers(user("STUDENT")).contentType(MediaType.APPLICATION_JSON)
                .content(PREVIEW_BODY)).andExpect(status().isForbidden());
        mockMvc.perform(post(PREVIEW).contentType(MediaType.APPLICATION_JSON).content(PREVIEW_BODY))
                .andExpect(status().is4xxClientError());

        mockMvc.perform(post(PATH + "/validate-draft").headers(user("STUDENT"))
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isForbidden());

        verifyNoInteractions(reads, scaffolds, drafts);
    }

    @Test
    void validateDraftReadsSnakeCaseAndEmitsBaselineCurrent() throws Exception {
        when(drafts.validate(eq("c1"), eq("20000000-0000-4000-8000-000000000001"), any())).thenReturn(new CompositionDraftValidationResponse(
                new BaselineView("v1", "a".repeat(40), null), false,
                new CompositionValidationResponse("INVALID", false, null, null, null, null, List.of(), List.of())));

        String json = mockMvc.perform(post(PATH + "/validate-draft").headers(user("PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"expected_refs\": [{\"ref\": \"refs/heads/main\", \"sha\": \"aaa\"}],"
                        + " \"composition_json\": \"{}\", \"evaluation_json\": null}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.baseline_current").value(false))
                .andExpect(jsonPath("$.validation.status").value("INVALID"))
                .andReturn().getResponse().getContentAsString();

        assertThat(NOT_SNAKE.matcher(json).find()).as(json).isFalse();
        ArgumentCaptor<CompositionDraftValidationRequest> sent =
                ArgumentCaptor.forClass(CompositionDraftValidationRequest.class);
        verify(drafts).validate(eq("c1"), eq("20000000-0000-4000-8000-000000000001"), sent.capture());
        assertThat(sent.getValue().compositionJson()).isEqualTo("{}");
        assertThat(sent.getValue().expectedRefs()).hasSize(1);
    }

    @Test
    void theScaffoldPreviewReadsSnakeCaseAndAnswersARefusalWithA200() throws Exception {
        when(scaffolds.preview(eq("c1"), eq("20000000-0000-4000-8000-000000000001"), any())).thenReturn(new ScaffoldPreviewResponse("REJECTED",
                new BaselineView("v1", "a".repeat(40), "b".repeat(40)), null, List.of(), List.of(),
                List.of(new DiagnosticView("BASELINE_STALE", null, null, "reload", true))));

        String json = mockMvc.perform(post(PREVIEW).headers(user("PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON).content(PREVIEW_BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"))
                .andExpect(jsonPath("$.diagnostics[0].code").value("BASELINE_STALE"))
                .andExpect(jsonPath("$.diagnostics[0].repairable").value(true))
                .andExpect(jsonPath("$.proposed_deleted_paths").isEmpty())
                .andExpect(jsonPath("$.template_source").doesNotExist())
                .andReturn().getResponse().getContentAsString();

        assertThat(NOT_SNAKE.matcher(json).find()).as(json).isFalse();
        ArgumentCaptor<ScaffoldPreviewRequest> sent = ArgumentCaptor.forClass(ScaffoldPreviewRequest.class);
        verify(scaffolds).preview(eq("c1"), eq("20000000-0000-4000-8000-000000000001"), sent.capture());
        assertThat(sent.getValue().intent().technologyId()).isEqualTo("angular");
        assertThat(sent.getValue().intent().rootPath()).isEqualTo("components/web-2");
        assertThat(sent.getValue().expectedRefs()).hasSize(2);
        assertThat(sent.getValue().draft().paths()).containsExactly("pom.xml");
    }
}
