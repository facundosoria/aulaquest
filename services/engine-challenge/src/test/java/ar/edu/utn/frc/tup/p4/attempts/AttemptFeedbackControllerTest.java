package ar.edu.utn.frc.tup.p4.attempts;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptEconomicBreakdownQuery;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptFeedbackQuery;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptLifeOutcomeQuery;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptLifeOutcomeReconciler;
import ar.edu.utn.frc.tup.p4.platform.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.platform.job.JwksRefreshJob;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptEconomicAccountNowResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptEconomicBreakdownResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptEconomicCoinsResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptEconomicItemEntryResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptEconomicItemSummaryResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptEconomicItemsResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptEconomicLivesResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptFeedbackSummaryResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptLifeOutcomeResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptResultResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptReviewResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.FeedbackItemResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.PracticalReviewDetailResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptLifeOutcomePendingReason;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.EconomicBlockStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.EconomicBreakdownSource;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.FeedbackState;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptOwnershipException;
import ar.edu.utn.frc.tup.p4.shared.error.CourseAccessDeniedException;
import org.hamcrest.Matchers;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Routes, roles, language and wire names of the attempt summary and review (#316). */
@SpringBootTest
@AutoConfigureMockMvc
class AttemptFeedbackControllerTest {
    private static final UUID USER_ID = UUID.randomUUID();
    private static final UUID ATTEMPT_ID = UUID.randomUUID();
    private static final UUID CHALLENGE_ID = UUID.randomUUID();
    private static final String CORRECTION = "eeeeeeee-eeee-4eee-8eee-eeeeeeeeeeee";

    @Autowired
    private MockMvc mockMvc;
    @Value("${app.api.private-path}")
    private String privatePath;
    @MockitoBean
    private AttemptFeedbackQuery feedback;
    @MockitoBean
    private AttemptLifeOutcomeQuery lifeOutcomes;
    @MockitoBean
    private AttemptLifeOutcomeReconciler lifeReconciler;
    @MockitoBean
    private AttemptEconomicBreakdownQuery economicBreakdowns;
    @MockitoBean
    private JwksRefreshJob jwksRefreshJob;

    private MockHttpServletRequestBuilder request(String read, String role) {
        return get(privatePath + "/attempts/" + ATTEMPT_ID + "/" + read)
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, USER_ID.toString())
                .header(IdentityHeaders.USER_ROLES, role)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID);
    }

    private static AttemptResultResponse result() {
        return new AttemptResultResponse(ATTEMPT_ID, CHALLENGE_ID, USER_ID, UUID.randomUUID(), 1,
                ChallengeCategory.NORMAL, AttemptStatus.COMPLETED, LocalDateTime.now(), LocalDateTime.now(),
                LocalDateTime.now(), 600L, new BigDecimal("85.00"), AcademicResultStatus.PASSED,
                null, null, null, null, null, null, null, null, null, CORRECTION, null, null, null,
                List.of(), null, null, List.of(), List.of(), null, null, false, null, null, null, null, null);
    }

    private static FeedbackItemResponse item() {
        return new FeedbackItemResponse("STATIC", "NESTING", "WARNING", "COMPLEXITY", "Main.java", "solve", 7,
                null, "Too nested", "STATIC_NESTING", Map.of("depth", 3));
    }

    private static AttemptFeedbackSummaryResponse summary(FeedbackState state) {
        return new AttemptFeedbackSummaryResponse(ATTEMPT_ID, CHALLENGE_ID, CORRECTION, state, result(),
                state == FeedbackState.AVAILABLE ? List.of(item()) : List.of());
    }

    private static AttemptReviewResponse review() {
        return new AttemptReviewResponse(ATTEMPT_ID, CHALLENGE_ID, CORRECTION, FeedbackState.AVAILABLE, result(),
                new PracticalReviewDetailResponse("COMPLETED", "PASSED", new BigDecimal("90"), 100, null,
                        List.of("ok"), List.of(item()), null, null, "abc123", Instant.parse("2026-09-25T10:00:00Z")));
    }

    // --- Summary -------------------------------------------------------------------------------

    @Test
    void aStudentReadsTheSummaryInSnakeCase() throws Exception {
        when(feedback.summary(eq(ATTEMPT_ID), eq(USER_ID), any(), eq(true), eq(false), any()))
                .thenReturn(summary(FeedbackState.AVAILABLE));

        mockMvc.perform(request("summary", "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attempt_id").value(ATTEMPT_ID.toString()))
                .andExpect(jsonPath("$.challenge_id").value(CHALLENGE_ID.toString()))
                .andExpect(jsonPath("$.correction_id").value(CORRECTION))
                .andExpect(jsonPath("$.feedback_state").value("AVAILABLE"))
                .andExpect(jsonPath("$.result.score").value(85.0))
                .andExpect(jsonPath("$.result.verdict").value("PASSED"))
                .andExpect(jsonPath("$.summary_items[0].severity").value("WARNING"))
                .andExpect(jsonPath("$.summary_items[0].code").value("STATIC_NESTING"))
                .andExpect(jsonPath("$.summary_items[0].params.depth").value(3))
                .andExpect(jsonPath("$.summary_items[0].column").doesNotExist())
                .andExpect(jsonPath("$.feedbackState").doesNotExist());
    }

    @Test
    void theSummaryForwardsTheAcceptLanguage() throws Exception {
        when(feedback.summary(any(), any(), any(), anyBoolean(), anyBoolean(), any()))
                .thenReturn(summary(FeedbackState.AVAILABLE));

        mockMvc.perform(request("summary", "STUDENT").header(HttpHeaders.ACCEPT_LANGUAGE, "en-US"))
                .andExpect(status().isOk());

        verify(feedback).summary(ATTEMPT_ID, USER_ID, TestOrganizations.TEST_ORGANIZATION, true, false, "en-US");
    }

    @Test
    void aSummaryWithoutLanguageSendsNone() throws Exception {
        when(feedback.summary(any(), any(), any(), anyBoolean(), anyBoolean(), any()))
                .thenReturn(summary(FeedbackState.AVAILABLE));

        mockMvc.perform(request("summary", "STUDENT")).andExpect(status().isOk());

        verify(feedback).summary(ATTEMPT_ID, USER_ID, TestOrganizations.TEST_ORGANIZATION, true, false, null);
    }

    @Test
    void anUnavailableFeedbackStillAnswersTheResult() throws Exception {
        when(feedback.summary(any(), any(), any(), anyBoolean(), anyBoolean(), any()))
                .thenReturn(summary(FeedbackState.TEMPORARILY_UNAVAILABLE));

        mockMvc.perform(request("summary", "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.feedback_state").value("TEMPORARILY_UNAVAILABLE"))
                .andExpect(jsonPath("$.result.score").value(85.0))
                .andExpect(jsonPath("$.summary_items").isEmpty());
    }

    @Test
    void aProfessorIsPassedAsAProfessor() throws Exception {
        when(feedback.summary(any(), any(), any(), anyBoolean(), anyBoolean(), any()))
                .thenReturn(summary(FeedbackState.AVAILABLE));

        mockMvc.perform(request("summary", "PROFESSOR")).andExpect(status().isOk());

        verify(feedback).summary(ATTEMPT_ID, USER_ID, TestOrganizations.TEST_ORGANIZATION, false, true, null);
    }

    @Test
    void anAdminIsNeitherStudentNorProfessor() throws Exception {
        when(feedback.summary(any(), any(), any(), anyBoolean(), anyBoolean(), any()))
                .thenReturn(summary(FeedbackState.AVAILABLE));

        mockMvc.perform(request("summary", "ADMIN")).andExpect(status().isOk());

        verify(feedback).summary(ATTEMPT_ID, USER_ID, TestOrganizations.TEST_ORGANIZATION, false, false, null);
    }

    // --- Review --------------------------------------------------------------------------------

    @Test
    void aStudentReadsTheReviewInSnakeCase() throws Exception {
        when(feedback.review(eq(ATTEMPT_ID), eq(USER_ID), any(), eq(true), eq(false), any())).thenReturn(review());

        mockMvc.perform(request("review", "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.feedback_state").value("AVAILABLE"))
                .andExpect(jsonPath("$.correction.technical_quality").value(90))
                .andExpect(jsonPath("$.correction.technical_verdict").value("PASSED"))
                .andExpect(jsonPath("$.correction.score_max").value(100))
                .andExpect(jsonPath("$.correction.feedback_items[0].message").value("Too nested"))
                .andExpect(jsonPath("$.correction.submitted_sha").value("abc123"))
                .andExpect(jsonPath("$.correction.challenge_version_sha").doesNotExist())
                .andExpect(jsonPath("$.result.verdict").value("PASSED"));
    }

    @Test
    void theReviewForwardsTheAcceptLanguage() throws Exception {
        when(feedback.review(any(), any(), any(), anyBoolean(), anyBoolean(), any())).thenReturn(review());

        mockMvc.perform(request("review", "PROFESSOR").header(HttpHeaders.ACCEPT_LANGUAGE, "es-AR"))
                .andExpect(status().isOk());

        verify(feedback).review(ATTEMPT_ID, USER_ID, TestOrganizations.TEST_ORGANIZATION, false, true, "es-AR");
    }

    // --- Errors ----------------------------------------------------------------------------------

    @Test
    void anUnknownAttemptIsNotFound() throws Exception {
        when(feedback.review(any(), any(), any(), anyBoolean(), anyBoolean(), any()))
                .thenThrow(new AttemptNotFoundException(ATTEMPT_ID));

        mockMvc.perform(request("review", "STUDENT")).andExpect(status().isNotFound());
    }

    @Test
    void anotherStudentsAttemptIsForbidden() throws Exception {
        when(feedback.summary(any(), any(), any(), anyBoolean(), anyBoolean(), any()))
                .thenThrow(new AttemptOwnershipException());

        mockMvc.perform(request("summary", "STUDENT")).andExpect(status().isForbidden());
    }

    @Test
    void aCourseManagerCannotReadAttemptFeedback() throws Exception {
        mockMvc.perform(request("summary", "GESTOR")).andExpect(status().isForbidden());

        verifyNoInteractions(feedback);
    }

    @Test
    void aRequestWithoutIdentityIsRejected() throws Exception {
        mockMvc.perform(get(privatePath + "/attempts/" + ATTEMPT_ID + "/review"))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(feedback);
    }

    @Test
    void aMalformedAttemptIdIsABadRequest() throws Exception {
        mockMvc.perform(get(privatePath + "/attempts/not-a-uuid/summary")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, USER_ID.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(feedback);
    }

    // --- Life Outcome ---------------------------------------------------------------------------

    @Test
    void aStudentReadsConfirmedLifeLossInSnakeCase() throws Exception {
        Instant confirmedAt = Instant.parse("2026-10-10T15:00:00Z");
        when(lifeOutcomes.query(ATTEMPT_ID, USER_ID, TestOrganizations.TEST_ORGANIZATION, true, false))
                .thenReturn(AttemptLifeOutcomeResponse.confirmed(
                        ATTEMPT_ID, -1, "LIFE_CONSUMED", 1, confirmedAt));

        mockMvc.perform(request("life-outcome", "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attempt_id").value(ATTEMPT_ID.toString()))
                .andExpect(jsonPath("$.status").value("CONFIRMED_LOSS"))
                .andExpect(jsonPath("$.life_delta").value(-1))
                .andExpect(jsonPath("$.reason").value("LIFE_CONSUMED"))
                .andExpect(jsonPath("$.result_revision").value(1))
                .andExpect(jsonPath("$.confirmed_at").value("2026-10-10T15:00:00Z"))
                .andExpect(jsonPath("$.attemptId").doesNotExist())
                .andExpect(jsonPath("$.lifeDelta").doesNotExist())
                .andExpect(jsonPath("$.resultRevision").doesNotExist())
                .andExpect(jsonPath("$.confirmedAt").doesNotExist());
    }

    @Test
    void aStudentReadsPendingLifeOutcomeWithExplicitNullFields() throws Exception {
        when(lifeOutcomes.query(ATTEMPT_ID, USER_ID, TestOrganizations.TEST_ORGANIZATION, true, false))
                .thenReturn(AttemptLifeOutcomeResponse.pending(ATTEMPT_ID, 1));

        mockMvc.perform(request("life-outcome", "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attempt_id").value(ATTEMPT_ID.toString()))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.pending_reason").value(Matchers.nullValue()))
                .andExpect(jsonPath("$.life_delta").value(Matchers.nullValue()))
                .andExpect(jsonPath("$.reason").value(Matchers.nullValue()))
                .andExpect(jsonPath("$.result_revision").value(1))
                .andExpect(jsonPath("$.confirmed_at").value(Matchers.nullValue()))
                .andExpect(jsonPath("$.pendingReason").doesNotExist());
    }

    @Test
    void aPendingLifeOutcomePublishesItsStableReasonInSnakeCase() throws Exception {
        when(lifeOutcomes.query(ATTEMPT_ID, USER_ID, TestOrganizations.TEST_ORGANIZATION, true, false))
                .thenReturn(AttemptLifeOutcomeResponse.pending(
                        ATTEMPT_ID, null, AttemptLifeOutcomePendingReason.RESULTS_HIDDEN));

        mockMvc.perform(request("life-outcome", "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.pending_reason").value("RESULTS_HIDDEN"))
                .andExpect(jsonPath("$.result_revision").value(Matchers.nullValue()))
                .andExpect(jsonPath("$.pendingReason").doesNotExist());
    }

    @Test
    void aPendingLifeOutcomeIsReconciledAndReadAgainOnlyWhenSomethingWasStored() throws Exception {
        when(lifeOutcomes.query(ATTEMPT_ID, USER_ID, TestOrganizations.TEST_ORGANIZATION, true, false))
                .thenReturn(AttemptLifeOutcomeResponse.pending(ATTEMPT_ID, 1))
                .thenReturn(AttemptLifeOutcomeResponse.confirmed(
                        ATTEMPT_ID, -1, "LIFE_CONSUMED", 1, Instant.parse("2026-10-10T15:05:00Z")));
        when(lifeReconciler.reconcile(ATTEMPT_ID)).thenReturn(true);

        mockMvc.perform(request("life-outcome", "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONFIRMED_LOSS"))
                .andExpect(jsonPath("$.life_delta").value(-1));

        verify(lifeOutcomes, times(2)).query(ATTEMPT_ID, USER_ID, TestOrganizations.TEST_ORGANIZATION, true, false);
    }

    @Test
    void aMaskedOrUnreconciledPendingOutcomeStaysPending() throws Exception {
        when(lifeOutcomes.query(ATTEMPT_ID, USER_ID, TestOrganizations.TEST_ORGANIZATION, true, false))
                .thenReturn(AttemptLifeOutcomeResponse.pending(
                        ATTEMPT_ID, null, AttemptLifeOutcomePendingReason.RESULTS_HIDDEN));

        mockMvc.perform(request("life-outcome", "STUDENT"))
                .andExpect(jsonPath("$.status").value("PENDING"));

        verifyNoInteractions(lifeReconciler);
        when(lifeOutcomes.query(ATTEMPT_ID, USER_ID, TestOrganizations.TEST_ORGANIZATION, true, false))
                .thenReturn(AttemptLifeOutcomeResponse.pending(ATTEMPT_ID, 1));
        when(lifeReconciler.reconcile(ATTEMPT_ID)).thenReturn(false);

        mockMvc.perform(request("life-outcome", "STUDENT"))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.result_revision").value(1));
    }

    @Test
    void aProfessorAndAnAdminCanReadLifeOutcomeWithTheirAccessFlags() throws Exception {
        when(lifeOutcomes.query(any(), any(), any(), anyBoolean(), anyBoolean()))
                .thenReturn(AttemptLifeOutcomeResponse.confirmed(
                        ATTEMPT_ID, 0, "SHIELD_PROTECTED", 2, Instant.parse("2026-10-10T15:05:00Z")));

        mockMvc.perform(request("life-outcome", "PROFESSOR")).andExpect(status().isOk());
        mockMvc.perform(request("life-outcome", "ADMIN")).andExpect(status().isOk());

        verify(lifeOutcomes).query(ATTEMPT_ID, USER_ID, TestOrganizations.TEST_ORGANIZATION, false, true);
        verify(lifeOutcomes).query(ATTEMPT_ID, USER_ID, TestOrganizations.TEST_ORGANIZATION, false, false);
    }

    @Test
    void lifeOutcomeEnforcesOwnershipCourseAccessAndPrincipalRules() throws Exception {
        when(lifeOutcomes.query(ATTEMPT_ID, USER_ID, TestOrganizations.TEST_ORGANIZATION, true, false))
                .thenThrow(new AttemptOwnershipException());
        when(lifeOutcomes.query(ATTEMPT_ID, USER_ID, TestOrganizations.TEST_ORGANIZATION, false, true))
                .thenThrow(new CourseAccessDeniedException("not assigned"));

        mockMvc.perform(request("life-outcome", "STUDENT")).andExpect(status().isForbidden());
        mockMvc.perform(request("life-outcome", "PROFESSOR")).andExpect(status().isForbidden());
        mockMvc.perform(request("life-outcome", "GESTOR")).andExpect(status().isForbidden());
        mockMvc.perform(get(privatePath + "/attempts/" + ATTEMPT_ID + "/life-outcome")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.SERVICE_ID, "roadmap")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(privatePath + "/attempts/" + ATTEMPT_ID + "/life-outcome"))
                .andExpect(status().isUnauthorized());
    }

    // --- Economic Breakdown ---------------------------------------------------------------------

    @Test
    void aStudentReadsConfirmedEconomicBreakdownInSnakeCase() throws Exception {
        UUID itemInstanceId = UUID.randomUUID();
        AttemptEconomicBreakdownResponse breakdown = new AttemptEconomicBreakdownResponse(
                ATTEMPT_ID,
                EconomicBreakdownSource.ACCOUNTING,
                1,
                "SETTLED",
                false,
                new AttemptEconomicLivesResponse(EconomicBlockStatus.CONFIRMED, -1, "LIFE_DEDUCTED"),
                new AttemptEconomicCoinsResponse(EconomicBlockStatus.CONFIRMED, new BigDecimal("12.50")),
                new AttemptEconomicItemsResponse(
                        EconomicBlockStatus.CONFIRMED,
                        List.of(new AttemptEconomicItemSummaryResponse(
                                itemInstanceId, "Escudo", "SHIELD", "ABSORB_FAILURE", 1, "gold", 1, 1, 2)),
                        List.of(new AttemptEconomicItemEntryResponse(
                                1, Instant.parse("2026-11-12T19:00:00Z"), itemInstanceId,
                                "RESOLVED", true, 1, 2))),
                new AttemptEconomicAccountNowResponse(
                        Instant.parse("2026-11-12T20:00:00Z"), 2, 0, 3, new BigDecimal("120.00")));
        when(economicBreakdowns.query(ATTEMPT_ID, USER_ID, TestOrganizations.TEST_ORGANIZATION, true, false))
                .thenReturn(breakdown);

        mockMvc.perform(request("economic-breakdown", "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attempt_id").value(ATTEMPT_ID.toString()))
                .andExpect(jsonPath("$.source").value("ACCOUNTING"))
                .andExpect(jsonPath("$.result_revision").value(1))
                .andExpect(jsonPath("$.settlement_status").value("SETTLED"))
                .andExpect(jsonPath("$.reversed").value(false))
                .andExpect(jsonPath("$.lives.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.lives.net_life_delta").value(-1))
                .andExpect(jsonPath("$.lives.life_reason").value("LIFE_DEDUCTED"))
                .andExpect(jsonPath("$.coins.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.coins.net_amount").value(12.50))
                .andExpect(jsonPath("$.items.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.items.summary[0].item_instance_id").value(itemInstanceId.toString()))
                .andExpect(jsonPath("$.items.summary[0].net_charges_spent").value(1))
                .andExpect(jsonPath("$.items.entries[0].transition_type").value("RESOLVED"))
                .andExpect(jsonPath("$.account_now.current_lives").value(2))
                .andExpect(jsonPath("$.attemptId").doesNotExist())
                .andExpect(jsonPath("$.resultRevision").doesNotExist())
                .andExpect(jsonPath("$.accountNow").doesNotExist());
    }

    @Test
    void aProfessorAndAnAdminReadEconomicBreakdownWithNullAccountNow() throws Exception {
        AttemptEconomicBreakdownResponse breakdownWithoutAccountNow = new AttemptEconomicBreakdownResponse(
                ATTEMPT_ID,
                EconomicBreakdownSource.ACCOUNTING,
                1,
                "SETTLED",
                false,
                new AttemptEconomicLivesResponse(EconomicBlockStatus.CONFIRMED, -1, "LIFE_DEDUCTED"),
                new AttemptEconomicCoinsResponse(EconomicBlockStatus.CONFIRMED, new BigDecimal("12.50")),
                new AttemptEconomicItemsResponse(EconomicBlockStatus.CONFIRMED, List.of(), List.of()),
                null);
        when(economicBreakdowns.query(ATTEMPT_ID, USER_ID, TestOrganizations.TEST_ORGANIZATION, false, true))
                .thenReturn(breakdownWithoutAccountNow);
        when(economicBreakdowns.query(ATTEMPT_ID, USER_ID, TestOrganizations.TEST_ORGANIZATION, false, false))
                .thenReturn(breakdownWithoutAccountNow);

        mockMvc.perform(request("economic-breakdown", "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.source").value("ACCOUNTING"))
                .andExpect(jsonPath("$.lives.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.account_now").value(Matchers.nullValue()));

        mockMvc.perform(request("economic-breakdown", "ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.source").value("ACCOUNTING"))
                .andExpect(jsonPath("$.account_now").value(Matchers.nullValue()));

        verify(economicBreakdowns).query(ATTEMPT_ID, USER_ID, TestOrganizations.TEST_ORGANIZATION, false, true);
        verify(economicBreakdowns).query(ATTEMPT_ID, USER_ID, TestOrganizations.TEST_ORGANIZATION, false, false);
    }

    @Test
    void economicBreakdownEnforcesOwnershipCourseAccessAndPrincipalRules() throws Exception {
        when(economicBreakdowns.query(ATTEMPT_ID, USER_ID, TestOrganizations.TEST_ORGANIZATION, true, false))
                .thenThrow(new AttemptOwnershipException());
        when(economicBreakdowns.query(ATTEMPT_ID, USER_ID, TestOrganizations.TEST_ORGANIZATION, false, true))
                .thenThrow(new CourseAccessDeniedException("not assigned"));
        when(economicBreakdowns.query(ATTEMPT_ID, USER_ID, TestOrganizations.TEST_ORGANIZATION, false, false))
                .thenReturn(AttemptEconomicBreakdownResponse.disabled(ATTEMPT_ID));

        mockMvc.perform(request("economic-breakdown", "STUDENT")).andExpect(status().isForbidden());
        mockMvc.perform(request("economic-breakdown", "PROFESSOR")).andExpect(status().isForbidden());
        mockMvc.perform(request("economic-breakdown", "ADMIN")).andExpect(status().isOk());
        mockMvc.perform(request("economic-breakdown", "GESTOR")).andExpect(status().isForbidden());
        mockMvc.perform(get(privatePath + "/attempts/" + ATTEMPT_ID + "/economic-breakdown")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.SERVICE_ID, "roadmap")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(privatePath + "/attempts/" + ATTEMPT_ID + "/economic-breakdown"))
                .andExpect(status().isUnauthorized());
    }
}
