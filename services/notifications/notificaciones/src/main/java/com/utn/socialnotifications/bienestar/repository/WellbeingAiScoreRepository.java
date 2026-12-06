package com.utn.socialnotifications.bienestar.repository;

import com.utn.socialnotifications.bienestar.model.AiScoreStatus;
import com.utn.socialnotifications.bienestar.model.WellbeingAiScore;
import com.utn.socialnotifications.bienestar.model.WellbeingAiScoreId;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Repository for the tutor usage evaluations, per student and course.
 */
@SuppressWarnings("PMD.CommentSize")
public interface WellbeingAiScoreRepository extends JpaRepository<WellbeingAiScore, WellbeingAiScoreId> {

    /**
     * Finds one evaluation by its keys.
     *
     * @param studentId student identifier.
     * @param courseId course identifier.
     * @param attemptId attempt identifier.
     * @return the row when it exists.
     */
    Optional<WellbeingAiScore> findByStudentIdAndCourseIdAndAttemptId(UUID studentId, UUID courseId,
                                                                      String attemptId);

    /**
     * Finds the evaluations of a student in a course with the given statuses, newest first.
     *
     * @param studentId student identifier.
     * @param courseId course identifier.
     * @param statuses statuses to include.
     * @return evaluations ordered by issue moment, newest first.
     */
    List<WellbeingAiScore> findByStudentIdAndCourseIdAndStatusInOrderByIssuedAtDesc(
            UUID studentId, UUID courseId, Collection<AiScoreStatus> statuses);
}
