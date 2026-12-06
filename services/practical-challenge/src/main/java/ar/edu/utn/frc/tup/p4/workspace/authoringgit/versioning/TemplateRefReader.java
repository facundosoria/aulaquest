package ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning;

/**
 * Reads the authoritative complete branch map of a challenge template from the
 * Git provider. The teacher proxy and the recovery service resolve the canonical
 * repository server-side; a client never supplies it.
 */
public interface TemplateRefReader {

    /**
     * Reads every {@code refs/heads/*} branch of the challenge template.
     * @param challengeId challenge id
     * @return the complete branch map
     */
    TemplateRefMap readBranchRefs(String challengeId);
}
