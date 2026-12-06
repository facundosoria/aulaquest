package ar.edu.utn.frc.tup.p4.clients;

import java.time.Instant;
import java.util.UUID;

/**
 * Calibration that LLM Evaluation reports as active for a cohort.
 *
 * @param courseId cohort the calibration belongs to
 * @param calibrationRunId run that backed the activation
 * @param activatedAt moment the activation happened
 */
public record ActiveCalibration(UUID courseId, UUID calibrationRunId, Instant activatedAt) {
}
