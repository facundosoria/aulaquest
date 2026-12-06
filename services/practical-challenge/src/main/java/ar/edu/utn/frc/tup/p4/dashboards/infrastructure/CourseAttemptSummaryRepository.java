package ar.edu.utn.frc.tup.p4.dashboards.infrastructure;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Aggregate read queries behind the per-course attempt dashboard (issue #256). Every query groups or counts in
 * the database and returns numbers or timestamps only: no attempt entity, student code, answer or tutor
 * content is ever loaded.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
public interface CourseAttemptSummaryRepository extends Repository<AttemptEntity, String> {

    /**
     * Counts the attempts of every challenge of a course. An attempt is late when it was submitted by the
     * student after the deadline Motor recorded on it; a freeze made by the deadline job is the platform
     * closing the attempt on time, so it is never late.
     * @param courseId the course cohort that owns the attempts
     * @param organizationId organization filter, or null for legacy reads
     * @return one row per challenge
     */
    @Query("select coalesce(c.challengeId, c.id) as challengeId, count(a) as attempts, "
            + "sum(case when a.submissionDatetime is not null then 1 else 0 end) as submitted, "
            + "sum(case when a.submissionDatetime is not null and a.deadline is not null "
            + "and a.submissionDatetime > a.deadline and a.freezeMode is null then 1 else 0 end) as late "
            + "from AttemptEntity a join a.practicalChallenge c where a.courseCohortId = :courseId "
            + "and (:organizationId is null or a.organizationId = :organizationId) "
            + "group by coalesce(c.challengeId, c.id)")
    List<ChallengeCounts> countByChallenge(@Param("courseId") String courseId, @Param("organizationId") UUID organizationId);

    /**
     * Averages the newest real grade of every graded attempt, per challenge.
     * @param courseId the course cohort that owns the attempts
     * @param finalStatuses statuses that mean the correction is a finished grade
     * @param organizationId organization filter, or null for legacy reads
     * @return one row per challenge that has at least one graded attempt
     */
    @Query("select coalesce(ch.challengeId, ch.id) as challengeId, avg(c.quality) as averageScore "
            + "from EngineCorrectionEntity c join c.attempt a join a.practicalChallenge ch "
            + "where a.courseCohortId = :courseId "
            + "and (:organizationId is null or a.organizationId = :organizationId) "
            + "and c.evidenceOnly = false and c.status in :finalStatuses "
            + "and c.quality is not null and c.creationDatetime = (select max(c2.creationDatetime) "
            + "from EngineCorrectionEntity c2 where c2.attempt = a and c2.evidenceOnly = false "
            + "and c2.status in :finalStatuses) group by coalesce(ch.challengeId, ch.id)")
    List<ChallengeScore> averageScoreByChallenge(@Param("courseId") String courseId,
            @Param("finalStatuses") Collection<EngineCorrectionStatus> finalStatuses,
            @Param("organizationId") UUID organizationId);

    /**
     * Counts the submitted attempts that still wait for a grade a teacher has to resolve: no finished real
     * correction, no published LLM feedback and no teacher correction.
     * @param courseId the course cohort that owns the attempts
     * @param finalStatuses statuses that mean the correction is a finished grade
     * @param organizationId organization filter, or null for legacy reads
     * @return the number of attempts pending review
     */
    @Query("select count(a) from AttemptEntity a where a.courseCohortId = :courseId "
            + "and (:organizationId is null or a.organizationId = :organizationId) "
            + "and a.submissionDatetime is not null and a.inlineQuality is null "
            + "and not exists (select 1 from EngineCorrectionEntity c where c.attempt = a "
            + "and c.evidenceOnly = false and c.status in :finalStatuses) "
            + "and not exists (select 1 from LlmGradingFeedbackEntity f where f.attemptId = a.id) "
            + "and not exists (select 1 from TeacherCorrectionEntity t where t.attempt = a)")
    long countPendingReview(@Param("courseId") String courseId,
            @Param("finalStatuses") Collection<EngineCorrectionStatus> finalStatuses,
            @Param("organizationId") UUID organizationId);

    /**
     * Reads only the two instants of every submitted attempt, enough to derive the time to submit.
     * @param courseId the course cohort that owns the attempts
     * @param organizationId organization filter, or null for legacy reads
     * @return one row per submitted attempt
     */
    @Query("select a.creationDatetime as startedAt, a.submissionDatetime as submittedAt from AttemptEntity a "
            + "where a.courseCohortId = :courseId "
            + "and (:organizationId is null or a.organizationId = :organizationId) and a.submissionDatetime is not null")
    List<SubmissionTimes> submissionTimes(@Param("courseId") String courseId, @Param("organizationId") UUID organizationId);

    /**
     * Counts the distinct students that asked the tutor in the course.
     * @param courseId the course cohort
     * @param organizationId organization filter, or null for legacy reads
     * @return the number of students
     */
    @Query("select count(distinct i.context.learnerId) from TutorInteractionEntity i "
            + "where i.context.courseCohortId = :courseId "
            + "and (:organizationId is null or exists (select 1 from AttemptEntity a "
            + "where a.id = i.context.attemptId and a.courseCohortId = :courseId "
            + "and a.organizationId = :organizationId))")
    long countTutorStudents(@Param("courseId") String courseId, @Param("organizationId") UUID organizationId);

    /**
     * Counts the attempts of a course where the tutor was used. It reads the same attempts as
     * {@link #countByChallenge}: the attempt's own cohort column and the same join on its challenge, so the
     * result never exceeds the attempt total and {@code tutor.attempts_using / attempts.total} stays within 100%.
     * @param courseId the course cohort that owns the attempts
     * @param organizationId organization filter, or null for legacy reads
     * @return the number of attempts with at least one tutor interaction
     */
    @Query("select count(distinct a.id) from AttemptEntity a join a.practicalChallenge c "
            + "where a.courseCohortId = :courseId "
            + "and (:organizationId is null or a.organizationId = :organizationId) "
            + "and exists (select 1 from TutorInteractionEntity i where i.context.attemptId = a.id)")
    long countTutorAttempts(@Param("courseId") String courseId, @Param("organizationId") UUID organizationId);

    /**
     * Counts the tutor interactions of the course. It counts rows, never reads a question or an answer.
     * @param courseId the course cohort
     * @param organizationId organization filter, or null for legacy reads
     * @return the number of interactions
     */
    @Query("select count(i) from TutorInteractionEntity i where i.context.courseCohortId = :courseId "
            + "and (:organizationId is null or exists (select 1 from AttemptEntity a "
            + "where a.id = i.context.attemptId and a.courseCohortId = :courseId "
            + "and a.organizationId = :organizationId))")
    long countTutorInteractions(@Param("courseId") String courseId, @Param("organizationId") UUID organizationId);

    /**
     * Counts the submitted attempts of every challenge that still have an AI criterion waiting in the background.
     * @param courseId the course cohort that owns the attempts
     * @param organizationId organization filter, or null for legacy reads
     * @return one row per challenge that has at least one such attempt
     */
    @Query("select coalesce(c.challengeId, c.id) as challengeId, count(distinct a.id) as total "
            + "from GradingPlanRunItemEntity i, GradingPlanRunEntity r, AttemptEntity a join a.practicalChallenge c "
            + "where i.runId = r.id and r.attemptId = a.id "
            + "and r.kind = ar.edu.utn.frc.tup.p4.entities.GradingPlanRunEntity.Kind.ORIGINAL "
            + "and i.state = ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult.State.AI_PENDING "
            + "and a.courseCohortId = :courseId "
            + "and (:organizationId is null or a.organizationId = :organizationId) "
            + "group by coalesce(c.challengeId, c.id)")
    List<ChallengeTotal> aiPendingByChallenge(@Param("courseId") String courseId,
            @Param("organizationId") UUID organizationId);

    /**
     * Counts the AI criteria of every challenge that wait for the teacher because the automatic retries ended. An
     * attempt the teacher already acted on (a teacher correction, or a manual or integrity grade revision as its
     * latest one) is no longer counted, like the provisional flag of its grade.
     * @param courseId the course cohort that owns the attempts
     * @param organizationId organization filter, or null for legacy reads
     * @return one row per challenge that has at least one such criterion
     */
    @Query("select coalesce(c.challengeId, c.id) as challengeId, count(i) as total "
            + "from GradingPlanRunItemEntity i, GradingPlanRunEntity r, AttemptEntity a join a.practicalChallenge c "
            + "where i.runId = r.id and r.attemptId = a.id "
            + "and r.kind = ar.edu.utn.frc.tup.p4.entities.GradingPlanRunEntity.Kind.ORIGINAL "
            + "and i.state = ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult.State.REVIEW_REQUIRED "
            + "and exists (select x.id from LlmGradingInferenceEntity x where x.id = i.id) "
            + "and not exists (select t.id from TeacherCorrectionEntity t where t.attempt.id = a.id) "
            + "and not exists (select g.id from AttemptGradeAdjustmentEntity g where g.attemptId = a.id "
            + "and g.origin in (ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentOrigin.MANUAL, "
            + "ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentOrigin.INTEGRITY) "
            + "and g.gradeRevision = (select max(h.gradeRevision) from AttemptGradeAdjustmentEntity h "
            + "where h.attemptId = a.id)) "
            + "and a.courseCohortId = :courseId "
            + "and (:organizationId is null or a.organizationId = :organizationId) "
            + "group by coalesce(c.challengeId, c.id)")
    List<ChallengeTotal> aiReviewRequiredByChallenge(@Param("courseId") String courseId,
            @Param("organizationId") UUID organizationId);

    /**
     * Counts the AI gradings of every challenge that the organization key did because the teacher's own key could
     * not. The reason {@code NO_TEACHER_KEY} (no teacher key was activated) is not a fallback and is
     * not counted.
     * @param courseId the course cohort that owns the attempts
     * @param since oldest instant counted
     * @param organizationId organization filter, or null for legacy reads
     * @return one row per challenge that has at least one fallback
     */
    @Query("select coalesce(c.challengeId, c.id) as challengeId, count(x) as total "
            + "from LlmGradingInferenceEntity x, AttemptEntity a join a.practicalChallenge c "
            + "where x.attemptId = a.id and x.fallbackReason is not null and x.fallbackReason <> 'NO_TEACHER_KEY' "
            + "and x.updatedAt >= :since "
            + "and a.courseCohortId = :courseId "
            + "and (:organizationId is null or a.organizationId = :organizationId) "
            + "group by coalesce(c.challengeId, c.id)")
    List<ChallengeTotal> teacherKeyFallbacksByChallenge(@Param("courseId") String courseId,
            @Param("since") Instant since, @Param("organizationId") UUID organizationId);

    /** One count of one challenge. */
    interface ChallengeTotal {

        /**
         * Returns the challenge identifier.
         * @return the challenge id
         */
        String getChallengeId();

        /**
         * Returns the counted rows.
         * @return the count
         */
        Long getTotal();
    }

    /** Attempt counts of one challenge. */
    interface ChallengeCounts {

        /**
         * Returns the challenge identifier.
         * @return the challenge id
         */
        String getChallengeId();

        /**
         * Returns the attempts opened on the challenge.
         * @return the attempt count
         */
        Long getAttempts();

        /**
         * Returns the attempts already submitted or frozen.
         * @return the submitted count
         */
        Long getSubmitted();

        /**
         * Returns the attempts submitted after their deadline.
         * @return the late count
         */
        Long getLate();
    }

    /** Average grade of one challenge. */
    interface ChallengeScore {

        /**
         * Returns the challenge identifier.
         * @return the challenge id
         */
        String getChallengeId();

        /**
         * Returns the average of the newest grade of each graded attempt.
         * @return the average, never null
         */
        Double getAverageScore();
    }

    /** Start and end of one submitted attempt. */
    interface SubmissionTimes {

        /**
         * Returns when the attempt was opened.
         * @return the creation instant
         */
        Instant getStartedAt();

        /**
         * Returns when the attempt was submitted or frozen.
         * @return the submission instant
         */
        Instant getSubmittedAt();
    }
}
