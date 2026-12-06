package ar.edu.utn.frc.tup.p4.events.kafka;

/**
 * Payload of the event that tells the professor who asked for a retest that the batch finished
 * ({@code PRACTICAL_RETEST_FINISHED}, version 1). Its keys are camelCase on purpose: this is the one exception to the
 * snake_case keys the other payloads of this package declare (for example {@code GradeRectifiedPayload}), because
 * camelCase is the contract the Notifications consumer publishes and reads ({@code challengeId}, {@code batchId},
 * {@code docenteId}; 2026-P4-BE/tpi-notifications#463). Do not convert them.
 * @param challengeId the challenge the batch belongs to
 * @param batchId the batch, a UUID
 * @param docenteId the professor who asked for the batch and who is notified
 * @param rising submissions whose grade would rise
 * @param falling submissions whose grade would fall
 * @param unchanged submissions whose grade would stay
 * @param failed submissions that could not be run or ended without a grade
 * @param total submissions of the batch
 */
@SuppressWarnings("PMD.CommentSize")
public record RetestFinishedPayload(String challengeId, String batchId, String docenteId, int rising, int falling,
        int unchanged, int failed, int total) {
}
