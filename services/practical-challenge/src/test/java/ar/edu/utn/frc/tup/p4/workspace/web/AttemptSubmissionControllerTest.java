package ar.edu.utn.frc.tup.p4.workspace.web;

import ar.edu.utn.frc.tup.p4.dtos.AttemptSubmissionResponse;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException;
import ar.edu.utn.frc.tup.p4.web.PrivateAttemptReadCacheFilter;
import ar.edu.utn.frc.tup.p4.workspace.application.AttemptSubmissionDiffQueryService;
import ar.edu.utn.frc.tup.p4.workspace.application.AttemptSubmissionQueryService;
import ar.edu.utn.frc.tup.p4.workspace.domain.SubmissionFileChange;
import ar.edu.utn.frc.tup.p4.workspace.domain.SubmissionFileChangeStatus;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderClientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderTransientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.SubmissionReviewTooLargeException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import java.time.Instant;
import java.util.List;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AttemptSubmissionControllerTest {
    private static final String PREFIX = "/private";
    private static final String ROUTE = PREFIX + "/attempts/attempt/submission";
    private static final String SHA = "a".repeat(40);
    private static final String BASE = "b".repeat(40);
    private final AttemptSubmissionQueryService service = mock(AttemptSubmissionQueryService.class);
    private final AttemptSubmissionDiffQueryService diffService = mock(AttemptSubmissionDiffQueryService.class);
    private final UsernamePasswordAuthenticationToken caller = new UsernamePasswordAuthenticationToken(
            "owner", "", List.of(new SimpleGrantedAuthority("ROLE_STUDENT")));
    private MockMvc mvc;

    @BeforeEach
    void buildsTheReadEndpoints() {
        mvc = MockMvcBuilders.standaloneSetup(new AttemptSubmissionController(service, diffService))
                .addPlaceholderValue("app.api.private-path", PREFIX)
                .setControllerAdvice(new AttemptSubmissionExceptionHandler())
                .addFilters(new PrivateAttemptReadCacheFilter(PREFIX)).build();
    }

    @Test
    void readsMetadataAndFrozenFilesWithoutQueryParameters() throws Exception {
        when(service.metadata("attempt", "owner", true, false)).thenReturn(new AttemptSubmissionResponse(
                "attempt", "challenge", SHA, Instant.EPOCH, Instant.EPOCH.plusSeconds(1), 1000L, true, "challenge"));
        when(service.files("attempt", "owner", true, false)).thenReturn(new AttemptSubmissionQueryService.Files(
                "attempt", SHA, List.of(new WorkspaceFile("template/Main.java", "class Main {}"))));
        mvc.perform(get(ROUTE).principal(caller)).andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.submitted_sha").value(SHA));
        mvc.perform(get(ROUTE + "/files").principal(caller)).andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.files[0].path").value("template/Main.java"));
    }

    @Test
    void readsTheAuthorizedDiffWithSnakeCaseKeysAndNoStore() throws Exception {
        when(diffService.diff("attempt", "owner", true, false)).thenReturn(new AttemptSubmissionDiffQueryService.Diff(
                "attempt", BASE, SHA, true, List.of(new SubmissionFileChange("template/Main.java",
                        "template/Old.java", SubmissionFileChangeStatus.RENAMED, 2, 1, "@@ -1 +1 @@"))));
        mvc.perform(get(ROUTE + "/diff").principal(caller)).andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.attempt_id").value("attempt"))
                .andExpect(jsonPath("$.base_sha").value(BASE))
                .andExpect(jsonPath("$.submitted_sha").value(SHA))
                .andExpect(jsonPath("$.truncated").value(true))
                .andExpect(jsonPath("$.files[0].path").value("template/Main.java"))
                .andExpect(jsonPath("$.files[0].previous_path").value("template/Old.java"))
                .andExpect(jsonPath("$.files[0].status").value("RENAMED"))
                .andExpect(jsonPath("$.files[0].additions").value(2));
    }

    @Test
    void rejectsCallerSuppliedRefsBeforeCallingTheUseCase() throws Exception {
        for (String path : List.of(ROUTE, ROUTE + "/files", ROUTE + "/diff")) {
            mvc.perform(get(path).principal(caller).param("ref", "main")).andExpect(status().isBadRequest())
                    .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"));
        }
        verifyNoInteractions(service);
    }

    @Test
    void distinguishesPermanentConditionsFromRetryableOutages() throws Exception {
        List<RuntimeException> failures = List.of(new RepositoryConflictException("No frozen submission"),
                new SubmissionReviewTooLargeException(), new ProviderClientException("https://private/token"),
                new ProviderTransientException("The frozen submission files could not be loaded"),
                new WorkspaceNotConfiguredException("The frozen submission reader is not configured"));
        int[] statuses = {409, 413, 502, 503, 503};
        for (int index = 0; index < failures.size(); index++) {
            org.mockito.Mockito.doThrow(failures.get(index)).when(service).files("attempt", "owner", true, false);
            mvc.perform(get(ROUTE + "/files").principal(caller)).andExpect(status().is(statuses[index]))
                    .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                    .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                    .andExpect(content().string(not(containsString("private/token"))));
        }
    }

    @Test
    void hidesForeignAttemptsAndPreservesTeachingAccessDenials() throws Exception {
        var professor = new UsernamePasswordAuthenticationToken("professor", "",
                List.of(new SimpleGrantedAuthority("ROLE_PROFESSOR")));
        when(service.metadata("attempt", "owner", true, false)).thenThrow(new AttemptNotFoundException("attempt"));
        when(service.files("attempt", "owner", true, false)).thenThrow(new AttemptNotFoundException("attempt"));
        when(service.metadata("attempt", "professor", false, false)).thenThrow(new AssessmentAccessDeniedException());
        when(service.files("attempt", "professor", false, false)).thenThrow(new AssessmentAccessDeniedException());
        when(diffService.diff("attempt", "owner", true, false)).thenThrow(new AttemptNotFoundException("attempt"));
        when(diffService.diff("attempt", "professor", false, false)).thenThrow(new AssessmentAccessDeniedException());
        for (String path : List.of(ROUTE, ROUTE + "/files", ROUTE + "/diff")) {
            mvc.perform(get(path).principal(caller)).andExpect(status().isNotFound())
                    .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"));
            mvc.perform(get(path).principal(professor)).andExpect(status().isForbidden())
                    .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"));
        }
    }
}
