package ar.edu.utn.frc.tup.p4.assessment.retest.web;

import static org.mockito.Mockito.never;
import ar.edu.utn.frc.tup.p4.assessment.retest.application.RetestCandidateQuery;
import ar.edu.utn.frc.tup.p4.assessment.retest.application.RetestCandidatePage;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.AiReinference;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestRubricMode;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestGradingKind;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestLlmPolicy;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.RegradeStatus;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.exception.RegradeConflictException;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.exception.RegradeValidationException;
import ar.edu.utn.frc.tup.p4.assessment.retest.application.ChallengeRetestService;
import ar.edu.utn.frc.tup.p4.assessment.retest.application.ChallengeRetestService.BatchView;
import ar.edu.utn.frc.tup.p4.assessment.retest.application.RetestRequestCommand;
import ar.edu.utn.frc.tup.p4.assessment.retest.application.RetestSummary;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestBatch;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestCandidate;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestItem;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestItemStatus;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestItemView;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestReasonCode;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.FieldIssue;
import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.SecurityConfig;
import ar.edu.utn.frc.tup.p4.exceptions.GlobalExceptionHandler;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeEditForbiddenException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;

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
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HTTP and gateway identity around the retest of a challenge: the wire is snake_case, a repeated request is
 * keyed by {@code Idempotency-Key}, and the problems of the service keep their status.
 */
@WebMvcTest(value = ChallengeRetestController.class, properties = "app.regrade.enabled=true")
@ImportAutoConfiguration(SecurityFilterAutoConfiguration.class)
@Import({AuthzProperties.class, ChallengeRetestExceptionHandler.class, GlobalExceptionHandler.class,
        SecurityConfig.class, GatewayIdentityFilter.class})
class ChallengeRetestControllerTest {

    private static final String CHALLENGE = "challenge-1";
    private static final UUID BATCH = UUID.fromString("44444444-4444-4444-4444-444444444444");
    private static final UUID ORGANIZATION = UUID.fromString("00000000-0000-4000-8000-0000000000a1");
    private static final String BASE = "/api/practical-challenge/assessment/challenges/" + CHALLENGE;
    private static final String BATCHES = BASE + "/retest-batches";
    private static final Instant NOW = Instant.parse("2026-10-30T12:00:00Z");
    private static final String TESTS = "b".repeat(40);

    @Autowired
    private MockMvc mvc;
    @MockitoBean
    private ChallengeRetestService retests;

    @TestConfiguration
    @EnableWebSecurity
    static class WebSecuritySliceConfig {
    }

    @Test
    void candidatesAreListedWithSnakeCaseNames() throws Exception {
        when(retests.candidates(CHALLENGE, "professor-1")).thenReturn(List.of(new RetestCandidate("attempt-a", "student-1", 2, NOW, RetestGradingKind.ENGINE, "cohort-1", "c".repeat(40), "a".repeat(40), new BigDecimal("70.00"), 1, true, false, RetestReasonCode.NOT_GRADED, false)));

        mvc.perform(get(BASE + "/retest-candidates").headers(identity())).andExpect(status().isOk())
                .andExpect(jsonPath("$.candidates[0].attempt_id").value("attempt-a"))
                .andExpect(jsonPath("$.candidates[0].student_id").value("student-1"))
                .andExpect(jsonPath("$.candidates[0].attempt_ordinal").value(2))
                .andExpect(jsonPath("$.candidates[0].submitted_at").value("2026-10-30T12:00:00Z"))
                .andExpect(jsonPath("$.candidates[0].grading_kind").value("ENGINE"))
                .andExpect(jsonPath("$.candidates[0].course_cohort_id").value("cohort-1"))
                .andExpect(jsonPath("$.candidates[0].tests_sha_used").value("a".repeat(40)))
                .andExpect(jsonPath("$.candidates[0].current_quality").value(70.0))
                .andExpect(jsonPath("$.candidates[0].current_revision").value(1))
                .andExpect(jsonPath("$.candidates[0].outdated").value(true))
                .andExpect(jsonPath("$.candidates[0].rubric_outdated").value(false))
                .andExpect(jsonPath("$.candidates[0].eligible").value(false))
                .andExpect(jsonPath("$.candidates[0].skip_reason").value("NOT_GRADED"));
    }

    @Test
    void askingForABatchAnswersAcceptedAndPassesTheKeyAndTheBody() throws Exception {
        when(retests.request(eq(CHALLENGE), eq("professor-1"), any())).thenReturn(batch(null));

        mvc.perform(post(BATCHES).headers(identity()).header("Idempotency-Key", "key-1")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"attempt_ids\":[\"attempt-a\"],\"reason\":\"Fixed case 3\",\"llm_policy\":\"KEEP\",\"rubric_mode\":\"CURRENT\"}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.batch_id").value(BATCH.toString()))
                .andExpect(jsonPath("$.challenge_id").value(CHALLENGE))
                .andExpect(jsonPath("$.tests_sha").value(TESTS))
                .andExpect(jsonPath("$.llm_policy").value("KEEP"))
                .andExpect(jsonPath("$.rubric_mode").value("PINNED"))
                .andExpect(jsonPath("$.requested_by_user_id").value("professor-1"))
                .andExpect(jsonPath("$.requested_at").isNotEmpty())
                .andExpect(jsonPath("$.summary").doesNotExist())
                .andExpect(jsonPath("$.items").doesNotExist());

        verify(retests).request(CHALLENGE, "professor-1",
                new RetestRequestCommand(List.of("attempt-a"), "Fixed case 3", "key-1", RetestLlmPolicy.KEEP,
                        RetestRubricMode.CURRENT));
    }

    @Test
    void aRequestWithoutAKeyReachesTheServiceWithoutOneSoItAnswersWithTheCodedField() throws Exception {
        when(retests.request(eq(CHALLENGE), eq("professor-1"), any())).thenThrow(new RegradeValidationException(
                List.of(new FieldIssue("idempotency_key", PracticalErrorCode.VALIDATION_REQUIRED, Map.of()))));

        mvc.perform(post(BATCHES).headers(identity()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"Fixed case 3\"}")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("idempotency_key"));

        verify(retests).request(CHALLENGE, "professor-1", new RetestRequestCommand(null, "Fixed case 3", null, null, null));
    }

    @Test
    void aBatchIsReadWithItsSummaryAndItsAttempts() throws Exception {
        RetestItem item = new RetestItem(UUID.randomUUID(), BATCH, ORGANIZATION, "attempt-a", RetestGradingKind.ENGINE, RetestItemStatus.DISPATCHED, null, new BigDecimal("50.00"), 1, UUID.randomUUID(), null, null, null, false);
        List<RetestItemView> items = List.of(new RetestItemView(item, RegradeStatus.COMPLETED, new BigDecimal("80.00"), null, null, null, null, null, null, 1, NOW));
        when(retests.view(CHALLENGE, BATCH, "professor-1")).thenReturn(new BatchView(batch(null), items,
                RetestSummary.of(items)));

        mvc.perform(get(BATCHES + "/" + BATCH).headers(identity())).andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.total").value(1))
                .andExpect(jsonPath("$.summary.ready").value(1))
                .andExpect(jsonPath("$.summary.rising").value(1))
                .andExpect(jsonPath("$.summary.no_longer_compiling").value(0))
                .andExpect(jsonPath("$.summary.applied").value(0))
                .andExpect(jsonPath("$.summary.unchanged_confirmed").value(0))
                .andExpect(jsonPath("$.summary.excluded").value(0))
                .andExpect(jsonPath("$.summary.superseded").value(0))
                .andExpect(jsonPath("$.summary.conflict").value(0))
                .andExpect(jsonPath("$.summary.finished").value(true))
                .andExpect(jsonPath("$.llm_policy").value("KEEP"))
                .andExpect(jsonPath("$.items[0].attempt_id").value("attempt-a"))
                .andExpect(jsonPath("$.items[0].attempt_ordinal").value(1))
                .andExpect(jsonPath("$.items[0].submitted_at").value("2026-10-30T12:00:00Z"))
                .andExpect(jsonPath("$.items[0].grading_kind").value("ENGINE"))
                .andExpect(jsonPath("$.items[0].status").value("DISPATCHED"))
                .andExpect(jsonPath("$.items[0].stage").value("READY"))
                .andExpect(jsonPath("$.items[0].previous_quality").value(50.0))
                .andExpect(jsonPath("$.items[0].previous_revision").value(1))
                .andExpect(jsonPath("$.items[0].run_status").value("COMPLETED"))
                .andExpect(jsonPath("$.items[0].proposed_quality").value(80.0))
                .andExpect(jsonPath("$.items[0].change").value("UP"));
    }

    @Test
    void theBatchesOfAChallengeAreListedWithoutTheirAttempts() throws Exception {
        when(retests.batches(CHALLENGE, "professor-1")).thenReturn(List.of(batch(null)));

        mvc.perform(get(BATCHES).headers(identity())).andExpect(status().isOk())
                .andExpect(jsonPath("$.batches[0].batch_id").value(BATCH.toString()))
                .andExpect(jsonPath("$.batches[0].reason").value("Fixed case 3"))
                .andExpect(jsonPath("$.batches[0].items").doesNotExist());
    }

    @Test
    void anOpenBatchAlwaysCarriesItsConfirmationFieldsAsNull() throws Exception {
        when(retests.batches(CHALLENGE, "professor-1")).thenReturn(List.of(batch(null)));
        when(retests.view(CHALLENGE, BATCH, "professor-1")).thenReturn(new BatchView(batch(null), List.of(),
                RetestSummary.of(List.of())));

        var listed = json(mvc.perform(get(BATCHES).headers(identity())).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()).get("batches").get(0);
        assertThat(listed.has("confirmed_at")).isTrue();
        assertThat(listed.get("confirmed_at").isNull()).isTrue();
        assertThat(listed.has("confirmed_by_user_id")).isTrue();
        assertThat(listed.get("confirmed_by_user_id").isNull()).isTrue();
        assertThat(listed.has("summary")).isFalse();
        assertThat(listed.has("items")).isFalse();

        var read = json(mvc.perform(get(BATCHES + "/" + BATCH).headers(identity())).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertThat(read.has("confirmed_at")).isTrue();
        assertThat(read.get("confirmed_at").isNull()).isTrue();
        assertThat(read.has("confirmed_by_user_id")).isTrue();
        assertThat(read.get("confirmed_by_user_id").isNull()).isTrue();
        assertThat(read.has("summary")).isTrue();
        assertThat(read.has("items")).isTrue();
    }

    private static tools.jackson.databind.JsonNode json(String body) {
        return tools.jackson.databind.json.JsonMapper.builder().build().readTree(body);
    }

    @Test
    void confirmingPassesTheExcludedAttemptsAndAnEmptyBodyConfirmsTheWholeBatch() throws Exception {
        when(retests.confirm(eq(CHALLENGE), eq(BATCH), eq("professor-1"), any())).thenReturn(
                new BatchView(batch(NOW), List.of(), RetestSummary.of(List.of())));

        mvc.perform(post(BATCHES + "/" + BATCH + "/confirm").headers(identity())
                .contentType(MediaType.APPLICATION_JSON).content("{\"excluded_attempt_ids\":[\"attempt-b\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.confirmed_by_user_id").value("professor-1"))
                .andExpect(jsonPath("$.confirmed_at").isNotEmpty());
        mvc.perform(post(BATCHES + "/" + BATCH + "/confirm").headers(identity())).andExpect(status().isOk());

        verify(retests).confirm(CHALLENGE, BATCH, "professor-1", Set.of("attempt-b"));
        verify(retests).confirm(CHALLENGE, BATCH, "professor-1", null);
    }

    @Test
    void retryingAFailedItemAnswersTheBatchWithItQueuedAgain() throws Exception {
        RetestItem item = new RetestItem(UUID.randomUUID(), BATCH, ORGANIZATION, "attempt-a",
                RetestGradingKind.ENGINE, RetestItemStatus.QUEUED, null, new BigDecimal("50.00"), 1, null, null,
                null, null, false);
        List<RetestItemView> items = List.of(new RetestItemView(item, null, null, null, null, null, null, null));
        when(retests.retry(CHALLENGE, BATCH, "attempt-a", "professor-1")).thenReturn(new BatchView(batch(null),
                items, RetestSummary.of(items)));

        mvc.perform(post(BATCHES + "/" + BATCH + "/attempts/attempt-a/retry").headers(identity()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].status").value("QUEUED"));

        verify(retests).retry(CHALLENGE, BATCH, "attempt-a", "professor-1");
    }

    @Test
    void authorizingTheSpendAnswersTheBatchWithTheStateOfEachReinference() throws Exception {
        RetestItem item = new RetestItem(UUID.randomUUID(), BATCH, ORGANIZATION, "attempt-a", RetestGradingKind.PLAN,
                RetestItemStatus.DISPATCHED, null, new BigDecimal("50.00"), 1, UUID.randomUUID(), null, null,
                UUID.randomUUID(), true);
        List<RetestItemView> items = List.of(new RetestItemView(item, RegradeStatus.COMPLETED, null, null, null, null,
                null, new AiReinference(AiReinference.State.RUNNING, 2)));
        when(retests.authorizeAi(CHALLENGE, BATCH, "professor-1")).thenReturn(new BatchView(batch(null), items,
                RetestSummary.of(items)));

        mvc.perform(post(BATCHES + "/" + BATCH + "/authorize-ai").headers(identity())).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].ai_state").value("RUNNING"))
                .andExpect(jsonPath("$.items[0].ai_calls").value(2))
                .andExpect(jsonPath("$.summary.awaiting_ai").value(0))
                .andExpect(jsonPath("$.summary.ai_calls").value(0));
    }

    @Test
    void anAttemptThatWaitsForTheAuthorizationIsCountedInTheSummaryAndTheBatchIsNotFinished() throws Exception {
        RetestItem item = new RetestItem(UUID.randomUUID(), BATCH, ORGANIZATION, "attempt-a", RetestGradingKind.PLAN,
                RetestItemStatus.DISPATCHED, null, new BigDecimal("50.00"), 1, UUID.randomUUID(), null, null, null, false);
        List<RetestItemView> items = List.of(new RetestItemView(item, RegradeStatus.COMPLETED, null, null, null, null,
                null, new AiReinference(AiReinference.State.AWAITING_AUTHORIZATION, 3)));
        when(retests.view(CHALLENGE, BATCH, "professor-1")).thenReturn(new BatchView(batch(null), items,
                RetestSummary.of(items)));

        mvc.perform(get(BATCHES + "/" + BATCH).headers(identity())).andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.awaiting_ai").value(1))
                .andExpect(jsonPath("$.summary.ai_calls").value(3))
                .andExpect(jsonPath("$.summary.finished").value(false))
                .andExpect(jsonPath("$.items[0].ai_state").value("AWAITING_AUTHORIZATION"))
                .andExpect(jsonPath("$.items[0].proposed_quality").value(nullValue()))
                .andExpect(jsonPath("$.items[0].change").value("UNKNOWN"));
    }

    @Test
    void authorizingABatchThatDidNotAskForItAnswersConflict() throws Exception {
        when(retests.authorizeAi(eq(CHALLENGE), eq(BATCH), any()))
                .thenThrow(new RegradeConflictException("The batch did not ask to score the AI criteria again."));

        mvc.perform(post(BATCHES + "/" + BATCH + "/authorize-ai").headers(identity())).andExpect(status().isConflict());
    }

    @Test
    void aBatchThatIsStillRunningAnswersConflictAndAForeignChallengeAnswersNotFound() throws Exception {
        when(retests.confirm(eq(CHALLENGE), eq(BATCH), any(), any()))
                .thenThrow(new RegradeConflictException("The batch is still running."));
        when(retests.candidates("foreign", "professor-1")).thenThrow(new PracticalChallengeNotFoundException("foreign"));

        mvc.perform(post(BATCHES + "/" + BATCH + "/confirm").headers(identity())).andExpect(status().isConflict());
        mvc.perform(get("/api/practical-challenge/assessment/challenges/foreign/retest-candidates")
                .headers(identity())).andExpect(status().isNotFound());
    }

    @Test
    void aReadOnlyTeacherWhoTriesToConfirmIsForbidden() throws Exception {
        when(retests.confirm(eq(CHALLENGE), eq(BATCH), any(), any()))
                .thenThrow(new PracticalChallengeEditForbiddenException(CHALLENGE));

        mvc.perform(post(BATCHES + "/" + BATCH + "/confirm").headers(identity()))
                .andExpect(status().isForbidden());
    }

    @Test
    void aRequestWithoutIdentityIsUnauthorized() throws Exception {
        mvc.perform(get(BASE + "/retest-candidates")
                .header(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post(BATCHES + "/" + BATCH + "/confirm")
                .header(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void thePlanIsAnsweredWithSnakeCaseNamesAndANullRevisionWhenNeverPublished() throws Exception {
        when(retests.plan(CHALLENGE, "professor-1")).thenReturn(new ar.edu.utn.frc.tup.p4.assessment.retest.domain
                .RetestPlan(3, 12, 9, 3, 6, Map.of(RetestReasonCode.ADJUSTED_BY_PROFESSOR, 1)));
        when(retests.plan("draft", "professor-1")).thenReturn(new ar.edu.utn.frc.tup.p4.assessment.retest.domain
                .RetestPlan(null, 0, 0, 0, 0, Map.of()));

        mvc.perform(get(BASE + "/retest-plan").headers(identity())).andExpect(status().isOk())
                .andExpect(jsonPath("$.published_revision").value(3))
                .andExpect(jsonPath("$.outdated").value(12))
                .andExpect(jsonPath("$.sandbox_only").value(9))
                .andExpect(jsonPath("$.may_need_ai").value(3))
                .andExpect(jsonPath("$.max_ai_calls").value(6))
                .andExpect(jsonPath("$.skipped_by_reason.ADJUSTED_BY_PROFESSOR").value(1));
        mvc.perform(get("/api/practical-challenge/assessment/challenges/draft/retest-plan").headers(identity()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.published_revision").value(nullValue()));
    }

    @Test
    void thePlanOfAChallengeTheCallerCannotSeeIsA404() throws Exception {
        when(retests.plan("foreign", "professor-1")).thenThrow(new PracticalChallengeNotFoundException("foreign"));

        mvc.perform(get("/api/practical-challenge/assessment/challenges/foreign/retest-plan").headers(identity()))
                .andExpect(status().isNotFound());
    }

    private static HttpHeaders identity() {
        HttpHeaders headers = new HttpHeaders();
        headers.set(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.set(IdentityHeaders.USER_ID, "professor-1");
        headers.set(IdentityHeaders.USER_ROLES, "PROFESSOR");
        headers.set(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        return headers;
    }

    private static RetestBatch batch(Instant confirmedAt) {
        return new RetestBatch(BATCH, ORGANIZATION, CHALLENGE, TESTS, "Fixed case 3", "professor-1", NOW, "key-1", "hash", RetestLlmPolicy.KEEP, RetestRubricMode.PINNED, confirmedAt == null ? null : "professor-1", confirmedAt);
    }

    private static RetestCandidate candidateOf(String attempt, String student, boolean outdated) {
        return new RetestCandidate(attempt, student, 1, NOW, RetestGradingKind.ENGINE, "cohort-1", "c".repeat(40),
                "a".repeat(40), new BigDecimal("70.00"), 1, outdated, true, null, false);
    }

    @Test
    void candidatesWithoutParametersKeepTheSameShapeAndAskForNoPage() throws Exception {
        when(retests.candidates(CHALLENGE, "professor-1")).thenReturn(List.of(candidateOf("attempt-a", "s-1", true)));

        mvc.perform(get(BASE + "/retest-candidates").headers(identity())).andExpect(status().isOk())
                .andExpect(jsonPath("$.candidates[0].attempt_id").value("attempt-a"))
                .andExpect(jsonPath("$.page").doesNotExist())
                .andExpect(jsonPath("$.total_elements").doesNotExist());

        verify(retests, never()).candidatePage(any(), any(), any());
    }

    @Test
    void candidatesAreServedByPageWithTheTotalsAndThePassedQuery() throws Exception {
        when(retests.candidatePage(eq(CHALLENGE), eq("professor-1"), any())).thenReturn(new RetestCandidatePage(
                List.of(candidateOf("attempt-b", "s-2", true)), 1, 10, 11, 2));

        mvc.perform(get(BASE + "/retest-candidates").param("page", "1").param("size", "10")
                        .param("sort", "student_id_desc").param("outdated", "true").param("search", " s-2 ")
                        .headers(identity()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.candidates.length()").value(1))
                .andExpect(jsonPath("$.candidates[0].attempt_id").value("attempt-b"))
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(10))
                .andExpect(jsonPath("$.total_elements").value(11))
                .andExpect(jsonPath("$.total_pages").value(2));

        verify(retests).candidatePage(CHALLENGE, "professor-1", RetestCandidateQuery.of(1, 10, "student_id_desc",
                true, "s-2"));
    }

    @Test
    void aFilterWithoutPageAnswersTheFilteredListWithNoPageMembers() throws Exception {
        when(retests.candidatePage(eq(CHALLENGE), eq("professor-1"), any())).thenReturn(new RetestCandidatePage(
                List.of(candidateOf("attempt-c", "s-3", false)), 0, 1, 1, 1));

        mvc.perform(get(BASE + "/retest-candidates").param("outdated", "false").headers(identity()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.candidates[0].attempt_id").value("attempt-c"))
                .andExpect(jsonPath("$.page").doesNotExist());
    }

    @Test
    void invalidPageSizeSortOrSearchAnswer400BeforeAnyRead() throws Exception {
        mvc.perform(get(BASE + "/retest-candidates").param("page", "-1").headers(identity()))
                .andExpect(status().isBadRequest());
        mvc.perform(get(BASE + "/retest-candidates").param("size", "0").headers(identity()))
                .andExpect(status().isBadRequest());
        mvc.perform(get(BASE + "/retest-candidates").param("size", "101").headers(identity()))
                .andExpect(status().isBadRequest());
        mvc.perform(get(BASE + "/retest-candidates").param("sort", "bogus").headers(identity()))
                .andExpect(status().isBadRequest());
        mvc.perform(get(BASE + "/retest-candidates").param("search", "x".repeat(101)).headers(identity()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("search"));

        verify(retests, never()).candidates(any(), any());
        verify(retests, never()).candidatePage(any(), any(), any());
    }
}
