package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential;

import java.util.Optional;

/**
 * Resolves the current owner and canonical repository of a challenge for the
 * teacher Git path. The proxy never accepts a repository from the URL: it
 * resolves it here, server-side.
 */
public interface TeacherGitChallengeAccessPort {

    /**
     * Resolves a challenge only when the caller is still its creator.
     * @param challengeId the challenge id
     * @param ownerUserId the professor id carried by the credential
     * @return the owner and canonical repository, or empty when the challenge is
     *         missing or no longer owned by that professor
     */
    Optional<TeacherGitChallengeAccess> resolve(String challengeId, String ownerUserId);
}
