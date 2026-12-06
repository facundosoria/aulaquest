package ar.edu.utn.frc.tup.p4.authoring.application;

import java.util.List;

/**
 * Input of a professor proposal decision.
 * @param challengeId the challenge id
 * @param proposalId the proposal id
 * @param teacherId the professor id from the gateway
 * @param decision ACCEPT or REJECT
 * @param acceptedPaths paths selected by the professor
 */
public record AuthoringDecisionCommand(String challengeId, String proposalId, String teacherId, String decision,
        List<String> acceptedPaths) {

    /**
     * Copies the accepted paths, preserving an absent list as null.
     */
    public AuthoringDecisionCommand {
        acceptedPaths = immutable(acceptedPaths);
    }

    private static List<String> immutable(List<String> paths) {
        return paths == null ? null : List.copyOf(paths);
    }
}
