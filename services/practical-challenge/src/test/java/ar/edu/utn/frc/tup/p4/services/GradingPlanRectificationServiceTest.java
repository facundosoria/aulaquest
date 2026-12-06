package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.AttemptGradeAdjustmentService;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.AttemptGradeAdjustmentService.Base;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.AttemptGradeAdjustmentService.Revision;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustment;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentOrigin;
import ar.edu.utn.frc.tup.p4.dtos.GradingPlanDocument;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingAiMetrics;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanRunEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanRunItemEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanVersionEntity;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanLlmResultJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanVersionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LlmGradingFeedbackJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LlmGradingInferenceJpaRepository;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class GradingPlanRectificationServiceTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final AttemptGradeAdjustmentService adjustments = mock(AttemptGradeAdjustmentService.class);
    private final GradingPlanVersionJpaRepository versions = mock(GradingPlanVersionJpaRepository.class);
    private final GradingAiMetrics metrics = mock(GradingAiMetrics.class);
    private final LlmGradingInferenceJpaRepository inferences = mock(LlmGradingInferenceJpaRepository.class);
    private final GradingPlanRunEntity run = mock(GradingPlanRunEntity.class);
    private final UUID planVersionId = UUID.randomUUID();
    private final UUID operation = UUID.randomUUID();
    private GradingPlanRectificationService service;

    @BeforeEach
    void setUp() {
        service = new GradingPlanRectificationService(adjustments, versions, mock(EngineCorrectionJpaRepository.class),
                inferences, mock(GradingPlanLlmResultJpaRepository.class), mock(LlmGradingFeedbackJpaRepository.class), metrics,
                mock(EntityManager.class), Clock.systemUTC());
        var document = new GradingPlanDocument(1, ProgrammingLanguage.JAVA, new BigDecimal("60"), List.of(
                item("short_functions", GradingPlan.Source.DETERMINISTIC,
                        GradingPlanDocument.ReferenceType.CATALOG_CRITERION, "40"),
                item("code_quality", GradingPlan.Source.NON_DETERMINISTIC,
                        GradingPlanDocument.ReferenceType.LLM_CRITERION, "60")), List.of());
        var version = mock(GradingPlanVersionEntity.class);
        when(version.getDocumentContent()).thenReturn(JSON.writeValueAsString(document));
        when(versions.findById(planVersionId)).thenReturn(Optional.of(version));
        when(run.getId()).thenReturn(UUID.randomUUID());
        when(run.getAttemptId()).thenReturn("attempt-1");
        when(run.getPlanVersionId()).thenReturn(planVersionId);
        when(run.getExecutionId()).thenReturn(UUID.randomUUID());
    }

    private static GradingPlanDocument.Item item(String id, GradingPlan.Source source,
            GradingPlanDocument.ReferenceType type, String weight) {
        return new GradingPlanDocument.Item(id, source, type, id, new BigDecimal(weight), 1, null,
                new GradingPlanDocument.Configuration(id, "Description of " + id, Map.of()));
    }

    private static GradingPlanRunItemEntity row(String itemId, GradingPlanItemResult.State state, String score) {
        var row = mock(GradingPlanRunItemEntity.class);
        when(row.getId()).thenReturn(UUID.randomUUID());
        when(row.getItemId()).thenReturn(itemId);
        when(row.getState()).thenReturn(state);
        var value = score == null ? null : new BigDecimal(score);
        when(row.result()).thenReturn(new GradingPlanItemResult(itemId, state, value));
        return row;
    }

    private List<GradingPlanRunItemEntity> answeredRows() {
        return List.of(row("short_functions", GradingPlanItemResult.State.EVALUATED, "80"),
                row("code_quality", GradingPlanItemResult.State.EVALUATED, "90"));
    }

    @Test
    void aLateCompletionOfAPendingItemRectifiesThePublishedGrade() {
        var base = new Base(Optional.empty(), new BigDecimal("80.00"), UUID.randomUUID());
        when(adjustments.beginRevision("attempt-1")).thenReturn(base);

        assertThat(service.rectify(run, answeredRows(), operation)).isTrue();

        var captor = ArgumentCaptor.forClass(Revision.class);
        verify(adjustments).appendRevision(eq("attempt-1"), eq(GradingPlanRectificationService.SYSTEM_ACTOR),
                eq(base), captor.capture());
        assertThat(captor.getValue().quality()).isEqualByComparingTo("86");
        assertThat(captor.getValue().origin()).isEqualTo(GradeAdjustmentOrigin.AI_COMPLETION);
        assertThat(captor.getValue().reason()).isEqualTo("AI_COMPLETED");
        verify(metrics).rectified();
    }

    @Test
    void aGradeThatDoesNotChangeIsNotRectified() {
        when(adjustments.beginRevision("attempt-1")).thenReturn(
                new Base(Optional.empty(), new BigDecimal("86.00"), UUID.randomUUID()));

        assertThat(service.rectify(run, answeredRows(), operation)).isFalse();

        verify(adjustments, never()).appendRevision(any(), any(), any(), any());
    }

    @Test
    void aGradeSetByATeacherIsNeverOverwritten() {
        var manual = mock(GradeAdjustment.class);
        when(manual.origin()).thenReturn(GradeAdjustmentOrigin.MANUAL);
        when(adjustments.beginRevision("attempt-1")).thenReturn(
                new Base(Optional.of(manual), new BigDecimal("50.00"), UUID.randomUUID()));

        assertThat(service.rectify(run, answeredRows(), operation)).isFalse();

        verify(adjustments, never()).appendRevision(any(), any(), any(), any());
    }

    private void latestIs(GradeAdjustmentOrigin origin) {
        var latest = mock(GradeAdjustment.class);
        when(latest.origin()).thenReturn(origin);
        when(adjustments.beginRevision("attempt-1")).thenReturn(
                new Base(Optional.of(latest), new BigDecimal("0.00"), UUID.randomUUID()));
    }

    @Test
    void aLateAnswerNeverReplacesAnIntegritySanction() {
        latestIs(GradeAdjustmentOrigin.INTEGRITY);

        assertThat(service.rectify(run, answeredRows(), operation)).isFalse();

        verify(adjustments, never()).appendRevision(any(), any(), any(), any());
    }

    @Test
    void aLateAnswerNeverReplacesARetestGrade() {
        latestIs(GradeAdjustmentOrigin.RETEST);

        assertThat(service.rectify(run, answeredRows(), operation)).isFalse();

        verify(adjustments, never()).appendRevision(any(), any(), any(), any());
    }

    @Test
    void aLateAnswerNeverReplacesARecalculatedGrade() {
        latestIs(GradeAdjustmentOrigin.RECALCULATION);

        assertThat(service.rectify(run, answeredRows(), operation)).isFalse();

        verify(adjustments, never()).appendRevision(any(), any(), any(), any());
    }

    @Test
    void aLateAnswerStillCorrectsAnEarlierAiCompletion() {
        latestIs(GradeAdjustmentOrigin.AI_COMPLETION);

        assertThat(service.rectify(run, answeredRows(), operation)).isTrue();

        verify(adjustments).appendRevision(eq("attempt-1"), eq(GradingPlanRectificationService.SYSTEM_ACTOR),
                any(), any());
    }

    private void planOf(GradingPlanDocument document) {
        var version = mock(GradingPlanVersionEntity.class);
        when(version.getDocumentContent()).thenReturn(JSON.writeValueAsString(document));
        when(versions.findById(planVersionId)).thenReturn(Optional.of(version));
        when(adjustments.beginRevision("attempt-1")).thenReturn(
                new Base(Optional.empty(), new BigDecimal("80.00"), UUID.randomUUID()));
    }

    @Test
    void aLateAnswerAppliesWhileAnotherAiItemWaitsForTheTeacher() {
        planOf(new GradingPlanDocument(1, ProgrammingLanguage.JAVA, new BigDecimal("60"), List.of(
                item("short_functions", GradingPlan.Source.DETERMINISTIC,
                        GradingPlanDocument.ReferenceType.CATALOG_CRITERION, "40"),
                item("code_quality", GradingPlan.Source.NON_DETERMINISTIC,
                        GradingPlanDocument.ReferenceType.LLM_CRITERION, "30"),
                item("naming", GradingPlan.Source.NON_DETERMINISTIC,
                        GradingPlanDocument.ReferenceType.LLM_CRITERION, "30")), List.of()));
        var rows = List.of(row("short_functions", GradingPlanItemResult.State.EVALUATED, "80"),
                row("code_quality", GradingPlanItemResult.State.EVALUATED, "90"),
                row("naming", GradingPlanItemResult.State.REVIEW_REQUIRED, null));

        assertThat(service.rectify(run, rows, operation)).isTrue();

        var captor = ArgumentCaptor.forClass(Revision.class);
        verify(adjustments).appendRevision(eq("attempt-1"), eq(GradingPlanRectificationService.SYSTEM_ACTOR),
                any(), captor.capture());
        // The weight of the item in review goes to the others: (80 * 40 + 90 * 30) / 70.
        assertThat(captor.getValue().quality()).isEqualByComparingTo("84.29");
    }

    @Test
    void anItemInReviewThatHasALedgerRowIsAnAiItemEvenWhenItsSourceIsNotTheAi() {
        planOf(new GradingPlanDocument(1, ProgrammingLanguage.JAVA, new BigDecimal("60"), List.of(
                item("short_functions", GradingPlan.Source.DETERMINISTIC,
                        GradingPlanDocument.ReferenceType.CATALOG_CRITERION, "40"),
                item("code_quality", GradingPlan.Source.NON_DETERMINISTIC,
                        GradingPlanDocument.ReferenceType.LLM_CRITERION, "30"),
                item("tool_check", GradingPlan.Source.DETERMINISTIC,
                        GradingPlanDocument.ReferenceType.CATALOG_CRITERION, "30")), List.of()));
        var external = row("tool_check", GradingPlanItemResult.State.REVIEW_REQUIRED, null);
        when(inferences.existsById(external.getId())).thenReturn(true);
        var rows = List.of(row("short_functions", GradingPlanItemResult.State.EVALUATED, "80"),
                row("code_quality", GradingPlanItemResult.State.EVALUATED, "90"), external);

        assertThat(service.rectify(run, rows, operation)).isTrue();
    }

    @Test
    void anItemInReviewThatIsNotAnAiItemStillRefusesTheGrade() {
        when(adjustments.beginRevision("attempt-1")).thenReturn(
                new Base(Optional.empty(), new BigDecimal("80.00"), UUID.randomUUID()));
        var rows = List.of(row("short_functions", GradingPlanItemResult.State.REVIEW_REQUIRED, null),
                row("code_quality", GradingPlanItemResult.State.EVALUATED, "90"));

        assertThat(service.rectify(run, rows, operation)).isFalse();

        verify(adjustments, never()).appendRevision(any(), any(), any(), any());
    }
}
