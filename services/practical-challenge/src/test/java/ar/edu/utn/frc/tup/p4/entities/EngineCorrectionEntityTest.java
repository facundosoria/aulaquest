package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.enums.CorrectionReason;
import ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/** Unit tests for {@link EngineCorrectionEntity} domain logic. */
class EngineCorrectionEntityTest {

    private EngineCorrectionEntity partialEntity() {
        return EngineCorrectionEntity.builder()
                .attempt(mock(AttemptEntity.class))
                .evaluationProfile(mock(EvaluationProfileEntity.class))
                .status(EngineCorrectionStatus.PARTIAL)
                .creationDatetime(Instant.now())
                .build();
    }

    @Test
    void applyOutcomeSetsStatusQualityVerdictAndExecution() {
        var entity = partialEntity();
        var execution = mock(ExecutionEntity.class);
        var quality = new BigDecimal("85.50");

        entity.applyOutcome(EngineCorrectionStatus.COMPLETED, quality, "APPROVED", execution);

        assertThat(entity.getStatus()).isEqualTo(EngineCorrectionStatus.COMPLETED);
        assertThat(entity.getQuality()).isEqualByComparingTo(quality);
        assertThat(entity.getSuggestedVerdict()).isEqualTo("APPROVED");
        assertThat(entity.getExecution()).isSameAs(execution);
    }

    @Test
    void applyFeedbackSetsFeedbackAndReason() {
        var entity = partialEntity();

        entity.applyFeedback("Some feedback", CorrectionReason.STUDENT_NO_COMPILE);

        assertThat(entity.getFeedback()).isEqualTo("Some feedback");
        assertThat(entity.getReason()).isEqualTo(CorrectionReason.STUDENT_NO_COMPILE);
    }

    @Test
    void applyFeedbackWithItemsSetsFeedbackItemsAndReason() {
        var entity = partialEntity();
        var itemsJson = "[{\"severity\":\"HIGH\"}]";

        entity.applyFeedback("Feedback", itemsJson, CorrectionReason.ENVIRONMENT_COMPILE_ERROR);

        assertThat(entity.getFeedback()).isEqualTo("Feedback");
        assertThat(entity.getFeedbackItems()).isEqualTo(itemsJson);
        assertThat(entity.getReason()).isEqualTo(CorrectionReason.ENVIRONMENT_COMPILE_ERROR);
    }

    @Test
    void recordRetryIncrementsCountAndRecordsSandboxId() {
        var entity = partialEntity();
        var execution = mock(ExecutionEntity.class);
        entity.applyOutcome(EngineCorrectionStatus.PARTIAL, null, null, execution);

        var recorded = entity.recordRetry("sandbox-123");

        assertThat(recorded).isTrue();
        assertThat(entity.getRetryCount()).isEqualTo(1);
    }

    @Test
    void recordRetryReturnsFalseWhenNotPartial() {
        var entity = EngineCorrectionEntity.builder()
                .attempt(mock(AttemptEntity.class))
                .evaluationProfile(mock(EvaluationProfileEntity.class))
                .status(EngineCorrectionStatus.COMPLETED)
                .creationDatetime(Instant.now())
                .build();

        var recorded = entity.recordRetry("sandbox-123");

        assertThat(recorded).isFalse();
        assertThat(entity.getRetryCount()).isZero();
    }

    @Test
    void markErrorSetsErrorStatusAndClearsQualityAndVerdict() {
        var entity = partialEntity();
        entity.applyOutcome(EngineCorrectionStatus.PARTIAL, new BigDecimal("50.00"), "PENDING", null);

        var marked = entity.markError();

        assertThat(marked).isTrue();
        assertThat(entity.getStatus()).isEqualTo(EngineCorrectionStatus.ERROR);
        assertThat(entity.getQuality()).isNull();
        assertThat(entity.getSuggestedVerdict()).isNull();
    }

    @Test
    void aCorrectionClosedBecauseItsWebStackCouldNotTravelCanBeRequeuedByATeacher() {
        var entity = partialEntity();
        entity.markError();
        entity.applyFeedback("The stack could not travel", CorrectionReason.WEB_STACK_NOT_DISPATCHABLE);

        assertThat(entity.isGivenUpForLackOfAnswer()).isTrue();
        assertThat(entity.requeue(Instant.now())).isTrue();
        assertThat(entity.getStatus()).isEqualTo(EngineCorrectionStatus.PARTIAL);
        assertThat(entity.getReason()).isNull();
        assertThat(entity.getRetryCount()).isZero();
    }

    @Test
    void aVerdictAboutTheRunCannotBeRequeued() {
        var entity = partialEntity();
        entity.markError();
        entity.applyFeedback("Does not compile", CorrectionReason.STUDENT_NO_COMPILE);

        assertThat(entity.isGivenUpForLackOfAnswer()).isFalse();
        assertThat(entity.requeue(Instant.now())).isFalse();
        assertThat(entity.getStatus()).isEqualTo(EngineCorrectionStatus.ERROR);
    }

    @Test
    void markErrorReturnsFalseWhenNotPartial() {
        var entity = EngineCorrectionEntity.builder()
                .attempt(mock(AttemptEntity.class))
                .evaluationProfile(mock(EvaluationProfileEntity.class))
                .status(EngineCorrectionStatus.COMPLETED)
                .creationDatetime(Instant.now())
                .build();

        var marked = entity.markError();

        assertThat(marked).isFalse();
        assertThat(entity.getStatus()).isEqualTo(EngineCorrectionStatus.COMPLETED);
    }
}
