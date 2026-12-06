package ar.edu.utn.frc.tup.p4.inline.web;

import ar.edu.utn.frc.tup.p4.authz.AuthzAutoConfiguration;
import ar.edu.utn.frc.tup.p4.config.AuthzConfiguration;
import ar.edu.utn.frc.tup.p4.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.SecurityConfig;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeExceptionHandler;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.inline.application.InlineAttemptConflictException;
import ar.edu.utn.frc.tup.p4.inline.application.InlineAttemptService;
import ar.edu.utn.frc.tup.p4.inline.application.InvalidInlineAnswerException;
import ar.edu.utn.frc.tup.p4.inline.domain.BlankKind;
import ar.edu.utn.frc.tup.p4.inline.domain.LineRange;
import ar.edu.utn.frc.tup.p4.inline.domain.ScoringMode;
import ar.edu.utn.frc.tup.p4.inline.web.dto.InlineAnswerPayload;
import ar.edu.utn.frc.tup.p4.inline.web.dto.InlineAnswerRequest;
import ar.edu.utn.frc.tup.p4.inline.web.dto.InlineAnswerSavedResponse;
import ar.edu.utn.frc.tup.p4.inline.web.dto.InlineAttemptViewResponse;
import ar.edu.utn.frc.tup.p4.inline.web.dto.InlineBlankView;
import ar.edu.utn.frc.tup.p4.inline.web.dto.InlineResultResponse;
import ar.edu.utn.frc.tup.p4.inline.web.dto.InlineReviewResponse;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.AttemptOwnerMismatchException;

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

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(InlineAttemptController.class)
@ImportAutoConfiguration({SecurityFilterAutoConfiguration.class, AuthzAutoConfiguration.class})
@Import({PracticalChallengeExceptionHandler.class, SecurityConfig.class, GatewayIdentityFilter.class,
        AuthzConfiguration.class})
class InlineAttemptControllerTest {

    private static final String PATH = "/api/practical-challenge/attempts/attempt-1";

    private static final Instant NOW = Instant.parse("2026-10-14T12:00:00Z");

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private InlineAttemptService service;

    /**
     * Boot 4 web slice has no security wiring: this brings it in so the
     * gateway filter runs and the caller id reaches the controller.
     */
    @TestConfiguration
    @EnableWebSecurity
    static class WebSecuritySliceConfig {
    }

    @Test
    void readsTheAttemptWithSnakeCaseKeys() throws Exception {
        when(service.view("attempt-1", "10000000-0000-4000-8000-000000000011")).thenReturn(new InlineAttemptViewResponse("attempt-1",
                "challenge-1", ChallengeType.CODE_COMPLETION, "Max", "Find the max", "if ([[1]]) {}", 1,
                List.of(new InlineBlankView("cond", 1, BlankKind.OPTIONS, List.of("a > max", "a < max"))),
                new InlineAnswerPayload(List.of(), Map.of("cond", "a > max")), 2, NOW, "IN_PROGRESS", NOW, null));

        mockMvc.perform(get(PATH + "/inline").headers(caller("STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attempt_id").value("attempt-1"))
                .andExpect(jsonPath("$.challenge_type").value("CODE_COMPLETION"))
                .andExpect(jsonPath("$.line_count").value(1))
                .andExpect(jsonPath("$.blanks[0].blank_id").value("cond"))
                .andExpect(jsonPath("$.blanks[0].kind").value("OPTIONS"))
                .andExpect(jsonPath("$.blanks[0].options[1]").value("a < max"))
                .andExpect(jsonPath("$.answer.blanks.cond").value("a > max"))
                .andExpect(jsonPath("$.answer.bug_ranges").isEmpty())
                .andExpect(jsonPath("$.saved_at").exists())
                .andExpect(jsonPath("$.submitted_at").doesNotExist());
    }

    @Test
    void autosavesTheAnswer() throws Exception {
        when(service.saveAnswer(eq("attempt-1"), eq("10000000-0000-4000-8000-000000000011"), any()))
                .thenReturn(new InlineAnswerSavedResponse(3, NOW));

        mockMvc.perform(put(PATH + "/answer").headers(caller("STUDENT")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"revision\":2,\"bug_ranges\":[{\"from\":5,\"to\":7}]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.revision").value(3))
                .andExpect(jsonPath("$.saved_at").exists());

        verify(service).saveAnswer("attempt-1", "10000000-0000-4000-8000-000000000011",
                new InlineAnswerRequest(2, List.of(new LineRange(5, 7)), null));
    }

    @Test
    void rejectsASaveWithoutRevision() throws Exception {
        mockMvc.perform(put(PATH + "/answer").headers(caller("STUDENT")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bug_ranges\":[]}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(service);
    }

    @Test
    void mapsTheInlineErrors() throws Exception {
        when(service.saveAnswer(eq("attempt-1"), eq("10000000-0000-4000-8000-000000000011"), any()))
                .thenThrow(new InlineAttemptConflictException(PracticalErrorCode.PRACTICAL_INLINE_ANSWER_STALE, "Stale"))
                .thenThrow(new InvalidInlineAnswerException("Outside"));

        mockMvc.perform(put(PATH + "/answer").headers(caller("STUDENT")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"revision\":0}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value(org.hamcrest.Matchers.endsWith("stale-answer")));
        mockMvc.perform(put(PATH + "/answer").headers(caller("STUDENT")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"revision\":0}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value(org.hamcrest.Matchers.endsWith("invalid-inline-answer")));
    }

    @Test
    void submitsAndReadsTheResult() throws Exception {
        InlineResultResponse result = new InlineResultResponse("attempt-1", "GRADED", new BigDecimal("100.00"), NOW,
                List.of(new InlineResultResponse.InlineItemResult("bugs", true)));
        when(service.submit("attempt-1", "10000000-0000-4000-8000-000000000011")).thenReturn(result);
        when(service.result("attempt-1", "10000000-0000-4000-8000-000000000011")).thenReturn(result);

        mockMvc.perform(post(PATH + "/answer/submit").headers(caller("STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.quality").value(100.0))
                .andExpect(jsonPath("$.items[0].item_id").value("bugs"))
                .andExpect(jsonPath("$.items[0].correct").value(true));
        mockMvc.perform(get(PATH + "/inline/result").headers(caller("PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.submitted_at").exists());
    }

    @Test
    void servesTheReviewToATeacherWithSnakeCaseKeysAndForbidsTheStudentRole() throws Exception {
        InlineReviewResponse review = new InlineReviewResponse("attempt-1", ChallengeType.BUG_HUNTING, "SUBMITTED",
                NOW, new BigDecimal("0.00"), ScoringMode.ALL_OR_NOTHING, "a\nb\n", 2,
                List.of(new InlineReviewResponse.MarkedRange(1, 1, false)),
                List.of(new InlineReviewResponse.Bug("b1", new LineRange(2, 2), "Off by one")), List.of(), null);
        when(service.review("attempt-1", "10000000-0000-4000-8000-000000000011")).thenReturn(review);

        mockMvc.perform(get(PATH + "/inline/review").headers(caller("PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.challenge_type").value("BUG_HUNTING"))
                .andExpect(jsonPath("$.scoring_mode").value("ALL_OR_NOTHING"))
                .andExpect(jsonPath("$.marked_ranges[0].correct").value(false))
                .andExpect(jsonPath("$.bugs[0].lines.from").value(2))
                .andExpect(jsonPath("$.bugs[0].description").value("Off by one"));
        mockMvc.perform(get(PATH + "/inline/review").headers(caller("STUDENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    void onlyAStudentSubmitsAndAnIntruderIsForbidden() throws Exception {
        mockMvc.perform(post(PATH + "/answer/submit").headers(caller("PROFESSOR")))
                .andExpect(status().isForbidden());
        when(service.result("attempt-1", "10000000-0000-4000-8000-000000000011"))
                .thenThrow(new AttemptOwnerMismatchException("Not yours"));
        mockMvc.perform(get(PATH + "/inline/result").headers(caller("STUDENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    void retriesAPendingSqlCorrectionAsTheOwnerAndReportsThePendingState() throws Exception {
        InlineResultResponse pending = new InlineResultResponse("attempt-1", "PENDING_CORRECTION", null, NOW,
                List.of(), "Sandbox is unavailable; correction is pending and retryable");
        when(service.retrySqlCorrection("attempt-1", "10000000-0000-4000-8000-000000000011")).thenReturn(pending);

        mockMvc.perform(post(PATH + "/inline/retry-correction").headers(caller("STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING_CORRECTION"))
                .andExpect(jsonPath("$.quality").doesNotExist())
                .andExpect(jsonPath("$.pending_reason")
                        .value("Sandbox is unavailable; correction is pending and retryable"));
        mockMvc.perform(post(PATH + "/inline/retry-correction").headers(caller("PROFESSOR")))
                .andExpect(status().isForbidden());
    }

    @Test
    void answersConflictWhenTheAttemptIsNotAwaitingACorrection() throws Exception {
        when(service.retrySqlCorrection(eq("attempt-1"), any()))
                .thenThrow(new InlineAttemptConflictException(PracticalErrorCode.PRACTICAL_INLINE_ATTEMPT_FROZEN,
                        "Only a submitted SQL attempt with pending correction can be retried"));

        mockMvc.perform(post(PATH + "/inline/retry-correction").headers(caller("STUDENT")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value(org.hamcrest.Matchers.endsWith("attempt-frozen")));
    }

    private static HttpHeaders caller(String role) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, "10000000-0000-4000-8000-000000000011");
        headers.add(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        headers.add(IdentityHeaders.USER_ROLES, role);
        return headers;
    }
}
