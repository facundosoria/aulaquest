package ar.edu.utn.frc.tup.p4.events;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/** Payload contracts consumed from the LLM Evaluation service. */
public interface LlmEvaluationEventPayloads {

    // Calibration event. Line comments: a Javadoc would need too many @param tags.
    record CalibrationActivated(
            // Cohort the calibration belongs to; the wire field is course_id.
            UUID courseId,
            // Activation that is now in force.
            UUID activationId,
            // COURSE or PLATFORM.
            String scope,
            // Calibration run that backed the activation.
            UUID calibrationRunId,
            // Challenge of a section-scoped activation, null for a cohort.
            UUID challengeId,
            // Moment the activation happened.
            Instant occurredAt) {
    }

    // Suspension of the calibration in force.
    record CalibrationSuspended(
            // Cohort the calibration belongs to.
            UUID courseId,
            // Activation that was suspended.
            UUID activationId,
            // COURSE or PLATFORM.
            String scope,
            // Stable reason, such as NEW_GOLDEN_SET_VERSION.
            String reasonCode,
            // Moment the suspension happened.
            Instant occurredAt) {
    }

    // Result of a calibration run, for APPROVED and OUT_OF_TOLERANCE.
    record CalibrationRunResult(
            // Cohort the run belongs to.
            UUID courseId,
            // Run that finished.
            UUID calibrationRunId,
            // Global deviation measured by the run.
            BigDecimal deviationMetric,
            // Per-dimension deviations measured by the run.
            Map<String, Object> dimensionDeviations,
            // Moment the result happened.
            Instant occurredAt) {
    }

    // A run that could not finish. It has failed_at instead of occurred_at.
    record CalibrationRunFailed(
            // Cohort the run belongs to.
            UUID courseId,
            // Run that failed.
            UUID calibrationRunId,
            // Stable human-readable reason.
            String reason,
            // Moment the run failed.
            Instant failedAt) {
    }

    /**
     * A material was indexed and is available to the tutor.
     *
     * @param materialId content that was indexed
     * @param version version of the material
     * @param chunkCount fragments the tutor can search
     */
    record MaterialIndexed(UUID materialId, int version, int chunkCount) {
    }

    /**
     * A material could not be indexed.
     * @param materialId content that failed
     * @param version version of the material
     * @param failureReason stable code of the failure
     * @param subReason stable sub-code that narrows the reason, or null
     * @param humanHint human-readable hint on how to fix it, or null
     */
    record MaterialIndexingFailed(UUID materialId, int version, String failureReason,
                                  String subReason, String humanHint) {
    }
}
