package ar.edu.utn.frc.tup.p4.refactoring.web;

import ar.edu.utn.frc.tup.p4.authz.AuthzAutoConfiguration;
import ar.edu.utn.frc.tup.p4.config.AuthzConfiguration;
import ar.edu.utn.frc.tup.p4.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.SecurityConfig;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeExceptionHandler;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringBaselineException;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringBaselineService;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringBaselineView;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringPreviewService;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringPreviewView;
import ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineReasonCategory;
import ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Instant;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(RefactoringBaselineController.class)
@ImportAutoConfiguration({SecurityFilterAutoConfiguration.class, AuthzAutoConfiguration.class})
@Import({PracticalChallengeExceptionHandler.class, SecurityConfig.class, GatewayIdentityFilter.class, AuthzConfiguration.class})
class RefactoringBaselineControllerTest {

    private static final String CHALLENGE = "challenge-1";
    private static final String PREVIEW = "00000000-0000-0000-0000-000000000002";
    private static final String CALLER = "10000000-0000-4000-8000-000000000001";
    private static final String PATH = "/api/practical-challenge/challenges/" + CHALLENGE
            + "/refactoring-baseline";
    private static final String PREVIEW_BODY = """
            {"files":[{"path":"src/main/java/ar/edu/utn/Main.java","content":"class Main {}"}]}
            """;

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private RefactoringBaselineService service;

    @MockitoBean
    private RefactoringPreviewService previews;

    @TestConfiguration
    @EnableWebSecurity
    static class WebSecuritySliceConfig {
    }

    @Test
    void returnsTheLatestBaseline() throws Exception {
        when(service.latest(CHALLENGE, CALLER)).thenReturn(RefactoringBaselineView.builder()
                .baselineId("00000000-0000-0000-0000-000000000001")
                .status(BaselineStatus.READY).templateCommitSha("a".repeat(40)).testsCommitSha("b".repeat(40))
                .failingTests(List.of()).passingTests(List.of("T#a")).requestedAt(Instant.now()).build());

        mockMvc.perform(asProfessor(get(PATH)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.baseline_id").value("00000000-0000-0000-0000-000000000001"))
                .andExpect(jsonPath("$.status").value("READY"));
    }

    @Test
    void exposesTheStableReasonCategoryOfATerminalRun() throws Exception {
        when(service.latest(CHALLENGE, CALLER)).thenReturn(RefactoringBaselineView.builder()
                .baselineId("00000000-0000-0000-0000-000000000004")
                .status(BaselineStatus.INVALID).templateCommitSha("a".repeat(40)).testsCommitSha("b".repeat(40))
                .failingTests(List.of()).passingTests(List.of()).reason("omitted")
                .reasonCategory(BaselineReasonCategory.OMITTED_TESTS).requestedAt(Instant.now()).build());

        mockMvc.perform(asProfessor(get(PATH)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reason_category").value("OMITTED_TESTS"));
    }

    @Test
    void requestsANewBaselineRun() throws Exception {
        when(service.rerun(CHALLENGE, CALLER)).thenReturn(RefactoringBaselineView.builder()
                .baselineId("00000000-0000-0000-0000-000000000003")
                .status(BaselineStatus.PENDING).templateCommitSha("a".repeat(40)).testsCommitSha("b".repeat(40))
                .failingTests(List.of()).passingTests(List.of()).requestedAt(Instant.now()).build());

        mockMvc.perform(asProfessor(post(PATH + "/runs")))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.baseline_id").value("00000000-0000-0000-0000-000000000003"))
                .andExpect(jsonPath("$.status").value("PENDING"));
    }

    @Test
    void requestsAnEditorPreview() throws Exception {
        when(previews.request(eq(CHALLENGE), eq(CALLER), any(), any())).thenReturn(previewView(BaselineStatus.PENDING));

        mockMvc.perform(asProfessor(post(PATH + "/previews")).contentType(MediaType.APPLICATION_JSON)
                        .content(PREVIEW_BODY))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.preview_id").value(PREVIEW))
                .andExpect(jsonPath("$.status").value("PENDING"));
    }

    /**
     * The body the frontend really sends: its camelCase testSource reaches this API as snake_case
     * through the case-converter interceptor, with the lower-case wire value (see practical-challenges.wire.spec.ts).
     */
    @Test
    void aDraftPreviewRequestFromTheFrontendRunsTheDraftTests() throws Exception {
        when(previews.request(eq(CHALLENGE), eq(CALLER), any(), eq(ar.edu.utn.frc.tup.p4.bugfix.domain.PreviewTestSource.DRAFT)))
                .thenReturn(previewView(BaselineStatus.PENDING));

        mockMvc.perform(asProfessor(post(PATH + "/previews")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"files\":[{\"path\":\"Main.java\",\"content\":\"class Main {}\"}],\"test_source\":\"draft\"}"))
                .andExpect(status().isAccepted());

        org.mockito.Mockito.verify(previews).request(eq(CHALLENGE), eq(CALLER), any(),
                eq(ar.edu.utn.frc.tup.p4.bugfix.domain.PreviewTestSource.DRAFT));
    }

    @Test
    void aPreviewRequestWithoutATestSourceKeepsRunningTheSavedTests() throws Exception {
        when(previews.request(eq(CHALLENGE), eq(CALLER), any(), eq(ar.edu.utn.frc.tup.p4.bugfix.domain.PreviewTestSource.SAVED)))
                .thenReturn(previewView(BaselineStatus.PENDING));

        mockMvc.perform(asProfessor(post(PATH + "/previews")).contentType(MediaType.APPLICATION_JSON)
                        .content(PREVIEW_BODY))
                .andExpect(status().isAccepted());

        org.mockito.Mockito.verify(previews).request(eq(CHALLENGE), eq(CALLER), any(),
                eq(ar.edu.utn.frc.tup.p4.bugfix.domain.PreviewTestSource.SAVED));
    }

    @Test
    void returnsAnEditorPreviewStatus() throws Exception {
        when(previews.get(CHALLENGE, PREVIEW, CALLER)).thenReturn(previewView(BaselineStatus.READY));

        mockMvc.perform(asProfessor(get(PATH + "/previews/" + PREVIEW)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.preview_id").value(PREVIEW))
                .andExpect(jsonPath("$.status").value("READY"));
    }

    @Test
    void mapsAnUnknownPreviewToItsNotFoundCode() throws Exception {
        when(previews.get(CHALLENGE, PREVIEW, CALLER)).thenThrow(new RefactoringBaselineException(
                HttpStatus.NOT_FOUND, PracticalErrorCode.PRACTICAL_REFACTORING_PREVIEW_NOT_FOUND, "missing"));

        mockMvc.perform(asProfessor(get(PATH + "/previews/" + PREVIEW)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PRACTICAL_REFACTORING_PREVIEW_NOT_FOUND"));
    }

    @Test
    void mapsAnInvalidDraftToABadRequestWithItsCode() throws Exception {
        when(previews.request(eq(CHALLENGE), eq(CALLER), any(), any())).thenThrow(new RefactoringBaselineException(
                HttpStatus.BAD_REQUEST, PracticalErrorCode.PRACTICAL_REFACTORING_PREVIEW_INVALID, "invalid draft"));

        mockMvc.perform(asProfessor(post(PATH + "/previews")).contentType(MediaType.APPLICATION_JSON)
                        .content(PREVIEW_BODY))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PRACTICAL_REFACTORING_PREVIEW_INVALID"));
    }

    @Test
    void rejectsAnEmptyPreviewBody() throws Exception {
        mockMvc.perform(asProfessor(post(PATH + "/previews")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"files\":[]}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void mapsADomainRefusalToItsConflict() throws Exception {
        when(service.latest(any(), any())).thenThrow(new RefactoringBaselineException(HttpStatus.CONFLICT,
                PracticalErrorCode.PRACTICAL_REFACTORING_BASELINE_NOT_READY, "not ready"));

        mockMvc.perform(asProfessor(get(PATH)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PRACTICAL_REFACTORING_BASELINE_NOT_READY"));
    }

    @Test
    void refusesACallerWithoutTheProfessorRole() throws Exception {
        mockMvc.perform(asStudent(get(PATH))).andExpect(status().isForbidden());
        mockMvc.perform(asStudent(post(PATH + "/runs"))).andExpect(status().isForbidden());
        mockMvc.perform(asStudent(post(PATH + "/previews")).contentType(MediaType.APPLICATION_JSON)
                .content(PREVIEW_BODY)).andExpect(status().isForbidden());

        verifyNoInteractions(service, previews);
    }

    private static RefactoringPreviewView previewView(BaselineStatus status) {
        return RefactoringPreviewView.builder()
                .previewId(PREVIEW)
                .status(status)
                .failingTests(List.of())
                .passingTests(List.of())
                .requestedAt(Instant.now())
                .build();
    }

    private static MockHttpServletRequestBuilder asProfessor(MockHttpServletRequestBuilder request) {
        return asUser(request, "PROFESSOR");
    }

    private static MockHttpServletRequestBuilder asStudent(MockHttpServletRequestBuilder request) {
        return asUser(request, "STUDENT");
    }

    private static MockHttpServletRequestBuilder asUser(MockHttpServletRequestBuilder request, String role) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, CALLER)
                .header(IdentityHeaders.USER_ROLES, role)
                .header(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
    }
}
