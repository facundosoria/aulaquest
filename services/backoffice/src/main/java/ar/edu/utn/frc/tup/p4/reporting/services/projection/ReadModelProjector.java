package ar.edu.utn.frc.tup.p4.reporting.services.projection;

import ar.edu.utn.frc.tup.p4.reporting.entities.CohortStudentId;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

/**
 * Projects the ingested events into the cohort read model of V19 (#305) and
 * recomputes the risk of the students it changes. Each method is its own
 * transaction, serialized across instances by the checkpoint lock.
 */
public interface ReadModelProjector {

    /**
     * Projects the next T03 challenge outcomes after their checkpoint.
     *
     * @param now instant of the run
     * @param batchSize maximum number of events to read
     * @return what was projected
     */
    ProjectionBatchResult projectChallengeBatch(OffsetDateTime now, int batchSize);

    /**
     * Projects the next T02 enrollments after their checkpoint.
     *
     * @param now instant of the run
     * @param batchSize maximum number of events to read
     * @return what was projected
     */
    ProjectionBatchResult projectRosterBatch(OffsetDateTime now, int batchSize);

    /**
     * Recomputes one student's risk once the projection has caught up.
     *
     * @param student course and student
     * @param firstEvaluation true when the projection created the summary
     * @param now instant of the evaluation
     */
    void recomputeStudentRisk(CohortStudentId student, boolean firstEvaluation, OffsetDateTime now);

    /**
     * Recomputes the risk of every student of a course, so inactivity counts.
     *
     * @param courseId the course
     * @param now instant of the evaluation
     */
    void recomputeCourseRisk(String courseId, OffsetDateTime now);

    /**
     * Courses with an enrolled student or an activity summary.
     *
     * @return the course ids, sorted
     */
    List<String> coursesWithReadModel();

    /**
     * Moves a projection past its next event after it failed repeatedly.
     *
     * @param projector the projection name, e.g. cohort-read-model
     * @param now instant of the run
     * @return the skipped eventId, empty when nothing was waiting
     */
    Optional<String> skipNextEvent(String projector, OffsetDateTime now);

    // Lets a report over the read model tell how far behind it is. Empty when
    // the theme does not feed the read model or its projection caught up.
    /**
     * Oldest event of a source theme still waiting to be projected.
     *
     * @param sourceTeam the source theme as stored, e.g. "T03"
     * @param now instant of the read
     * @return its receivedAt, empty when nothing is waiting
     */
    Optional<OffsetDateTime> oldestUnprojectedEvent(String sourceTeam, OffsetDateTime now);

    /**
     * Source themes that feed the read model right now.
     *
     * @return T03, plus T02 while its roster projection is on
     */
    List<String> sourceTeams();
}
