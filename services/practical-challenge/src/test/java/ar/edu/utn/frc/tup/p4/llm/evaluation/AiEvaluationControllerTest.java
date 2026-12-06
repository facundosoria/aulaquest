package ar.edu.utn.frc.tup.p4.llm.evaluation;

import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.GlobalExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import java.util.List;
import java.util.Optional;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class AiEvaluationControllerTest {
    private final AiEvaluationQueryService service = mock(AiEvaluationQueryService.class);
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new AiEvaluationController(service))
                .addPlaceholderValue("app.api.private-path", "/api/practical-challenge")
                .setControllerAdvice(new GlobalExceptionHandler(), new AiEvaluationExceptionHandler()).build();
    }

    @Test
    void delegatesTheAuthenticatedCallerRatherThanAQueryParameter() throws Exception {
        when(service.find("attempt", "owner", true)).thenReturn(Optional.empty());
        mvc.perform(get("/api/practical-challenge/attempts/attempt/ai-evaluation?learner_id=stranger")
                .principal(student("owner")))
                .andExpect(status().isNotFound()).andExpect(header().string("Cache-Control", "private, no-store"));
        verify(service).find("attempt", "owner", true);
    }

    @Test
    void aProfessorReadsWithoutTheOwnerRestriction() throws Exception {
        when(service.find("attempt", "teacher", false)).thenReturn(Optional.empty());
        mvc.perform(get("/api/practical-challenge/attempts/attempt/ai-evaluation").principal(
                new UsernamePasswordAuthenticationToken("teacher", null, List.of(new SimpleGrantedAuthority("ROLE_PROFESSOR")))))
                .andExpect(status().isNotFound());
        verify(service).find("attempt", "teacher", false);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"DEFAULT_INSTITUTIONAL", "MODULAR_CUSTOM"})
    void servesTheRubricKindOnTheWire(String kind) throws Exception {
        var id = java.util.UUID.randomUUID();
        var body = new AiEvaluationResponse(id, id, 80, null, id, kind, java.time.Instant.parse("2026-10-20T20:52:45Z"),
                List.of(new AiEvaluationResponse.Dimension("clarity", "clarity", null, 80, null)), "DONE", null);
        when(service.find("attempt", "owner", true)).thenReturn(Optional.of(body));
        mvc.perform(get("/api/practical-challenge/attempts/attempt/ai-evaluation").principal(student("owner")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rubric_kind").value(kind))
                .andExpect(jsonPath("$.dimensions[0].key").value("clarity"));
    }

    @Test
    void servesANotEvaluatedAttemptWithItsReasonInSnakeCase() throws Exception {
        var id = java.util.UUID.randomUUID();
        when(service.find("attempt", "owner", true)).thenReturn(Optional.of(
                AiEvaluationResponse.withoutGrade(id, id, "NOT_EVALUATED", "NO_CHAT")));
        mvc.perform(get("/api/practical-challenge/attempts/attempt/ai-evaluation").principal(student("owner")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("NOT_EVALUATED"))
                .andExpect(jsonPath("$.not_evaluated_reason").value("NO_CHAT"))
                .andExpect(jsonPath("$.score").doesNotExist())
                .andExpect(jsonPath("$.dimensions").isEmpty());
    }

    @Test
    void servesAHeldAttemptAsUnderReviewWithoutAnyGrade() throws Exception {
        var id = java.util.UUID.randomUUID();
        when(service.find("attempt", "owner", true)).thenReturn(Optional.of(
                AiEvaluationResponse.withoutGrade(id, id, AiEvaluationResponse.UNDER_REVIEW, null)));
        mvc.perform(get("/api/practical-challenge/attempts/attempt/ai-evaluation").principal(student("owner")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UNDER_REVIEW"))
                .andExpect(jsonPath("$.score").doesNotExist())
                .andExpect(jsonPath("$.rubric_version_id").doesNotExist())
                .andExpect(jsonPath("$.dimensions").isEmpty());
    }

    private static UsernamePasswordAuthenticationToken student(String id) {
        return new UsernamePasswordAuthenticationToken(id, null, List.of(new SimpleGrantedAuthority("ROLE_STUDENT")));
    }

    @Test
    void masksMissingAndForeignAttempts() throws Exception {
        when(service.find("attempt", "owner", true)).thenThrow(new AttemptNotFoundException("attempt"));
        mvc.perform(get("/api/practical-challenge/attempts/attempt/ai-evaluation")
                .principal(student("owner")))
                .andExpect(status().isNotFound()).andExpect(header().string("Cache-Control", "private, no-store"));
    }

    @Test
    void aProfessorOfAnotherCourseIsForbiddenNotAServerError() throws Exception {
        when(service.find("attempt", "outsider", false)).thenThrow(
                new ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException());
        mvc.perform(get("/api/practical-challenge/attempts/attempt/ai-evaluation").principal(
                new UsernamePasswordAuthenticationToken("outsider", null,
                        List.of(new SimpleGrantedAuthority("ROLE_PROFESSOR")))))
                .andExpect(status().isForbidden())
                .andExpect(header().string("Cache-Control", "private, no-store"));
    }

    @Test
    void hidesInvalidStoredPayloads() throws Exception {
        when(service.find("attempt", "owner", true)).thenThrow(new IllegalStateException("secret stored payload"));
        mvc.perform(get("/api/practical-challenge/attempts/attempt/ai-evaluation")
                .principal(student("owner")))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string("Cache-Control", "private, no-store"))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("secret"))));
    }
}
