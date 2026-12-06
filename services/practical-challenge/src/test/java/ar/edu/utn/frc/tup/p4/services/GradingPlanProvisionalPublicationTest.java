package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.criteria.catalog.CriterionDescriptorMessages;
import ar.edu.utn.frc.tup.p4.dtos.GradingPlanDocument;
import ar.edu.utn.frc.tup.p4.engine.motor.MotorCorrectionPublisher;
import ar.edu.utn.frc.tup.p4.engine.motor.PublishedGradeStore;
import ar.edu.utn.frc.tup.p4.engine.rubric.feedback.GradingFeedbackContent;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingAiMetrics;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanMotorContract;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanRunEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanRunItemEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanVersionEntity;
import ar.edu.utn.frc.tup.p4.entities.LlmGradingFeedbackEntity;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.events.kafka.ChallengeCorrectedPayload;
import ar.edu.utn.frc.tup.p4.events.kafka.CorrectedCriterion;
import ar.edu.utn.frc.tup.p4.events.kafka.EventPublisher;
import ar.edu.utn.frc.tup.p4.llm.motor.MotorDeliveryStore;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.CorrectionDimensionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanLlmResultJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanPublicationJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanRunItemJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanRunJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanVersionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LlmGradingFeedbackJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LlmGradingInferenceJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.TeacherCorrectionJpaRepository;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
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
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class GradingPlanProvisionalPublicationTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final UUID runId = UUID.randomUUID();
    private final EntityManager em = mock(EntityManager.class);
    private final EventPublisher eventPublisher = mock(EventPublisher.class);
    private final GradingAiMetrics metrics = mock(GradingAiMetrics.class);
    private GradingPlanPublicationService service;

    /** Publishes a run whose tests criterion scored 80 and whose AI criterion is still pending. */
    private void publishRunWithPendingAi(String language) {
        var attempts = mock(AttemptJpaRepository.class);
        var runs = mock(GradingPlanRunJpaRepository.class);
        var items = mock(GradingPlanRunItemJpaRepository.class);
        var versions = mock(GradingPlanVersionJpaRepository.class);
        var inferences = mock(LlmGradingInferenceJpaRepository.class);
        @SuppressWarnings("unchecked")
        ObjectProvider<GradingPlanMotorContract> contract = mock(ObjectProvider.class);
        when(contract.getIfAvailable()).thenReturn((attempt, run, grade) -> { });
        var publishedGrades = mock(PublishedGradeStore.class);
        var motor = new MotorCorrectionPublisher(eventPublisher, mock(MotorDeliveryStore.class), publishedGrades);
        service = new GradingPlanPublicationService(attempts, runs, mock(EngineCorrectionJpaRepository.class),
                mock(CorrectionDimensionJpaRepository.class), new EngineCorrectionMapper(), items, versions,
                mock(GradingPlanLlmResultJpaRepository.class), mock(GradingPlanPublicationJpaRepository.class),
                mock(LlmGradingFeedbackJpaRepository.class), mock(TeacherCorrectionJpaRepository.class), inferences,
                mock(GradingFeedbackOwnerService.class), contract, motor, metrics, em, Clock.systemUTC());

        UUID planVersionId = UUID.randomUUID();
        var attempt = AttemptEntity.builder().id("attempt-1").submittedSha("a".repeat(40))
                .gradingMode("AUTOMATIC").build();
        attempt.recordFeedbackLanguage(language);
        when(runs.findAttemptIdentity(runId)).thenReturn(Optional.of("attempt-1"));
        when(attempts.findByIdWithChallengeForUpdate("attempt-1")).thenReturn(Optional.of(attempt));

        var document = new GradingPlanDocument(1, ProgrammingLanguage.JAVA, new BigDecimal("60"), List.of(
                item("short_functions", GradingPlan.Source.DETERMINISTIC,
                        GradingPlanDocument.ReferenceType.CATALOG_CRITERION, "40"),
                item("code_quality", GradingPlan.Source.NON_DETERMINISTIC,
                        GradingPlanDocument.ReferenceType.LLM_CRITERION, "60")), List.of());
        var version = mock(GradingPlanVersionEntity.class);
        when(version.getDocumentContent()).thenReturn(JSON.writeValueAsString(document));
        when(versions.findById(planVersionId)).thenReturn(Optional.of(version));

        var run = mock(GradingPlanRunEntity.class);
        when(run.getId()).thenReturn(runId);
        when(run.getAttemptId()).thenReturn("attempt-1");
        when(run.getPlanVersionId()).thenReturn(planVersionId);
        when(run.getSubmittedSha()).thenReturn("a".repeat(40));
        when(run.getExecutionId()).thenReturn(UUID.randomUUID());
        when(run.getState()).thenReturn(GradingPlanRunEntity.State.READY_TO_PUBLISH);
        when(runs.findLocked(runId)).thenReturn(Optional.of(run));

        var measured = row("short_functions", GradingPlanItemResult.State.EVALUATED, new BigDecimal("80"));
        when(measured.getStudentEvidence()).thenReturn("1 of 5 functions is over the limit.");
        var pending = row("code_quality", GradingPlanItemResult.State.AI_PENDING, null);
        UUID pendingOperation = UUID.randomUUID();
        when(pending.getId()).thenReturn(pendingOperation);
        when(items.findAllByRunIdOrderByItemId(runId)).thenReturn(List.of(measured, pending));
        when(items.findPendingAiOperations(runId)).thenReturn(List.of(pendingOperation));
        when(inferences.findAllByPlanRunIdOrderById(runId)).thenReturn(List.of());
        when(publishedGrades.planPinned("attempt-1")).thenReturn(true);
        when(publishedGrades.globalPlanRegistered(eq("attempt-1"), eq(runId), any())).thenReturn(true);

        assertThat(service.publish(runId)).contains(runId);
    }

    private static GradingPlanDocument.Item item(String id, GradingPlan.Source source,
            GradingPlanDocument.ReferenceType type, String weight) {
        return new GradingPlanDocument.Item(id, source, type, id, new BigDecimal(weight), 1, null,
                new GradingPlanDocument.Configuration(id, "Description of " + id, Map.of()));
    }

    private static GradingPlanRunItemEntity row(String itemId, GradingPlanItemResult.State state, BigDecimal score) {
        var row = mock(GradingPlanRunItemEntity.class);
        when(row.getItemId()).thenReturn(itemId);
        when(row.getState()).thenReturn(state);
        when(row.getScore()).thenReturn(score);
        when(row.result()).thenReturn(new GradingPlanItemResult(itemId, state, score));
        return row;
    }

    private GradingFeedbackContent publishedFeedback() {
        var captor = ArgumentCaptor.forClass(Object.class);
        verify(em, atLeastOnce()).persist(captor.capture());
        var entity = captor.getAllValues().stream().filter(LlmGradingFeedbackEntity.class::isInstance)
                .map(LlmGradingFeedbackEntity.class::cast).findFirst().orElseThrow();
        return JSON.readValue(entity.getPublishedContent(), GradingFeedbackContent.class);
    }

    @Test
    void aRunWhoseAiItemIsPendingPublishesAProvisionalGradeWithoutIt() {
        publishRunWithPendingAi("en");

        var captor = ArgumentCaptor.forClass(ChallengeCorrectedPayload.class);
        verify(eventPublisher).publishChallengeCorrected(captor.capture());
        var payload = captor.getValue();
        assertThat(payload.quality()).isEqualByComparingTo("80");
        assertThat(payload.criteria()).extracting(CorrectedCriterion::criterionId)
                .containsExactly("short_functions");
        verify(metrics).provisionalPublished();
    }

    @Test
    void aProvisionalPublicationShowsThePendingTextInTheStudentLanguage() {
        publishRunWithPendingAi("en");

        var pending = publishedFeedback().criteria().stream()
                .filter(value -> "code_quality".equals(value.criterionId())).findFirst().orElseThrow();
        assertThat(pending.feedback()).isEqualTo(CriterionDescriptorMessages.pendingFeedback("en"));
        assertThat(pending.feedback()).isNotEqualTo(CriterionDescriptorMessages.pendingFeedback("es"));
    }
}
