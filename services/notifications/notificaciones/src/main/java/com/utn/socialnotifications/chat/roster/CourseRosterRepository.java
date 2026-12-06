package com.utn.socialnotifications.chat.roster;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Stored enrollments. Eligibility reads this table and nothing else.
 */
public interface CourseRosterRepository extends JpaRepository<CourseRosterEntry, CourseRosterId> {

    /**
     * Rows of one cohort, whatever their phase.
     *
     * @param courseCohortId cohort.
     * @return enrollments of that cohort.
     */
    List<CourseRosterEntry> findByCourseCohortId(UUID courseCohortId);

    /**
     * Enrollments of one student in the given phase.
     *
     * @param studentId student identifier.
     * @param phase roster phase.
     * @return matching rows.
     */
    List<CourseRosterEntry> findByStudentIdAndPhase(UUID studentId, RosterPhase phase);

    /**
     * Count of distinct students enrolled in a cohort with a given phase.
     * Avoids loading the full roster into memory when only a headcount is needed.
     *
     * @param courseCohortId cohort identifier.
     * @param phase roster phase.
     * @return number of distinct students.
     */
    long countDistinctStudentIdByCourseCohortIdAndPhase(UUID courseCohortId, RosterPhase phase);

    /**
     * Cohorts where both students are still active. The smallest id comes first
     * so two calls return the same legitimizing course.
     *
     * @param actor one student.
     * @param peer the other student.
     * @return shared active cohort ids, ordered.
     */
    @Query("""
            SELECT entry.courseCohortId FROM CourseRosterEntry entry
            WHERE entry.phase = com.utn.socialnotifications.chat.roster.RosterPhase.ACTIVE
              AND entry.studentId IN (:actor, :peer)
            GROUP BY entry.courseCohortId
            HAVING COUNT(DISTINCT entry.studentId) = 2
            ORDER BY entry.courseCohortId ASC
            """)
    List<UUID> findSharedActiveCourses(@Param("actor") UUID actor, @Param("peer") UUID peer);
}
