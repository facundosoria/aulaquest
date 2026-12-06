package ar.edu.utn.frc.tup.p4.shared.integration.theoretical.client;

import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.dto.TheoreticalAttemptCreationRequest;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.dto.TheoreticalAttemptCreationResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.dto.TheoreticalAttemptFinalizedResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.dto.TheoreticalContentDescriptorResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.dto.TheoreticalContentExistsResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.dto.TheoreticalCorrectionResponse;
import java.util.UUID;
import org.springframework.util.StringUtils;

/** Validates the shape and identity of Tema 04 answers. */
final class TheoreticalResponseChecks {
    private TheoreticalResponseChecks() {
    }

    /** Checks a content confirmation.
     * @param response content confirmation, may be null
     * @param challengeId expected challenge
     * @return whether it is well formed
     */
    static boolean validContentExists(TheoreticalContentExistsResponse response, UUID challengeId) {
        return response != null && challengeId.equals(response.challengeId());
    }

    /** Checks a content descriptor.
     * @param response content descriptor, may be null
     * @param challengeId expected challenge
     * @return whether it is well formed
     */
    static boolean validDescriptor(TheoreticalContentDescriptorResponse response, UUID challengeId) {
        return response != null && challengeId.equals(response.challengeId())
                && StringUtils.hasText(response.sourceRevision());
    }

    /** Checks an opening answer.
     * @param response opening answer, may be null
     * @param request original opening
     * @return whether it carries the requested identity and STARTED status
     */
    static boolean validOpening(TheoreticalAttemptCreationResponse response,
            TheoreticalAttemptCreationRequest request) {
        return response != null && request.attemptId().equals(response.attemptId())
                && request.theoreticalChallengeId().equals(response.theoreticalChallengeId())
                && "STARTED".equals(response.status());
    }

    /** Checks a finalization state.
     * @param response finalization state, may be null
     * @param attemptId expected attempt
     * @return whether it is well formed
     */
    static boolean validFinalization(TheoreticalAttemptFinalizedResponse response, UUID attemptId) {
        return response != null && attemptId.equals(response.attemptId())
                && !(response.finalized() && response.submissionDatetime() == null);
    }

    /** Checks a correction.
     * @param response correction, may be null
     * @param attemptId expected attempt
     * @return whether it is a completed, graded correction
     */
    static boolean validCorrection(TheoreticalCorrectionResponse response, UUID attemptId) {
        return response != null && attemptId.equals(response.attemptId())
                && "COMPLETED".equals(response.status()) && response.quality() != null;
    }
}
