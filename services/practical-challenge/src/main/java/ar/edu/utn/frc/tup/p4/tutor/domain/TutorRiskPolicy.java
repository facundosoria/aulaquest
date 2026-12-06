package ar.edu.utn.frc.tup.p4.tutor.domain;

import ar.edu.utn.frc.tup.p4.enums.ChallengeType;

/**
 * Associates challenge modalities with the risk requested from the tutor.
 * Generation and response filtering remain the responsibility of LLM Service.
 */
public final class TutorRiskPolicy {

    private TutorRiskPolicy() {
    }

    /**
     * Resolves the risk for a supported challenge modality.
     * @param modality the modality stored on the challenge
     * @return the corresponding tutor risk
     * @throws IllegalArgumentException when the modality is missing
     */
    public static TutorRiskLevel riskFor(ChallengeType modality) {
        if (modality == null) {
            throw new IllegalArgumentException("Challenge modality is required to determine tutor risk");
        }
        return switch (modality) {
            case CODE_COMPLETION, BUG_HUNTING, BUG_FIXING, SOKOBAN_CODE_GATES, SQL_QUERY -> TutorRiskLevel.HIGH;
            case ALGORITHMS_WITH_AUTOMATIC_TESTS, REFACTORING,
                    ARCHITECTURE_AND_MICROSERVICES_MODELING, TIMED_HACKATHON -> TutorRiskLevel.MEDIUM;
            case VIRTUAL_PEER_CODE_REVIEW -> TutorRiskLevel.LOW;
        };
    }
}
