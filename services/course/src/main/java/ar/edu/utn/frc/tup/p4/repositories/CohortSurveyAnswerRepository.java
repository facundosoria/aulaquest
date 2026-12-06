package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.CohortSurveyAnswer;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

/**
 * Persistence access for individual anonymous survey answers.
 */
@Repository
public interface CohortSurveyAnswerRepository extends JpaRepository<CohortSurveyAnswer, UUID> {

    /**
     * Lists answers for a given question in a survey.
     *
     * @param questionId question identifier
     * @return list of answers
     */
    List<CohortSurveyAnswer> findAllByQuestionIdAndActiveTrue(UUID questionId);

    /**
     * Lists answers for a given question and target professor.
     *
     * @param questionId question identifier
     * @param professorId target professor identifier
     * @return list of answers
     */
    List<CohortSurveyAnswer> findAllByQuestionIdAndTargetProfessorIdAndActiveTrue(UUID questionId, UUID professorId);

    /**
     * Retrieves paginated non-empty text responses for a specific question.
     *
     * @param questionId question identifier
     * @param pageable pagination parameters
     * @return page of answers
     */
    @Query(value = "SELECT a FROM CohortSurveyAnswer a "
            + "JOIN FETCH a.question "
            + "WHERE a.question.id = :questionId "
            + "AND a.submission.active = true "
            + "AND a.active = true "
            + "AND a.textValue IS NOT NULL "
            + "AND LENGTH(TRIM(REPLACE(REPLACE(REPLACE(a.textValue, '\r', ' '), '\n', ' '), '\t', ' '))) > 0 "
            + "ORDER BY a.id ASC",
           countQuery = "SELECT COUNT(a) FROM CohortSurveyAnswer a "
            + "WHERE a.question.id = :questionId "
            + "AND a.submission.active = true "
            + "AND a.active = true "
            + "AND a.textValue IS NOT NULL "
            + "AND LENGTH(TRIM(REPLACE(REPLACE(REPLACE(a.textValue, '\r', ' '), '\n', ' '), '\t', ' '))) > 0")
    Page<CohortSurveyAnswer> findTextAnswersByQuestionId(
            @Param("questionId") UUID questionId, Pageable pageable);

    /**
     * Counts non-empty text responses for a specific question.
     *
     * @param questionId question identifier
     * @return number of responses
     */
    @Query("SELECT COUNT(a) FROM CohortSurveyAnswer a "
            + "WHERE a.question.id = :questionId "
            + "AND a.submission.active = true "
            + "AND a.active = true "
            + "AND a.textValue IS NOT NULL "
            + "AND LENGTH(TRIM(REPLACE(REPLACE(REPLACE(a.textValue, '\r', ' '), '\n', ' '), '\t', ' '))) > 0")
    long countTextAnswersByQuestionId(@Param("questionId") UUID questionId);
}
