package com.utn.socialnotifications.bienestar.port;

import java.util.Optional;
import java.util.UUID;

/**
 * Access to the ranking numbers of one student in one course.
 *
 * <p>Interim state: the ranking only publishes a P90/P10 crossing alert today, so the only
 * implementation is simulated and driven by configuration. When the snapshot contract closes, a real
 * adapter replaces it and this interface does not change.</p>
 */
@SuppressWarnings("PMD.CommentSize")
public interface RankingPort {

    /**
     * Reads the ranking numbers of one student.
     *
     * @param courseId course identifier.
     * @param studentId student identifier.
     * @return snapshot, or empty when the data is not known yet.
     */
    Optional<RankingSnapshot> snapshotFor(UUID courseId, UUID studentId);

    /**
     * Ranking numbers used by the experience component.
     *
     * @param xpRecent experience of the last two weeks.
     * @param percentile course percentile, zero to one hundred; null when the course is small.
     * @param xpMedianCourse median experience of the course.
     */
    record RankingSnapshot(int xpRecent, Integer percentile, int xpMedianCourse) {
    }
}
