package ar.edu.utn.frc.tup.p4.engine.rubric.inference;

import java.util.UUID;

/**
 * Delivers the one-time notice that an attempt still has no correction.
 *
 * <p>Delivery may fail or be slow. The caller keeps the durable notice record and only
 * commits it as sent after this call returns normally; a failure must be retried on a
 * later tick rather than silently treated as delivered.
 */
@SuppressWarnings("PMD.CommentSize")
public interface TeacherNoticePort {

    /**
     * Sends the notice for one inference.
     * @param inferenceId inference whose attempt has no correction yet
     */
    void notifyTeacher(UUID inferenceId);
}
