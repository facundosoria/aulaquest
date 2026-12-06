package com.utn.socialnotifications.bienestar.port;

import java.util.Optional;
import java.util.UUID;

/**
 * Access to the lives of one student in one course.
 *
 * <p>Interim state: Accounting publishes movements, not a balance, so the only implementation is
 * simulated and driven by configuration. When the balance contract closes, a real adapter replaces
 * it and this interface does not change.</p>
 */
@SuppressWarnings("PMD.CommentSize")
public interface LivesPort {

    /**
     * Reads the lives of one student.
     *
     * @param courseId course identifier.
     * @param studentId student identifier.
     * @return snapshot, or empty when the data is not known yet.
     */
    Optional<LivesSnapshot> livesFor(UUID courseId, UUID studentId);

    /**
     * Lives of one student in one course.
     *
     * @param current lives available right now.
     * @param max course lives ceiling.
     * @param neverLostLife true while the student never lost a life.
     */
    record LivesSnapshot(int current, int max, boolean neverLostLife) {
    }
}
