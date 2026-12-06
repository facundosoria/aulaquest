package ar.edu.utn.frc.tup.p4.authoring.application;

import ar.edu.utn.frc.tup.p4.authoring.domain.AuthoringProposalEntity;
import ar.edu.utn.frc.tup.p4.authoring.domain.ChangeSet;

import java.util.List;

/**
 * Result of reading or deciding a proposal: the stored proposal, the validated
 * change set and the paths the professor accepted (all for a plain read).
 * @param proposal the persisted proposal
 * @param changeSet the validated change set
 * @param acceptedPaths the paths selected by the professor
 */
public record AuthoringProposalView(AuthoringProposalEntity proposal, ChangeSet changeSet,
        List<String> acceptedPaths) {

    /**
     * Copies the accepted paths, preserving an absent list as null.
     */
    public AuthoringProposalView {
        acceptedPaths = immutable(acceptedPaths);
    }

    private static List<String> immutable(List<String> paths) {
        return paths == null ? null : List.copyOf(paths);
    }
}
