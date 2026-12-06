package ar.edu.utn.frc.tup.p4.workspace.provisioning;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AttemptNotActivatedException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AttemptTechnicallyAbortedException;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotReadyException;

import org.springframework.stereotype.Component;

/**
 * Refuses every operation that needs the student workspace of an attempt that
 * does not have one yet: it is still being created in the background, or its
 * creation failed. The refusal happens before anything is read or written, so a
 * not-ready attempt never produces a raw provider 502, a commit on a missing
 * repository, or misleading workspace data.
 */
@Component
@SuppressWarnings({"PMD.CommentSize", "PMD.AtLeastOneConstructor"})
public class AttemptProvisioningGuard {

    /**
     * Requires the student workspace of an attempt to exist and be bound.
     * @param attempt the attempt about to be read or written
     * @throws WorkspaceNotReadyException when the workspace is being created or failed
     */
    public void requireReady(AttemptEntity attempt) {
        if (attempt.isTechnicallyAborted()) {
            throw new AttemptTechnicallyAbortedException(attempt.getId(), attempt.getTechnicalAbortReason(),
                    attempt.getTechnicalAbortedAt(), attempt.getCleanupState(), attempt.getCleanupReason());
        }
        if (!attempt.isWorkspaceReady()) {
            ProvisioningStatus status = attempt.getProvisioningStatus();
            throw new WorkspaceNotReadyException(attempt.getId(),
                    status == null ? ProvisioningStatus.PROVISIONING : status);
        }
        if (attempt.requiresActivation() && !attempt.isActivated()) {
            throw new AttemptNotActivatedException(attempt.getId());
        }
    }
}
