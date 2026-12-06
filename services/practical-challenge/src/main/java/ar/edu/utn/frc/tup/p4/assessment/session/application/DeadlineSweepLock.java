package ar.edu.utn.frc.tup.p4.assessment.session.application;

/**
 * Makes sure only one instance runs the deadline sweep at a time (SES-016). The lock is only an
 * efficiency measure: the freeze of each attempt is idempotent on its own, so a run that gets
 * through twice does no harm.
 */
@SuppressWarnings("PMD.CommentSize")
public interface DeadlineSweepLock {

    /**
     * Runs the work when no other instance holds the sweep, and releases the hold afterwards.
     * @param work the sweep
     * @return true when this caller ran the work, false when another run holds the sweep
     */
    boolean runExclusive(Runnable work);
}
