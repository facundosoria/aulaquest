package ar.edu.utn.frc.tup.p4.assessment.regrade.application;

import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.RegradeOutcome;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.RegradeStatus;
import ar.edu.utn.frc.tup.p4.engine.EngineResult;
import ar.edu.utn.frc.tup.p4.engine.EngineResultStatus;

/**
 * Turns the engine's completed evaluation of a copy into the regrade outcome. Shared by the local
 * runner and the sandbox result handler, so both store the same states.
 */
@SuppressWarnings("PMD.CommentSize")
public final class EngineRegradeMapper {

    /**
     * Utility class: no instances.
     */
    private EngineRegradeMapper() {
    }

    /**
     * Maps a completed evaluation to a finished outcome.
     * @param result the completed evaluation
     * @return COMPLETED, NO_COMPILE or ERROR for any other engine state
     */
    public static RegradeOutcome finished(EngineResult result) {
        return RegradeOutcome.finished(statusOf(result.getStatus()), result.getQuality(), result.getVerdict(),
                result.getFeedbackItems(), result.getTypeGateMet());
    }

    private static RegradeStatus statusOf(EngineResultStatus status) {
        return switch (status) {
            case COMPLETED -> RegradeStatus.COMPLETED;
            case NO_COMPILE -> RegradeStatus.NO_COMPILE;
            default -> RegradeStatus.ERROR;
        };
    }
}
