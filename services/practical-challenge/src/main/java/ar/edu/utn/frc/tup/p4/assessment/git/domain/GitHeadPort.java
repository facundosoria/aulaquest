package ar.edu.utn.frc.tup.p4.assessment.git.domain;

import java.util.List;

/**
 * Reconciles the attempt head from an accepted push (GIT-009, GIT-014). The proxy
 * is the writer of {@code head_sha}, so a push updates the delivery branch without
 * a webhook. The adapter is best effort: a failed write is retried and reconciled,
 * never a reason to reject the push.
 */
public interface GitHeadPort {

    /**
     * Updates the attempt head to the new sha of its delivery branch.
     * @param attemptId the attempt that was pushed to
     * @param updates the ref updates observed in the push commands
     */
    void reconcileHead(String attemptId, List<RefUpdate> updates);
}
