package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity;

import java.util.UUID;

/**
 * Records one teacher Git operation bound to an already authenticated
 * credential. The implementation resolves the persisted binding and snapshots
 * the metadata by authorization id; no token, hash, pack, ref or request body
 * is ever passed to it.
 */
public interface TeacherGitActivityRecorder {

    /**
     * Records one operation of a known credential.
     * @param authorizationId identifier of the credential the operation used
     * @param action the Git action that was attempted
     * @param outcome the observed result
     * @param reason the closed refusal reason, or {@code null} on success
     */
    void recordGitOperation(UUID authorizationId, TeacherGitActivityAction action,
            TeacherGitActivityOutcome outcome, TeacherGitActivityReason reason);
}
