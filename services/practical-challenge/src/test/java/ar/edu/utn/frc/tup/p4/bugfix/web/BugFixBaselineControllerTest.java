package ar.edu.utn.frc.tup.p4.bugfix.web;

import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixBaselineException;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixBaselineService;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixBaselineView;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixPreviewStatus;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixPreviewView;
import ar.edu.utn.frc.tup.p4.bugfix.domain.BaselineStatus;
import ar.edu.utn.frc.tup.p4.authz.AuthzAutoConfiguration;
import ar.edu.utn.frc.tup.p4.config.AuthzConfiguration;
import ar.edu.utn.frc.tup.p4.bugfix.domain.PreviewTestSource;
import ar.edu.utn.frc.tup.p4.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.SecurityConfig;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeExceptionHandler;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(BugFixBaselineController.class)
@ImportAutoConfiguration({SecurityFilterAutoConfiguration.class, AuthzAutoConfiguration.class})
@Import({PracticalChallengeExceptionHandler.class, SecurityConfig.class, GatewayIdentityFilter.class, AuthzConfiguration.class})
class BugFixBaselineControllerTest {

    private static final String PATH = "/api/practical-challenge/challenges/challenge-1/bug-fix-baseline";

    private static final Instant NOW = Instant.parse("2026-10-20T12:00:00Z");

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private BugFixBaselineService service;

    @MockitoBean
    private ar.edu.utn.frc.tup.p4.bugfix.application.BugFixPreviewService previews;

    /**
     * Boot 4 web slice has no security wiring: this brings it in so the
     * gateway filter runs and the caller id reaches the controller.
     */
    @TestConfiguration
    @EnableWebSecurity
    static class WebSecuritySliceConfig {
    }

    @Test
    void readsTheLastRunWithSnakeCaseKeys() throws Exception {
        when(service.latest("challenge-1", "10000000-0000-4000-8000-000000000001")).thenReturn(BugFixBaselineView.builder().baselineId("run-1")
                .status(BaselineStatus.READY).templateCommitSha("a".repeat(40)).testsCommitSha("b".repeat(40))
                .failingTests(List.of("CalcTest#divides")).passingTests(List.of("CalcTest#adds"))
                .requestedAt(NOW).completedAt(NOW.plusSeconds(9)).build());

        mockMvc.perform(get(PATH).headers(caller("PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.baseline_id").value("run-1"))
                .andExpect(jsonPath("$.status").value("READY"))
                .andExpect(jsonPath("$.template_commit_sha").value("a".repeat(40)))
                .andExpect(jsonPath("$.tests_commit_sha").value("b".repeat(40)))
                .andExpect(jsonPath("$.failing_tests[0]").value("CalcTest#divides"))
                .andExpect(jsonPath("$.passing_tests[0]").value("CalcTest#adds"))
                .andExpect(jsonPath("$.requested_at").exists())
                .andExpect(jsonPath("$.completed_at").exists());
    }

    @Test
    void requestsANewRun() throws Exception {
        when(service.rerun("challenge-1", "10000000-0000-4000-8000-000000000001")).thenReturn(BugFixBaselineView.builder().baselineId("run-2")
                .status(BaselineStatus.PENDING).templateCommitSha("a".repeat(40)).failingTests(List.of())
                .passingTests(List.of()).requestedAt(NOW).build());

        mockMvc.perform(post(PATH + "/runs").headers(caller("PROFESSOR")))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.baseline_id").value("run-2"))
                .andExpect(jsonPath("$.status").value("PENDING"));
    }

    @Test
    void acceptsTheDraftWireContractAndReturnsItsExactSnapshotIdentity() throws Exception {
        List<WorkspaceFile> files = List.of(new WorkspaceFile("src/main/java/Main.java", "class Main {}"));
        when(previews.request("challenge-1", "10000000-0000-4000-8000-000000000001", files, PreviewTestSource.DRAFT, null))
                .thenReturn(BugFixPreviewView.builder().previewId("preview-1").status(BugFixPreviewStatus.PENDING)
                        .testSource(PreviewTestSource.DRAFT).snapshotDigest("a".repeat(64))
                        .failingTests(List.of()).passingTests(List.of())
                        .visibleFailingTests(List.of()).visiblePassingTests(List.of())
                        .privateFailingTests(List.of()).privatePassingTests(List.of()).requestedAt(NOW).build());

        mockMvc.perform(post(PATH + "/previews").headers(caller("PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"test_source\":\"draft\",\"files\":[{\"path\":\"src/main/java/Main.java\","
                                + "\"content\":\"class Main {}\"}]}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.test_source").value("draft"))
                .andExpect(jsonPath("$.snapshot_digest").value("a".repeat(64)))
                .andExpect(jsonPath("$.private_tests.failing").isArray())
                .andExpect(jsonPath("$.visible_tests.passing").isArray());
    }

    @ParameterizedTest
    @ValueSource(ints = {400, 503})
    void exposesStableGradingRejectionCodes(int status) throws Exception {
        PracticalErrorCode code = status == HttpStatus.BAD_REQUEST.value()
                ? PracticalErrorCode.PRACTICAL_BUG_FIX_PREVIEW_GRADING_INVALID
                : PracticalErrorCode.PRACTICAL_BUG_FIX_PREVIEW_GRADING_UNAVAILABLE;
        List<WorkspaceFile> files = List.of(new WorkspaceFile("Main.java", "class Main {}"));
        when(previews.request("challenge-1", "10000000-0000-4000-8000-000000000001", files, PreviewTestSource.DRAFT, null))
                .thenThrow(new BugFixBaselineException(HttpStatus.valueOf(status), code, "Grading rejected"));

        mockMvc.perform(post(PATH + "/previews").headers(caller("PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"test_source\":\"draft\",\"files\":[{\"path\":\"Main.java\",\"content\":\"class Main {}\"}]}"))
                .andExpect(status().is(status))
                .andExpect(jsonPath("$.code").value(code.name()));
    }

    @Test
    void answersTheRefusalWithItsStatusAndCode() throws Exception {
        when(service.latest("challenge-1", "10000000-0000-4000-8000-000000000001")).thenThrow(new BugFixBaselineException(HttpStatus.CONFLICT,
                PracticalErrorCode.PRACTICAL_NOT_BUG_FIXING_CHALLENGE, "Not a bug-fixing challenge"));

        mockMvc.perform(get(PATH).headers(caller("PROFESSOR")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PRACTICAL_NOT_BUG_FIXING_CHALLENGE"));
    }

    @Test
    void returnsAStableCompilationCodeInThePreviewWire() throws Exception {
        when(previews.get("challenge-1", "preview-1", "10000000-0000-4000-8000-000000000001"))
                .thenReturn(BugFixPreviewView.builder().previewId("preview-1").status(BugFixPreviewStatus.FAILED)
                        .reason("The original code or its tests do not compile: internal compiler diagnostics")
                        .failingTests(List.of()).passingTests(List.of())
                        .visibleFailingTests(List.of()).visiblePassingTests(List.of())
                        .privateFailingTests(List.of()).privatePassingTests(List.of()).requestedAt(NOW).build());

        mockMvc.perform(get(PATH + "/previews/preview-1").headers(caller("PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.error_code").value("PRACTICAL_BUG_FIX_PREVIEW_COMPILATION_FAILED"))
                .andExpect(jsonPath("$.errorCode").doesNotExist());
    }

    @Test
    void refusesAStudent() throws Exception {
        mockMvc.perform(get(PATH).headers(caller("STUDENT"))).andExpect(status().isForbidden());
        mockMvc.perform(post(PATH + "/runs").headers(caller("STUDENT"))).andExpect(status().isForbidden());
        mockMvc.perform(post(PATH + "/previews").headers(caller("STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"test_source\":\"draft\",\"files\":[{\"path\":\"Main.java\",\"content\":\"class Main {}\"}]}"))
                .andExpect(status().isForbidden());

        verifyNoInteractions(service, previews);
    }

    private static HttpHeaders caller(String role) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, "10000000-0000-4000-8000-000000000001");
        headers.add(IdentityHeaders.USER_ROLES, role);
        headers.add(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        return headers;
    }
}
