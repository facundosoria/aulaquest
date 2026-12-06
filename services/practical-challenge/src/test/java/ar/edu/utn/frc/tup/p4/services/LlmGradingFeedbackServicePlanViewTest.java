package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.AttemptGradeAdjustmentService;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustment;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentOrigin;
import ar.edu.utn.frc.tup.p4.dtos.GradingPlanDocument;
import ar.edu.utn.frc.tup.p4.dtos.GradingPlanViews;
import ar.edu.utn.frc.tup.p4.engine.rubric.feedback.GradingFeedbackContent;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanPublicationEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanRunItemEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanVersionEntity;
import ar.edu.utn.frc.tup.p4.entities.LlmGradingFeedbackEntity;
import ar.edu.utn.frc.tup.p4.entities.LlmGradingInferenceEntity;
import ar.edu.utn.frc.tup.p4.entities.TeacherCorrectionEntity;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanRunItemJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LlmGradingFeedbackJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LlmGradingInferenceJpaRepository;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.repositories.TeacherCorrectionJpaRepository;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** What the published view of a plan run says about the AI criteria that were pending or in review. */
class LlmGradingFeedbackServicePlanViewTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String ATTEMPT = "attempt-1";

    private final UUID runId = UUID.randomUUID();
    private final UUID planVersionId = UUID.randomUUID();
    private final EntityManager em = mock(EntityManager.class);
    private final LlmGradingFeedbackJpaRepository feedback = mock(LlmGradingFeedbackJpaRepository.class);
    private final TeacherCorrectionJpaRepository teacherCorrections = mock(TeacherCorrectionJpaRepository.class);
    private final AttemptGradeAdjustmentService adjustments = mock(AttemptGradeAdjustmentService.class);
    private final GradingPlanRunItemJpaRepository planItems = mock(GradingPlanRunItemJpaRepository.class);
    private final LlmGradingInferenceJpaRepository inferences = mock(LlmGradingInferenceJpaRepository.class);
    private LlmGradingFeedbackService service;

    @BeforeEach
    void setUp() {
        service = new LlmGradingFeedbackService(null, null, feedback, null, inferences, teacherCorrections,
                mock(EngineCorrectionJpaRepository.class), null, null, em, Clock.systemUTC(), null, null, null,
                adjustments, planItems);
        String content = JSON.writeValueAsString(new GradingFeedbackContent("Summary", List.of(
                new GradingFeedbackContent.CriterionFeedback("code_quality", "Looks fine")), List.of(), "en"));
        var published = mock(LlmGradingFeedbackEntity.class);
        when(published.getId()).thenReturn(UUID.randomUUID());
        when(published.getAttemptId()).thenReturn(ATTEMPT);
        when(published.getGrade()).thenReturn(new BigDecimal("80.00"));
        when(published.getRevision()).thenReturn(1);
        when(published.getPublishedAt()).thenReturn(Instant.parse("2026-11-04T10:00:00Z"));
        when(published.getPlanRunId()).thenReturn(runId);
        when(published.getPublishedContent()).thenReturn(content);
        when(feedback.findByAttemptId(ATTEMPT)).thenReturn(Optional.of(published));
        when(teacherCorrections.findFirstByAttemptIdOrderByVersionDescCreationDatetimeDesc(ATTEMPT))
                .thenReturn(Optional.empty());
        when(adjustments.latest(ATTEMPT)).thenReturn(Optional.empty());
    }

    /** The explanation stored by a provisional publication: the AI item left the calculation. */
    private void storedProvisionalResult() {
        var tests = item("short_functions", GradingPlan.Source.DETERMINISTIC, "40", false, "80");
        var ai = item("code_quality", GradingPlan.Source.NON_DETERMINISTIC, "60", true, null);
        var result = new GradingPlanViews.Result(planVersionId, new BigDecimal("80.00"), true, List.of(),
                List.of(tests, ai), null, true);
        var publication = mock(GradingPlanPublicationEntity.class);
        when(publication.getResultContent()).thenReturn(JSON.writeValueAsString(result));
        when(em.find(GradingPlanPublicationEntity.class, runId)).thenReturn(publication);
        var document = new GradingPlanDocument(1, ProgrammingLanguage.JAVA, new BigDecimal("60"), List.of(
                planItem("short_functions", GradingPlan.Source.DETERMINISTIC,
                        GradingPlanDocument.ReferenceType.CATALOG_CRITERION, "40"),
                planItem("code_quality", GradingPlan.Source.NON_DETERMINISTIC,
                        GradingPlanDocument.ReferenceType.LLM_CRITERION, "60")), List.of());
        var version = mock(GradingPlanVersionEntity.class);
        when(version.getDocumentContent()).thenReturn(JSON.writeValueAsString(document));
        when(em.find(GradingPlanVersionEntity.class, planVersionId)).thenReturn(version);
    }

    private static GradingPlanDocument.Item planItem(String id, GradingPlan.Source source,
            GradingPlanDocument.ReferenceType type, String weight) {
        return new GradingPlanDocument.Item(id, source, type, id, new BigDecimal(weight), 1, null,
                new GradingPlanDocument.Configuration(id, "Description of " + id, Map.of()));
    }

    private static GradingPlanViews.ItemResult item(String id, GradingPlan.Source source, String weight,
            boolean notApplicable, String score) {
        var value = score == null ? null : new BigDecimal(score);
        return new GradingPlanViews.ItemResult(id, id, source, new BigDecimal(weight),
                notApplicable ? BigDecimal.ZERO : new BigDecimal(weight), notApplicable, 1, null, value, value, value,
                id, "Description of " + id, null, null, null, false, null);
    }

    private static GradingPlanRunItemEntity row(String itemId, GradingPlanItemResult.State state, String score) {
        var row = mock(GradingPlanRunItemEntity.class);
        when(row.getItemId()).thenReturn(itemId);
        when(row.getState()).thenReturn(state);
        when(row.result()).thenReturn(new GradingPlanItemResult(itemId, state,
                score == null ? null : new BigDecimal(score)));
        return row;
    }

    private void liveRows(GradingPlanItemResult.State aiState) {
        var tests = row("short_functions", GradingPlanItemResult.State.EVALUATED, "80");
        var ai = row("code_quality", aiState, aiState == GradingPlanItemResult.State.EVALUATED ? "90" : null);
        when(planItems.findAllByRunIdOrderByItemId(runId)).thenReturn(List.of(tests, ai));
    }

    private void latestRevision(GradeAdjustmentOrigin origin) {
        var latest = mock(GradeAdjustment.class);
        when(latest.origin()).thenReturn(origin);
        when(latest.quality()).thenReturn(new BigDecimal("55.00"));
        when(adjustments.latest(ATTEMPT)).thenReturn(Optional.of(latest));
    }

    private GradingPlanViews.Result view() {
        return service.publishedForAttempt(ATTEMPT).orElseThrow().gradingPlan();
    }

    @Test
    void anItemInReviewKeepsTheGradeProvisionalUntilTheTeacherActs() {
        storedProvisionalResult();
        liveRows(GradingPlanItemResult.State.REVIEW_REQUIRED);

        assertThat(view().provisional()).isTrue();
    }

    @Test
    void aManualGradeEndsTheProvisionalState() {
        storedProvisionalResult();
        liveRows(GradingPlanItemResult.State.REVIEW_REQUIRED);
        latestRevision(GradeAdjustmentOrigin.MANUAL);

        assertThat(view().provisional()).isFalse();
    }

    @Test
    void anIntegritySanctionEndsTheProvisionalState() {
        storedProvisionalResult();
        liveRows(GradingPlanItemResult.State.REVIEW_REQUIRED);
        latestRevision(GradeAdjustmentOrigin.INTEGRITY);

        assertThat(view().provisional()).isFalse();
    }

    @Test
    void aTeacherCorrectionEndsTheProvisionalState() {
        storedProvisionalResult();
        liveRows(GradingPlanItemResult.State.REVIEW_REQUIRED);
        when(teacherCorrections.findFirstByAttemptIdOrderByVersionDescCreationDatetimeDesc(ATTEMPT))
                .thenReturn(Optional.of(mock(TeacherCorrectionEntity.class)));

        assertThat(view().provisional()).isFalse();
    }

    @Test
    void aPendingItemKeepsTheGradeProvisionalEvenAfterTheTeacherActed() {
        storedProvisionalResult();
        liveRows(GradingPlanItemResult.State.AI_PENDING);
        latestRevision(GradeAdjustmentOrigin.MANUAL);

        var result = view();

        assertThat(result.provisional()).isTrue();
        assertThat(result.items()).filteredOn(GradingPlanViews.ItemResult::aiPending).hasSize(1);
    }

    @Test
    void afterARectificationTheAiCriterionShowsItsScore() {
        storedProvisionalResult();
        liveRows(GradingPlanItemResult.State.EVALUATED);

        var result = view();

        var ai = result.items().stream().filter(item -> "code_quality".equals(item.itemId())).findFirst().orElseThrow();
        assertThat(ai.notApplicable()).isFalse();
        assertThat(ai.score()).isEqualByComparingTo("90");
        assertThat(ai.effectiveWeight()).isEqualByComparingTo("60");
        assertThat(ai.exactContribution()).isEqualByComparingTo("54");
        assertThat(ai.contribution()).isEqualByComparingTo("54");
        assertThat(ai.label()).isEqualTo("code_quality");
        assertThat(ai.description()).isEqualTo("Description of code_quality");
        var tests = result.items().stream().filter(item -> "short_functions".equals(item.itemId())).findFirst()
                .orElseThrow();
        assertThat(tests.effectiveWeight()).isEqualByComparingTo("40");
        assertThat(tests.contribution()).isEqualByComparingTo("32");
        assertThat(result.automaticGrade()).isEqualByComparingTo("86");
        assertThat(result.provisional()).isFalse();
    }

    @Test
    void aLateAnswerStillShowsItsScoreWhileAnotherAiItemWaitsForTheTeacher() {
        var tests = item("short_functions", GradingPlan.Source.DETERMINISTIC, "40", false, "80");
        var first = item("code_quality", GradingPlan.Source.NON_DETERMINISTIC, "30", true, null);
        var second = item("naming", GradingPlan.Source.NON_DETERMINISTIC, "30", true, null);
        var stored = new GradingPlanViews.Result(planVersionId, new BigDecimal("80.00"), true, List.of(),
                List.of(tests, first, second), null, true);
        var publication = mock(GradingPlanPublicationEntity.class);
        when(publication.getResultContent()).thenReturn(JSON.writeValueAsString(stored));
        when(em.find(GradingPlanPublicationEntity.class, runId)).thenReturn(publication);
        var document = new GradingPlanDocument(1, ProgrammingLanguage.JAVA, new BigDecimal("60"), List.of(
                planItem("short_functions", GradingPlan.Source.DETERMINISTIC,
                        GradingPlanDocument.ReferenceType.CATALOG_CRITERION, "40"),
                planItem("code_quality", GradingPlan.Source.NON_DETERMINISTIC,
                        GradingPlanDocument.ReferenceType.LLM_CRITERION, "30"),
                planItem("naming", GradingPlan.Source.NON_DETERMINISTIC,
                        GradingPlanDocument.ReferenceType.LLM_CRITERION, "30")), List.of());
        var version = mock(GradingPlanVersionEntity.class);
        when(version.getDocumentContent()).thenReturn(JSON.writeValueAsString(document));
        when(em.find(GradingPlanVersionEntity.class, planVersionId)).thenReturn(version);
        var rows = List.of(row("short_functions", GradingPlanItemResult.State.EVALUATED, "80"),
                row("code_quality", GradingPlanItemResult.State.EVALUATED, "90"),
                row("naming", GradingPlanItemResult.State.REVIEW_REQUIRED, null));
        when(planItems.findAllByRunIdOrderByItemId(runId)).thenReturn(rows);

        var result = view();

        var answered = result.items().stream().filter(item -> "code_quality".equals(item.itemId())).findFirst()
                .orElseThrow();
        assertThat(answered.notApplicable()).isFalse();
        assertThat(answered.score()).isEqualByComparingTo("90");
        assertThat(result.automaticGrade()).isEqualByComparingTo("84.29");
        assertThat(result.provisional()).isTrue();
    }

    @Test
    void aRunThatWasNeverProvisionalIsReadUnchanged() {
        var tests = item("short_functions", GradingPlan.Source.DETERMINISTIC, "40", false, "80");
        var ai = item("code_quality", GradingPlan.Source.NON_DETERMINISTIC, "60", false, "70");
        var stored = new GradingPlanViews.Result(planVersionId, new BigDecimal("74.00"), true, List.of(),
                List.of(tests, ai), null, false);
        var publication = mock(GradingPlanPublicationEntity.class);
        when(publication.getResultContent()).thenReturn(JSON.writeValueAsString(stored));
        when(em.find(GradingPlanPublicationEntity.class, runId)).thenReturn(publication);
        liveRows(GradingPlanItemResult.State.EVALUATED);

        var result = view();

        assertThat(result.automaticGrade()).isEqualByComparingTo("74.00");
        assertThat(result.items()).extracting(GradingPlanViews.ItemResult::score)
                .usingElementComparator(BigDecimal::compareTo).containsExactly(new BigDecimal("80"),
                        new BigDecimal("70"));
        org.mockito.Mockito.verify(em, org.mockito.Mockito.never()).find(GradingPlanVersionEntity.class,
                planVersionId);
    }

    private static LlmGradingInferenceEntity ledgerRow(String scope, String model, String fallbackReason) {
        var row = mock(LlmGradingInferenceEntity.class);
        when(row.getPlanOperationId()).thenReturn(UUID.randomUUID());
        when(row.getCredentialScope()).thenReturn(scope);
        when(row.getModelId()).thenReturn(model);
        when(row.getFallbackReason()).thenReturn(fallbackReason);
        return row;
    }

    @Test
    void noTeacherKeyIsShownAsThePlainOrganizationKey() {
        var row = ledgerRow("ORGANIZATION", "deepseek-v4.1-flash", "NO_TEACHER_KEY");
        when(inferences.findAllByAttemptIdOrderById(ATTEMPT)).thenReturn(List.of(row));

        var graded = service.gradedWith(ATTEMPT).orElseThrow();

        assertThat(graded.credentialScope()).isEqualTo("ORGANIZATION");
        assertThat(graded.modelId()).isEqualTo("deepseek-v4.1-flash");
        assertThat(graded.fallbackReason()).isNull();
    }

    @Test
    void aRealFallbackWinsOverACleanOrganizationRow() {
        var plain = ledgerRow("ORGANIZATION", "model-a", "NO_TEACHER_KEY");
        var failed = ledgerRow("ORGANIZATION", "model-b", "TEACHER_KEY_REJECTED");
        when(inferences.findAllByAttemptIdOrderById(ATTEMPT)).thenReturn(List.of(plain, failed));

        var graded = service.gradedWith(ATTEMPT).orElseThrow();

        assertThat(graded.fallbackReason()).isEqualTo("TEACHER_KEY_REJECTED");
        assertThat(graded.modelId()).isEqualTo("model-b");
    }
}
