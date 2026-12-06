package ar.edu.utn.frc.tup.p4.shared.persistence.repository;

import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import jakarta.persistence.LockModeType;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Persistencia de intentos. */
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
public interface AttemptRepository extends JpaRepository<AttemptEntity, UUID> {

    /**
     * Whether another NORMAL or LLM attempt definitively approved this challenge in the same cohort.
     * Node and academic version changes do not establish a new reward entitlement.
     * Shared by the reward policy and the life rules: a repeat after a NORMAL or LLM approval
     * earns no XP, so it puts no life at stake either.
     *
     * @param organizationId owning organization
     * @param studentId student being rewarded
     * @param challengeId reusable challenge identity
     * @param courseId course cohort identity
     * @param attemptId current attempt, excluded from the lookup
     * @return whether a completed approval already exists
     */
    @Query("SELECT COUNT(a) > 0 FROM AttemptEntity a JOIN AttemptResultEntity r ON r.attemptId = a.id "
            + "WHERE a.organizationId = :organizationId AND a.studentId = :studentId "
            + "AND a.challengeId = :challengeId AND a.courseId = :courseId AND a.id <> :attemptId "
            + "AND a.deletedAt IS NULL AND r.deletedAt IS NULL "
            + "AND a.category IN (ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory.NORMAL, "
            + "ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory.LLM) "
            + "AND a.status = ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus.COMPLETED "
            + "AND r.status = ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus.PASSED")
    boolean existsCompletedRewardApproval(
            @Param("organizationId") UUID organizationId,
            @Param("studentId") UUID studentId,
            @Param("challengeId") UUID challengeId,
            @Param("courseId") UUID courseId,
            @Param("attemptId") UUID attemptId);

    /** Organizations represented by active, non-deleted attempts for scheduled maintenance.
     * @return organization identifiers in stable order
     */
    @Query("SELECT DISTINCT attempt.organizationId FROM AttemptEntity attempt "
            + "WHERE attempt.deletedAt IS NULL ORDER BY attempt.organizationId")
    List<UUID> findDistinctAttemptOrganizationIds();

    /** Pages only the authenticated student's attempts, including archived challenges.
     * @param studentId authenticated student
     * @param organizationId the student's organization
     * @param status optional lifecycle filter
     * @param type optional challenge type
     * @param search title fragment, lowercased and escaped for LIKE
     * @param page bounded page with deterministic ordering
     * @return matching attempts, excluding logical deletions
     */
    @Query("SELECT a FROM AttemptEntity a LEFT JOIN ChallengeEntity c ON c.id = a.challengeId "
            + "LEFT JOIN ChallengeVersionEntity v ON v.id = a.challengeVersionId "
            + "WHERE a.studentId = :studentId AND a.organizationId = :organizationId AND a.deletedAt IS NULL "
            + "AND (:status IS NULL OR a.status = :status) "
            + "AND (:type IS NULL OR c.type = :type) "
            + "AND (:search = '' OR LOWER(v.title) LIKE CONCAT('%', :search, '%') ESCAPE '!') "
            + "AND (a.countsTowardBudget IS NULL OR a.countsTowardBudget = TRUE "
            + "OR a.status <> ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus.FAILED)")
    Page<AttemptEntity> findOwnHistory(
            @Param("studentId") UUID studentId,
            @Param("organizationId") UUID organizationId,
            @Param("status") AttemptStatus status,
            @Param("type") ChallengeType type,
            @Param("search") String search,
            Pageable page);


    /** Bounded recovery scan for attempts belonging to practical challenges.
     * @param challengeType challenge type to recover
     * @param statuses recoverable lifecycle states
     * @param page bounded deterministic page
     * @return matching recovery candidates
     */
    @Query("SELECT attempt FROM AttemptEntity attempt WHERE attempt.deletedAt IS NULL "
            + "AND attempt.status IN :statuses AND attempt.challengeId IN "
            + "(SELECT challenge.id FROM ChallengeEntity challenge WHERE challenge.type = :challengeType)")
    Slice<AttemptEntity> findByChallengeTypeAndDeletedAtIsNullAndStatusIn(
            @Param("challengeType") ChallengeType challengeType,
            @Param("statuses") Collection<AttemptStatus> statuses,
            Pageable page);

    /** Reads the pending asynchronous practical attempts still awaiting activation.
     *
     * <p>Only marker {@code false} rows qualify, so an attempt that already activated is never
     * confirmed twice. The caller pages by attempt identity: a keyset cursor over {@code id}
     * neither skips nor repeats a row when the candidate set shrinks as rows resolve.
     *
     * @param afterId last attempt already handled in the current cycle, or null to start it
     * @param page bounded page; the query supplies the ordering
     * @return provisioning candidates ordered by attempt identity
     */
    @Query("SELECT attempt FROM AttemptEntity attempt WHERE attempt.deletedAt IS NULL "
            + "AND attempt.status = ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus.PROVISIONING "
            + "AND attempt.countsTowardBudget = FALSE AND attempt.releaseReconciliationRequired = FALSE AND attempt.challengeId IN "
            + "(SELECT challenge.id FROM ChallengeEntity challenge "
            + "WHERE challenge.type = ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType.PRACTICAL) "
            + "AND (:afterId IS NULL OR attempt.id > :afterId) "
            + "ORDER BY attempt.id")
    Slice<AttemptEntity> findAsyncProvisioningCandidates(
            @Param("afterId") UUID afterId, Pageable page);

    /** Reads the technically closed practical attempts whose Tema 05 abort is still unconfirmed.
     *
     * <p>The abort command is idempotent, so a retry is safe after a lost answer or a restart.
     *
     * @param afterId last selected identity, or null to restart the scan
     * @param page bounded page; the query supplies the ordering
     * @return attempt identities owing a technical abort acknowledgement
     */
    @Query("SELECT attempt.id FROM AttemptEntity attempt WHERE attempt.deletedAt IS NULL "
            + "AND attempt.status = ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus.FAILED "
            + "AND attempt.closureReason = 'CANCELLED' "
            + "AND attempt.practicalAbortRequestedAt IS NOT NULL "
            + "AND attempt.practicalAbortConfirmedAt IS NULL "
            + "AND (:afterId IS NULL OR attempt.id > :afterId) ORDER BY attempt.id")
    List<UUID> findPendingPracticalAborts(@Param("afterId") UUID afterId, Pageable page);

    /** Counts synchronous openings past the provisioning age that recorded remote work, so the
     * stale sweep leaves them pending until the same identity is resumed.
     * @param createdBefore exclusive cutoff over the creation instant
     * @return pending openings
     */
    @Query("SELECT COUNT(attempt) FROM AttemptEntity attempt WHERE attempt.deletedAt IS NULL "
            + "AND attempt.status = ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus.PROVISIONING "
            + "AND (attempt.countsTowardBudget IS NULL OR attempt.countsTowardBudget = TRUE) "
            + "AND attempt.reservationRequestedAt IS NOT NULL AND attempt.createdAt < :createdBefore")
    long countSyncProvisioningPendingResume(@Param("createdBefore") LocalDateTime createdBefore);

    /** Reads synchronous provisioning attempts older than the configured provisioning age.
     *
     * <p>Asynchronous openings carry {@code counts_toward_budget = false} and are drained by their
     * own sweep, so they are excluded here. The caller closes each candidate through a locked
     * transition that revalidates the cutoff, so a row that activated meanwhile is never touched.
     *
     * @param status status to match, always PROVISIONING
     * @param createdBefore exclusive cutoff over the creation instant
     * @param afterId last selected identity, or null to restart the scan
     * @param page batch bound
     * @return identities of stale synchronous provisioning attempts, in keyset order
     */
    @Query("SELECT attempt.id FROM AttemptEntity attempt WHERE attempt.deletedAt IS NULL "
            + "AND attempt.status = :status "
            + "AND (attempt.countsTowardBudget IS NULL OR attempt.countsTowardBudget = TRUE) "
            + "AND attempt.createdAt < :createdBefore "
            + "AND (:afterId IS NULL OR attempt.id > :afterId) ORDER BY attempt.id")
    List<UUID> findStaleSyncProvisioningAttempts(
            @Param("status") AttemptStatus status,
            @Param("createdBefore") LocalDateTime createdBefore,
            @Param("afterId") UUID afterId, Pageable page);

    /** Organization-scoped equivalent used by scheduled maintenance.
     * @param organizationId organization whose provisioning attempts are scanned
     * @param status status to match, always PROVISIONING
     * @param createdBefore exclusive cutoff over the creation instant
     * @param afterId last selected identity, or null to restart the scan
     * @param page batch bound
     * @return stale attempt identities belonging to the organization
     */
    @Query("SELECT attempt.id FROM AttemptEntity attempt WHERE attempt.deletedAt IS NULL "
            + "AND attempt.organizationId = :organizationId AND attempt.status = :status "
            + "AND (attempt.countsTowardBudget IS NULL OR attempt.countsTowardBudget = TRUE) "
            + "AND attempt.createdAt < :createdBefore "
            + "AND (:afterId IS NULL OR attempt.id > :afterId) ORDER BY attempt.id")
    List<UUID> findStaleSyncProvisioningAttemptsForOrganization(
            @Param("organizationId") UUID organizationId,
            @Param("status") AttemptStatus status,
            @Param("createdBefore") LocalDateTime createdBefore,
            @Param("afterId") UUID afterId, Pageable page);

    /** Reads one mandatory flag per scoped challenge with a database row bound.
     * @param organizationId owning organization
     * @param courseId cohort
     * @param challenges optional challenge scope
     * @param scoped whether challenge filtering applies
     * @param page row bound
     * @return challenge metadata independent of the requested roster
     */
    @Query("SELECT a.challengeId AS challengeId, "
            + "CASE WHEN MAX(CASE WHEN a.isMandatory = TRUE THEN 1 ELSE 0 END) = 1 "
            + "THEN TRUE ELSE FALSE END AS mandatory FROM AttemptEntity a "
            + "WHERE a.organizationId = :organizationId AND a.courseId = :courseId AND a.deletedAt IS NULL "
            + "AND (:scoped = false OR a.challengeId IN :challenges) GROUP BY a.challengeId ORDER BY a.challengeId")
    List<CourseChallengeFlag> findGradeChallengeFlags(UUID organizationId, UUID courseId,
            Collection<UUID> challenges, boolean scoped, Pageable page);

    /** Reads one page of a teacher review scope without materializing the whole course.
     * @param organizationId owning organization
     * @param courseId cohort
     * @param challengeId optional challenge filter
     * @param statuses included states
     * @param hasStudents whether the student restriction applies
     * @param studentIds students to keep when the restriction applies; a placeholder id when it does not
     * @param page requested page
     * @return one page of matching review attempts, with the scope total
     */
    @Query("SELECT a FROM AttemptEntity a WHERE a.organizationId = :organizationId "
            + "AND a.courseId = :courseId AND a.deletedAt IS NULL "
            + "AND (:challengeId IS NULL OR a.challengeId = :challengeId) "
            + "AND a.status IN :statuses AND (:hasStudents = FALSE OR a.studentId IN :studentIds) "
            + "ORDER BY a.startedAt DESC, a.id DESC")
    Page<AttemptEntity> findTeacherReviewAttempts(UUID organizationId, UUID courseId, UUID challengeId,
            Collection<AttemptStatus> statuses, boolean hasStudents, Collection<UUID> studentIds, Pageable page);

    /** Reads one page of the course correction queue. The order comes from the sort of the page, so the
     * caller decides between start order and delivery order; the filters only narrow the course scope.
     * Empty id sets must be replaced by a placeholder id so the IN list is never empty; the scope decides.
     * @param organizationId owning organization
     * @param courseId cohort
     * @param statuses included states
     * @param scope which restrictions apply: 0 none, 1 students, 2 challenges, 3 both, 4 either
     * @param challengeIds challenges to keep when the scope uses them
     * @param studentIds students to keep when the scope uses them
     * @param page requested page with its sort
     * @return one page of matching review attempts, with the scope total
     */
    @Query("SELECT a FROM AttemptEntity a WHERE a.organizationId = :organizationId "
            + "AND a.courseId = :courseId AND a.deletedAt IS NULL AND a.status IN :statuses "
            + "AND (:scope = 0 "
            + "OR (:scope = 1 AND a.studentId IN :studentIds) "
            + "OR (:scope = 2 AND a.challengeId IN :challengeIds) "
            + "OR (:scope = 3 AND a.studentId IN :studentIds AND a.challengeId IN :challengeIds) "
            + "OR (:scope = 4 AND (a.studentId IN :studentIds OR a.challengeId IN :challengeIds)))")
    Page<AttemptEntity> findTeacherReviewQueue(UUID organizationId, UUID courseId,
            Collection<AttemptStatus> statuses, int scope, Collection<UUID> challengeIds,
            Collection<UUID> studentIds, Pageable page);

    /**
     * Pages one row per student with the student's latest attempt and non-deleted attempt count for a challenge.
     *
     * <p>The latest attempt is selected in the database: among numbered attempts the highest attempt number wins;
     * unnumbered attempts (such as RECOVERY or LLM) compete with the highest numbered attempt by preparing state
     * ({@code PROVISIONING} without {@code started_at}), then latest {@code COALESCE(started_at, submitted_at,
     * completed_at)} with nulls oldest, and finally largest canonical UUID string. Status filtering, sorting and
     * pagination apply to that latest attempt in the database so the caller loads only the requested page.
     *
     * @param organizationId owning organization
     * @param courseId cohort identifier
     * @param challengeId challenge identifier
     * @param statuses allowed status names for the latest attempt (must be non-empty)
     * @param sortOrder wire sort key ({@code started_at_desc}, {@code status}, {@code score_desc}, {@code score_asc})
     * @param page requested page (unsorted; the query supplies deterministic ordering)
     * @return one page of latest-attempt projections with total matching students
     */
    @Query(value = """
            WITH scoped AS (
                SELECT a.id,
                       a.student_id,
                       a.attempt_number,
                       a.status,
                       a.started_at,
                       a.submitted_at,
                       a.completed_at,
                       a.closure_reason,
                       COUNT(*) OVER (PARTITION BY a.student_id) AS attempt_count,
                       MAX(a.attempt_number) OVER (PARTITION BY a.student_id) AS max_attempt_number
                FROM attempt a
                WHERE a.organization_id = :organizationId
                  AND a.course_id = :courseId
                  AND a.challenge_id = :challengeId
                  AND a.deleted_at IS NULL
            ),
            ranked AS (
                SELECT s.id,
                       s.student_id,
                       s.status,
                       s.started_at,
                       s.closure_reason,
                       s.attempt_count,
                       ROW_NUMBER() OVER (
                           PARTITION BY s.student_id
                           ORDER BY
                               CASE WHEN s.attempt_number IS NOT NULL
                                     AND s.max_attempt_number IS NOT NULL
                                     AND s.attempt_number < s.max_attempt_number
                                    THEN 1 ELSE 0 END ASC,
                               CASE WHEN s.status = 'PROVISIONING' AND s.started_at IS NULL
                                    THEN 0 ELSE 1 END ASC,
                               COALESCE(s.started_at, s.submitted_at, s.completed_at) DESC NULLS LAST,
                               LOWER(CAST(s.id AS VARCHAR)) DESC
                       ) AS rn
                FROM scoped s
            )
            SELECT CAST(r.id AS VARCHAR) AS attemptId,
                   CAST(r.student_id AS VARCHAR) AS studentId,
                   r.attempt_count AS attemptCount
            FROM ranked r
            LEFT JOIN attempt_result res
                   ON res.attempt_id = r.id
                  AND res.deleted_at IS NULL
            WHERE r.rn = 1
              AND r.status IN (:statuses)
            ORDER BY
                CASE WHEN :sortOrder = 'status' THEN
                    CASE r.status
                        WHEN 'PROVISIONING' THEN 0
                        WHEN 'STARTED' THEN 0
                        WHEN 'SUBMITTED' THEN 1
                        WHEN 'EVALUATING' THEN 1
                        WHEN 'PENDING_MANUAL' THEN 1
                        WHEN 'COMPLETED' THEN 2
                        ELSE 3
                    END
                END ASC NULLS LAST,
                CASE WHEN :sortOrder = 'score_desc' AND r.closure_reason IS NULL THEN res.score END DESC NULLS LAST,
                CASE WHEN :sortOrder = 'score_asc' AND r.closure_reason IS NULL THEN res.score END ASC NULLS LAST,
                CASE WHEN :sortOrder = 'started_at_desc' THEN r.started_at END DESC NULLS LAST,
                LOWER(CAST(r.student_id AS VARCHAR)) ASC
            """,
            countQuery = """
            WITH scoped AS (
                SELECT a.id,
                       a.student_id,
                       a.attempt_number,
                       a.status,
                       a.started_at,
                       a.submitted_at,
                       a.completed_at,
                       MAX(a.attempt_number) OVER (PARTITION BY a.student_id) AS max_attempt_number
                FROM attempt a
                WHERE a.organization_id = :organizationId
                  AND a.course_id = :courseId
                  AND a.challenge_id = :challengeId
                  AND a.deleted_at IS NULL
            ),
            ranked AS (
                SELECT s.status,
                       ROW_NUMBER() OVER (
                           PARTITION BY s.student_id
                           ORDER BY
                               CASE WHEN s.attempt_number IS NOT NULL
                                     AND s.max_attempt_number IS NOT NULL
                                     AND s.attempt_number < s.max_attempt_number
                                    THEN 1 ELSE 0 END ASC,
                               CASE WHEN s.status = 'PROVISIONING' AND s.started_at IS NULL
                                    THEN 0 ELSE 1 END ASC,
                               COALESCE(s.started_at, s.submitted_at, s.completed_at) DESC NULLS LAST,
                               LOWER(CAST(s.id AS VARCHAR)) DESC
                       ) AS rn
                FROM scoped s
            )
            SELECT COUNT(*)
            FROM ranked r
            WHERE r.rn = 1
              AND r.status IN (:statuses)
            """,
            nativeQuery = true)
    Page<StudentLatestAttemptRow> findStudentLatestAttempts(
            @Param("organizationId") UUID organizationId,
            @Param("courseId") UUID courseId,
            @Param("challengeId") UUID challengeId,
            @Param("statuses") Collection<String> statuses,
            @Param("sortOrder") String sortOrder,
            Pageable page);

    /**
     * Pages one row per student with the student's latest attempt and count, restricted to the given students.
     *
     * @param organizationId owning organization
     * @param courseId cohort identifier
     * @param challengeId challenge identifier
     * @param studentIds students to include (must be non-empty)
     * @param statuses allowed status names for the latest attempt (must be non-empty)
     * @param sortOrder wire sort key ({@code started_at_desc}, {@code status}, {@code score_desc}, {@code score_asc})
     * @param page requested page (unsorted; the query supplies deterministic ordering)
     * @return one page of latest-attempt projections with total matching students
     */
    @Query(value = """
            WITH scoped AS (
                SELECT a.id,
                       a.student_id,
                       a.attempt_number,
                       a.status,
                       a.started_at,
                       a.submitted_at,
                       a.completed_at,
                       a.closure_reason,
                       COUNT(*) OVER (PARTITION BY a.student_id) AS attempt_count,
                       MAX(a.attempt_number) OVER (PARTITION BY a.student_id) AS max_attempt_number
                FROM attempt a
                WHERE a.organization_id = :organizationId
                  AND a.course_id = :courseId
                  AND a.challenge_id = :challengeId
                  AND a.deleted_at IS NULL
                  AND a.student_id IN (:studentIds)
            ),
            ranked AS (
                SELECT s.id,
                       s.student_id,
                       s.status,
                       s.started_at,
                       s.closure_reason,
                       s.attempt_count,
                       ROW_NUMBER() OVER (
                           PARTITION BY s.student_id
                           ORDER BY
                               CASE WHEN s.attempt_number IS NOT NULL
                                     AND s.max_attempt_number IS NOT NULL
                                     AND s.attempt_number < s.max_attempt_number
                                    THEN 1 ELSE 0 END ASC,
                               CASE WHEN s.status = 'PROVISIONING' AND s.started_at IS NULL
                                    THEN 0 ELSE 1 END ASC,
                               COALESCE(s.started_at, s.submitted_at, s.completed_at) DESC NULLS LAST,
                               LOWER(CAST(s.id AS VARCHAR)) DESC
                       ) AS rn
                FROM scoped s
            )
            SELECT CAST(r.id AS VARCHAR) AS attemptId,
                   CAST(r.student_id AS VARCHAR) AS studentId,
                   r.attempt_count AS attemptCount
            FROM ranked r
            LEFT JOIN attempt_result res
                   ON res.attempt_id = r.id
                  AND res.deleted_at IS NULL
            WHERE r.rn = 1
              AND r.status IN (:statuses)
            ORDER BY
                CASE WHEN :sortOrder = 'status' THEN
                    CASE r.status
                        WHEN 'PROVISIONING' THEN 0
                        WHEN 'STARTED' THEN 0
                        WHEN 'SUBMITTED' THEN 1
                        WHEN 'EVALUATING' THEN 1
                        WHEN 'PENDING_MANUAL' THEN 1
                        WHEN 'COMPLETED' THEN 2
                        ELSE 3
                    END
                END ASC NULLS LAST,
                CASE WHEN :sortOrder = 'score_desc' AND r.closure_reason IS NULL THEN res.score END DESC NULLS LAST,
                CASE WHEN :sortOrder = 'score_asc' AND r.closure_reason IS NULL THEN res.score END ASC NULLS LAST,
                CASE WHEN :sortOrder = 'started_at_desc' THEN r.started_at END DESC NULLS LAST,
                LOWER(CAST(r.student_id AS VARCHAR)) ASC
            """,
            countQuery = """
            WITH scoped AS (
                SELECT a.id,
                       a.student_id,
                       a.attempt_number,
                       a.status,
                       a.started_at,
                       a.submitted_at,
                       a.completed_at,
                       MAX(a.attempt_number) OVER (PARTITION BY a.student_id) AS max_attempt_number
                FROM attempt a
                WHERE a.organization_id = :organizationId
                  AND a.course_id = :courseId
                  AND a.challenge_id = :challengeId
                  AND a.deleted_at IS NULL
                  AND a.student_id IN (:studentIds)
            ),
            ranked AS (
                SELECT s.status,
                       ROW_NUMBER() OVER (
                           PARTITION BY s.student_id
                           ORDER BY
                               CASE WHEN s.attempt_number IS NOT NULL
                                     AND s.max_attempt_number IS NOT NULL
                                     AND s.attempt_number < s.max_attempt_number
                                    THEN 1 ELSE 0 END ASC,
                               CASE WHEN s.status = 'PROVISIONING' AND s.started_at IS NULL
                                    THEN 0 ELSE 1 END ASC,
                               COALESCE(s.started_at, s.submitted_at, s.completed_at) DESC NULLS LAST,
                               LOWER(CAST(s.id AS VARCHAR)) DESC
                       ) AS rn
                FROM scoped s
            )
            SELECT COUNT(*)
            FROM ranked r
            WHERE r.rn = 1
              AND r.status IN (:statuses)
            """,
            nativeQuery = true)
    Page<StudentLatestAttemptRow> findStudentLatestAttemptsForStudents(
            @Param("organizationId") UUID organizationId,
            @Param("courseId") UUID courseId,
            @Param("challengeId") UUID challengeId,
            @Param("studentIds") Collection<UUID> studentIds,
            @Param("statuses") Collection<String> statuses,
            @Param("sortOrder") String sortOrder,
            Pageable page);

    /**
     * Aggregates student counts by latest-attempt bucket for one challenge in a cohort without loading attempt entities.
     *
     * @param organizationId owning organization
     * @param courseId cohort identifier
     * @param challengeId challenge identifier
     * @return single-row scalar counts (all zeros when no non-deleted attempts exist)
     */
    @Query(value = """
            WITH scoped AS (
                SELECT a.id,
                       a.student_id,
                       a.attempt_number,
                       a.status,
                       a.started_at,
                       a.submitted_at,
                       a.completed_at,
                       MAX(a.attempt_number) OVER (PARTITION BY a.student_id) AS max_attempt_number
                FROM attempt a
                WHERE a.organization_id = :organizationId
                  AND a.course_id = :courseId
                  AND a.challenge_id = :challengeId
                  AND a.deleted_at IS NULL
            ),
            ranked AS (
                SELECT s.status,
                       ROW_NUMBER() OVER (
                           PARTITION BY s.student_id
                           ORDER BY
                               CASE WHEN s.attempt_number IS NOT NULL
                                     AND s.max_attempt_number IS NOT NULL
                                     AND s.attempt_number < s.max_attempt_number
                                    THEN 1 ELSE 0 END ASC,
                               CASE WHEN s.status = 'PROVISIONING' AND s.started_at IS NULL
                                    THEN 0 ELSE 1 END ASC,
                               COALESCE(s.started_at, s.submitted_at, s.completed_at) DESC NULLS LAST,
                               LOWER(CAST(s.id AS VARCHAR)) DESC
                       ) AS rn
                FROM scoped s
            )
            SELECT COUNT(*) AS studentsWithAttempts,
                   COALESCE(SUM(CASE WHEN r.status IN ('PROVISIONING', 'STARTED') THEN 1 ELSE 0 END), 0) AS solving,
                   COALESCE(SUM(CASE WHEN r.status IN ('SUBMITTED', 'EVALUATING', 'PENDING_MANUAL')
                                     THEN 1 ELSE 0 END), 0) AS pending,
                   COALESCE(SUM(CASE WHEN r.status IN ('COMPLETED', 'FAILED') THEN 1 ELSE 0 END), 0) AS finished
            FROM ranked r
            WHERE r.rn = 1
            """, nativeQuery = true)
    ChallengeTrackingCounts summarizeChallengeTracking(
            @Param("organizationId") UUID organizationId,
            @Param("courseId") UUID courseId,
            @Param("challengeId") UUID challengeId);

    /** Projection of one student's latest attempt and attempt count for submission tracking. */
    interface StudentLatestAttemptRow {
        /** @return latest attempt identifier */
        UUID getAttemptId();

        /** @return student identifier */
        UUID getStudentId();

        /** @return total non-deleted attempts of the student for the challenge */
        long getAttemptCount();
    }

    /** Scalar projection of challenge tracking summary buckets. */
    interface ChallengeTrackingCounts {
        /** @return distinct students with at least one non-deleted attempt */
        long getStudentsWithAttempts();

        /** @return students whose latest attempt is PROVISIONING or STARTED */
        long getSolving();

        /** @return students whose latest attempt is SUBMITTED, EVALUATING or PENDING_MANUAL */
        long getPending();

        /** @return students whose latest attempt is COMPLETED or FAILED */
        long getFinished();
    }

    /** Reads one bounded cohort grade scope.
     * @param organizationId owning organization
     * @param courseId cohort
     * @param students requested students
     * @param challenges requested challenges, ignored when unscoped
     * @param scoped whether challenge filtering applies
     * @param page row bound
     * @return non-deleted attempts
     */
    @Query("SELECT a FROM AttemptEntity a WHERE a.organizationId = :organizationId "
            + "AND a.courseId = :courseId AND a.studentId IN :students AND a.deletedAt IS NULL "
            + "AND (:scoped = false OR a.challengeId IN :challenges) ORDER BY a.id")
    List<AttemptEntity> findGradeAttempts(UUID organizationId, UUID courseId, Collection<UUID> students,
            Collection<UUID> challenges, boolean scoped, Pageable page);

    /** Reads one page of the roster using the same organization scope as grade reads.
     * @param organizationId owning organization
     * @param courseId cohort
     * @param page requested roster page
     * @return student identities ordered by identity, with the roster total
     */
    @Query(value = "SELECT DISTINCT a.studentId FROM AttemptEntity a WHERE a.organizationId = :organizationId "
            + "AND a.courseId = :courseId AND a.deletedAt IS NULL ORDER BY a.studentId",
            countQuery = "SELECT COUNT(DISTINCT a.studentId) FROM AttemptEntity a "
                    + "WHERE a.organizationId = :organizationId AND a.courseId = :courseId AND a.deletedAt IS NULL")
    Page<UUID> findGradeStudents(UUID organizationId, UUID courseId, Pageable page);

    /**
     * Loads one attempt while serializing lifecycle transitions in the database.
     *
     * @param attemptId attempt identifier
     * @return locked attempt when present
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select attempt from AttemptEntity attempt where attempt.id = :attemptId")
    Optional<AttemptEntity> findByIdForUpdate(@Param("attemptId") UUID attemptId);

    /** Locks a row only inside the authenticated organization.
     * @param attemptId resource identity
     * @param organizationId authenticated organization
     * @return locked row, or empty for a missing or foreign resource
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT row FROM AttemptEntity row WHERE row.id = :attemptId AND row.organizationId = :organizationId")
    Optional<AttemptEntity> findByIdAndOrganizationIdForUpdate(@Param("attemptId") UUID attemptId,
            @Param("organizationId") UUID organizationId);

    /**
     * Counts the attempts of one course of one organization that are in any of the given states.
     *
     * @param organizationId organization that owns the attempts
     * @param courseId course or cohort identifier
     * @param statuses lifecycle states to count
     * @return number of matching attempts that are not logically deleted
     */
    long countByOrganizationIdAndCourseIdAndStatusInAndDeletedAtIsNull(
            UUID organizationId, UUID courseId, Collection<AttemptStatus> statuses);

    /**
     * Counts the attempts of one challenge in one course of one organization that are in any of the given states.
     *
     * @param organizationId organization that owns the attempts
     * @param courseId course or cohort identifier
     * @param challengeId challenge the attempts belong to
     * @param statuses lifecycle states to count
     * @return number of matching attempts that are not logically deleted
     */
    long countByOrganizationIdAndCourseIdAndChallengeIdAndStatusInAndDeletedAtIsNull(
            UUID organizationId, UUID courseId, UUID challengeId, Collection<AttemptStatus> statuses);

    /** Aggregates archive blockers in one organization and database snapshot, without loading attempts.
     * @param organizationId organization owning the attempts
     * @param courseId course or cohort identifier
     * @param openStatuses lifecycle states awaiting closure
     * @param completedStatus lifecycle state requiring a definitive academic result
     * @param definitiveStatuses final academic verdicts
     * @return course totals, including zeros when there are no attempts
     */
    @Query("SELECT COALESCE(SUM(CASE WHEN a.status IN :openStatuses THEN 1 ELSE 0 END), 0) AS openCount, "
            + "COALESCE(SUM(CASE WHEN a.status = :completedStatus AND "
            + "(r.id IS NULL OR r.score IS NULL OR r.status NOT IN :definitiveStatuses) "
            + "THEN 1 ELSE 0 END), 0) AS missingScoreCount, "
            + "COALESCE(SUM(CASE WHEN a.status = :completedStatus AND r.score IS NOT NULL "
            + "AND r.status IN :definitiveStatuses THEN 1 ELSE 0 END), 0) AS completedResultCount "
            + "FROM AttemptEntity a LEFT JOIN AttemptResultEntity r ON r.attemptId = a.id "
            + "AND r.deletedAt IS NULL WHERE a.organizationId = :organizationId "
            + "AND a.courseId = :courseId AND a.deletedAt IS NULL")
    CourseArchiveCounts summarizeArchiveReadiness(
            @Param("organizationId") UUID organizationId,
            @Param("courseId") UUID courseId,
            @Param("openStatuses") Collection<AttemptStatus> openStatuses,
            @Param("completedStatus") AttemptStatus completedStatus,
            @Param("definitiveStatuses") Collection<AcademicResultStatus> definitiveStatuses);

    /** Scalar projection of the archive-readiness aggregate. */
    interface CourseArchiveCounts {
        /** @return attempts awaiting closure */
        long getOpenCount();

        /** @return completed attempts without a definitive score */
        long getMissingScoreCount();

        /** @return completed attempts with a definitive score */
        long getCompletedResultCount();
    }

    /**
     * Lists attempts within one course or cohort.
     *
     * @param organizationId organization owning the records
     * @param studentId student identifier
     * @param challengeId challenge identifier
     * @param courseCohortId course or cohort identifier
     * @return attempts ordered by their course-local number
     */
    @Query("SELECT a FROM AttemptEntity a WHERE a.organizationId = :organizationId "
            + "AND a.studentId = :studentId AND a.challengeId = :challengeId"
            + " AND a.courseId = :courseCohortId AND a.deletedAt IS NULL "
            + "AND (a.countsTowardBudget IS NULL OR a.countsTowardBudget = TRUE "
            + "OR a.status <> ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus.FAILED)"
            + " ORDER BY a.attemptNumber ASC")
    List<AttemptEntity> findByOrganizationIdAndStudentIdAndChallengeIdAndCourseCohortIdOrderByAttemptNumberAsc(
            @Param("organizationId") UUID organizationId, @Param("studentId") UUID studentId,
            @Param("challengeId") UUID challengeId,
            @Param("courseCohortId") UUID courseCohortId);

    /**
     * Lists attempts within one course ordered by attempt number.
     *
     * @param organizationId organization owning the records
     * @param studentId student identifier
     * @param challengeId challenge identifier
     * @param courseId course identifier
     * @return attempts ordered by their course-local number
     */
    List<AttemptEntity> findByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdOrderByAttemptNumberAsc(
            UUID organizationId, UUID studentId, UUID challengeId, UUID courseId);

    /**
     * Finds closed attempts of a node whose results have not been manually published yet (#614).
     *
     * @param organizationId owning organization
     * @param courseId course cohort identifier
     * @param nodeId roadmap node identifier
     * @param challengeId challenge identifier
     * @param studentId optional student filter; {@code null} selects the whole course
     * @param statuses closed attempt statuses eligible for publication
     * @return unpublished matching attempts ordered by identity
     */
    @Query("SELECT a FROM AttemptEntity a WHERE a.organizationId = :organizationId "
            + "AND a.courseId = :courseId AND a.nodeId = :nodeId AND a.challengeId = :challengeId "
            + "AND (:studentId IS NULL OR a.studentId = :studentId) "
            + "AND a.deletedAt IS NULL AND a.status IN :statuses AND a.resultsPublishedAt IS NULL "
            + "ORDER BY a.id ASC")
    List<AttemptEntity> findUnpublishedClosedNodeAttempts(
            @Param("organizationId") UUID organizationId,
            @Param("courseId") UUID courseId,
            @Param("nodeId") UUID nodeId,
            @Param("challengeId") UUID challengeId,
            @Param("studentId") UUID studentId,
            @Param("statuses") Collection<AttemptStatus> statuses);

    /**
     * Finds an active attempt in one course.
     *
     * @param organizationId organization owning the records
     * @param studentId student identifier
     * @param challengeId challenge identifier
     * @param courseId course identifier
     * @param status attempt status
     * @return matching active attempt
     */
    Optional<AttemptEntity> findFirstByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdAndStatus(
            UUID organizationId, UUID studentId, UUID challengeId, UUID courseId, AttemptStatus status);

    /** Checks for a pending attempt of a practical challenge.
     * @param organizationId organization owning the records
     * @param studentId student identifier
     * @param challengeId challenge identifier
     * @param courseId course identifier
     * @param challengeType required challenge type
     * @param statuses pending statuses
     * @return true if an attempt is awaiting a result
     */
    @Query("SELECT CASE WHEN COUNT(attempt) > 0 THEN TRUE ELSE FALSE END "
            + "FROM AttemptEntity attempt WHERE attempt.organizationId = :organizationId "
            + "AND attempt.studentId = :studentId "
            + "AND attempt.challengeId = :challengeId AND attempt.courseId = :courseId "
            + "AND attempt.status IN :statuses AND attempt.challengeId IN "
            + "(SELECT challenge.id FROM ChallengeEntity challenge WHERE challenge.type = :challengeType)")
    boolean existsPendingAttemptForChallengeType(
            @Param("organizationId") UUID organizationId,
            @Param("studentId") UUID studentId,
            @Param("challengeId") UUID challengeId,
            @Param("courseId") UUID courseId,
            @Param("challengeType") ChallengeType challengeType,
            @Param("statuses") Collection<AttemptStatus> statuses);

    /**
     * Counts all attempts in one course.
     *
     * @param organizationId organization owning the records
     * @param studentId student identifier
     * @param challengeId challenge identifier
     * @param courseId course identifier
     * @return number of attempts
     */
    long countByOrganizationIdAndStudentIdAndChallengeIdAndCourseId(
            UUID organizationId, UUID studentId, UUID challengeId, UUID courseId);

    /**
     * Counts attempts by student, challenge, course, and category.
     *
     * @param organizationId organization owning the records
     * @param studentId student identifier
     * @param challengeId challenge identifier
     * @param courseId course identifier
     * @param category attempt category
     * @return number of matching attempts
     */
    long countByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdAndCategory(
            UUID organizationId, UUID studentId, UUID challengeId, UUID courseId, ChallengeCategory category);

    /**
     * Finds the first NORMAL attempt of a student's challenge series in one cohort.
     *
     * <p>That row froze the retry allowance shared by every later attempt of the series,
     * including attempts pinned to a later academic version. Later NORMAL attempts must
     * read it instead of recomputing the allowance.
     *
     * @param organizationId organization owning the records
     * @param studentId student identifier
     * @param challengeId challenge identifier
     * @param courseId course or cohort identifier
     * @param category attempt category, always {@code NORMAL} for the series start
     * @return first NORMAL attempt of the series, when it has started
     */
    @Query(value = "SELECT * FROM attempt WHERE organization_id = :organizationId AND student_id = :studentId "
            + "AND challenge_id = :challengeId AND course_id = :courseId AND category = :#{#category.name()} "
            + "AND (counts_toward_budget IS NULL OR counts_toward_budget = TRUE) "
            + "ORDER BY attempt_number ASC LIMIT 1", nativeQuery = true)
    Optional<AttemptEntity> findFirstByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdAndCategoryOrderByAttemptNumberAsc(
            @Param("organizationId") UUID organizationId,
            @Param("studentId") UUID studentId,
            @Param("challengeId") UUID challengeId,
            @Param("courseId") UUID courseId,
            @Param("category") ChallengeCategory category);

    /**
     * Counts the attempts of one category that consume the retry budget of one course.
     *
     * <p>An attempt counts unless {@code countsTowardBudget} is explicitly {@code false}, so
     * rows written before asynchronous practical provisioning existed (null) keep counting.
     *
     * @param organizationId organization owning the records
     * @param studentId student identifier
     * @param challengeId challenge identifier
     * @param courseId course identifier
     * @param category attempt category
     * @return number of matching attempts
     */
    @Query("SELECT COUNT(a) FROM AttemptEntity a WHERE a.organizationId = :organizationId "
            + "AND a.studentId = :studentId "
            + "AND a.challengeId = :challengeId AND a.courseId = :courseId "
            + "AND a.category = :category "
            + "AND (a.countsTowardBudget IS NULL OR a.countsTowardBudget = TRUE)")
    long countBudgetAttempts(
            @Param("organizationId") UUID organizationId,
            @Param("studentId") UUID studentId,
            @Param("challengeId") UUID challengeId,
            @Param("courseId") UUID courseId,
            @Param("category") ChallengeCategory category);

    /**
     * Finds when the student last closed an attempt of a challenge in a course, ignoring attempts the
     * professor cancelled, which never count against the minimum wait between attempts.
     *
     * @param organizationId organization owning the records
     * @param studentId student identifier
     * @param challengeId challenge identifier
     * @param courseId course identifier
     * @param cancelledReason closure reason of cancelled attempts
     * @return the latest closing time, when the student has closed any attempt
     */
    @Query("SELECT MAX(a.completedAt) FROM AttemptEntity a WHERE a.organizationId = :organizationId "
            + "AND a.studentId = :studentId "
            + "AND a.challengeId = :challengeId AND a.courseId = :courseId AND a.completedAt IS NOT NULL "
            + "AND (a.closureReason IS NULL OR a.closureReason <> :cancelledReason)")
    Optional<LocalDateTime> findLastClosedAtExcludingCancelled(
            @Param("organizationId") UUID organizationId,
            @Param("studentId") UUID studentId,
            @Param("challengeId") UUID challengeId,
            @Param("courseId") UUID courseId,
            @Param("cancelledReason") String cancelledReason);

    /**
     * Pages the attempts of a challenge in one organization, newest first, for professor review
     * (G09-HU08, task #1250; paginated in issue #493). The id breaks ties so pages never overlap.
     *
     * @param challengeId challenge identifier
     * @param organizationId caller organization; another one's attempts never match
     * @param pageable requested page, without a sort of its own
     * @return one page of attempts of the challenge
     */
    Page<AttemptEntity> findByChallengeIdAndOrganizationIdOrderByStartedAtDescIdDesc(
            UUID challengeId, UUID organizationId, Pageable pageable);

    /**
     * Pages the attempts of a challenge in one organization matching a status filter, newest
     * first, for professor review (G09-HU08, task #1250; paginated in issue #493).
     *
     * @param challengeId challenge identifier
     * @param organizationId caller organization; another one's attempts never match
     * @param status status filter
     * @param pageable requested page, without a sort of its own
     * @return one page of matching attempts of the challenge
     */
    Page<AttemptEntity> findByChallengeIdAndOrganizationIdAndStatusOrderByStartedAtDescIdDesc(
            UUID challengeId, UUID organizationId, AttemptStatus status, Pageable pageable);

    /**
     * Lists every attempt of a challenge in a course, newest first, for professor course review.
     *
     * @param organizationId organization owning the records
     * @param challengeId challenge identifier
     * @param courseId course identifier
     * @return attempts in the course
     */
    @Query("SELECT a FROM AttemptEntity a WHERE a.organizationId = :organizationId "
            + "AND a.challengeId = :challengeId AND a.courseId = :courseId AND a.deletedAt IS NULL "
            + "ORDER BY a.startedAt DESC, a.id DESC")
    List<AttemptEntity> findByOrganizationIdAndChallengeIdAndCourseIdOrderByStartedAtDesc(
            UUID organizationId, UUID challengeId, UUID courseId);

    /**
     * Lists attempts of a challenge in a course filtered by status, newest first.
     *
     * @param organizationId organization owning the records
     * @param challengeId challenge identifier
     * @param courseId course identifier
     * @param status attempt status filter
     * @return matching attempts in the course
     */
    @Query("SELECT a FROM AttemptEntity a WHERE a.organizationId = :organizationId "
            + "AND a.challengeId = :challengeId AND a.courseId = :courseId AND a.status = :status "
            + "AND a.deletedAt IS NULL ORDER BY a.startedAt DESC, a.id DESC")
    List<AttemptEntity> findByOrganizationIdAndChallengeIdAndCourseIdAndStatusOrderByStartedAtDesc(
            UUID organizationId, UUID challengeId, UUID courseId, AttemptStatus status);

    /** Limits the legacy correction deadline to practical attempts until manual grading has a policy.
     * @param status correction-pending status
     * @param submittedBefore upper bound on submission time
     * @param type challenge type subject to the deadline
     * @return overdue attempts of the given type
     */
    @Query("SELECT attempt FROM AttemptEntity attempt WHERE attempt.status = :status "
            + "AND attempt.submittedAt < :submittedBefore AND attempt.challengeId IN "
            + "(SELECT challenge.id FROM ChallengeEntity challenge WHERE challenge.type = :type)")
    List<AttemptEntity> findOverdueByChallengeType(
            @Param("status") AttemptStatus status,
            @Param("submittedBefore") LocalDateTime submittedBefore,
            @Param("type") ChallengeType type);

    /** Checks the pinned version before applying the short automatic deadline.
     * @param attemptId attempt identity
     * @return true only for theoretical AUTO grading
     */
    @Query("SELECT COUNT(a) > 0 FROM AttemptEntity a, ChallengeEntity c, ChallengeVersionEntity v "
            + "WHERE a.id = :attemptId AND a.challengeId = c.id AND a.challengeVersionId = v.id "
            + "AND c.type = ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType.THEORETICAL "
            + "AND v.gradingMode = ar.edu.utn.frc.tup.p4.shared.domain.enums.GradingMode.AUTOMATIC")
    boolean isAutomaticTheoreticalCorrection(@Param("attemptId") UUID attemptId);

    /** Organization-scoped overdue correction query.
     * @param organizationId organization owning attempts
     * @param status correction-pending status
     * @param submittedBefore upper bound for submission time
     * @param type challenge type subject to the deadline
     * @return overdue attempts belonging to the organization
     */
    @Query("SELECT attempt FROM AttemptEntity attempt WHERE attempt.organizationId = :organizationId "
            + "AND attempt.status = :status AND attempt.deletedAt IS NULL "
            + "AND attempt.submittedAt < :submittedBefore AND attempt.challengeId IN "
            + "(SELECT challenge.id FROM ChallengeEntity challenge WHERE challenge.type = :type)")
    List<AttemptEntity> findOverdueByChallengeTypeForOrganization(
            @Param("organizationId") UUID organizationId,
            @Param("status") AttemptStatus status,
            @Param("submittedBefore") LocalDateTime submittedBefore,
            @Param("type") ChallengeType type);

    /** Finds attempts that were held back to wait for their AI evaluation since before a cutoff.
     * @param status correction-pending status
     * @param submittedBefore upper bound on submission time
     * @return attempts still waiting for their AI evaluation, oldest first
     */
    @Query("SELECT attempt FROM AttemptEntity attempt WHERE attempt.status = :status "
            + "AND attempt.aiEvaluationPending = true AND attempt.submittedAt < :submittedBefore "
            + "ORDER BY attempt.submittedAt")
    List<AttemptEntity> findOverdueAiPending(
            @Param("status") AttemptStatus status,
            @Param("submittedBefore") LocalDateTime submittedBefore);

    /** Finds active attempts that have passed their expiration timestamp.
     * @param status attempt status (STARTED)
     * @param now cutoff instant
     * @return active expired attempts
     */
    @Query("SELECT attempt FROM AttemptEntity attempt WHERE attempt.status = :status "
            + "AND attempt.expiresAt IS NOT NULL AND attempt.expiresAt <= :now "
            + "AND (attempt.isLate IS NULL OR attempt.isLate = false)")
    List<AttemptEntity> findActiveExpiredAttempts(
            @Param("status") AttemptStatus status,
            @Param("now") LocalDateTime now);

    /** Organization-scoped active timeout query.
     * @param organizationId organization owning attempts
     * @param status attempt status (STARTED)
     * @param now cutoff instant
     * @return expired attempts belonging to the organization
     */
    @Query("SELECT attempt FROM AttemptEntity attempt WHERE attempt.organizationId = :organizationId "
            + "AND attempt.status = :status AND attempt.deletedAt IS NULL "
            + "AND attempt.expiresAt IS NOT NULL AND attempt.expiresAt <= :now "
            + "AND (attempt.isLate IS NULL OR attempt.isLate = false)")
    List<AttemptEntity> findActiveExpiredAttemptsForOrganization(
            @Param("organizationId") UUID organizationId,
            @Param("status") AttemptStatus status,
            @Param("now") LocalDateTime now);

    /**
     * Finds active attempts marked as late that were abandoned without submission
     * after exceeding the prolonged inactivity tolerance threshold.
     *
     * @param status attempt status (STARTED)
     * @param abandonedBefore cutoff instant for prolonged inactivity
     * @return matching abandoned late attempts
     */
    @Query("SELECT attempt FROM AttemptEntity attempt WHERE attempt.status = :status "
            + "AND attempt.deletedAt IS NULL "
            + "AND attempt.isLate = true "
            + "AND (attempt.updatedAt < :abandonedBefore "
            + "OR (attempt.updatedAt IS NULL AND attempt.expiresAt < :abandonedBefore))")
    List<AttemptEntity> findAbandonedLateAttempts(
            @Param("status") AttemptStatus status,
            @Param("abandonedBefore") LocalDateTime abandonedBefore);

    /** Organization-scoped abandoned late attempt query.
     * @param organizationId organization owning attempts
     * @param status attempt status (STARTED)
     * @param abandonedBefore cutoff instant
     * @return matching attempts belonging to the organization
     */
    @Query("SELECT attempt FROM AttemptEntity attempt WHERE attempt.organizationId = :organizationId "
            + "AND attempt.status = :status AND attempt.deletedAt IS NULL AND attempt.isLate = true "
            + "AND (attempt.updatedAt < :abandonedBefore "
            + "OR (attempt.updatedAt IS NULL AND attempt.expiresAt < :abandonedBefore))")
    List<AttemptEntity> findAbandonedLateAttemptsForOrganization(
            @Param("organizationId") UUID organizationId,
            @Param("status") AttemptStatus status,
            @Param("abandonedBefore") LocalDateTime abandonedBefore);

    /**
     * Finds attempts in PENDING_MANUAL status that exceeded the maximum deadline for manual instructor grading.
     *
     * @param status attempt status (PENDING_MANUAL)
     * @param cutoff deadline cutoff instant for manual grading
     * @return overdue manual grading attempts
     */
    @Query("SELECT attempt FROM AttemptEntity attempt WHERE attempt.status = :status "
            + "AND attempt.deletedAt IS NULL "
            + "AND (attempt.updatedAt < :cutoff "
            + "OR (attempt.updatedAt IS NULL AND attempt.submittedAt < :cutoff))")
    List<AttemptEntity> findOverduePendingManualAttempts(
            @Param("status") AttemptStatus status,
            @Param("cutoff") LocalDateTime cutoff);

    /** Organization-scoped pending manual attempt query.
     * @param organizationId organization owning attempts
     * @param status attempt status (PENDING_MANUAL)
     * @param cutoff deadline cutoff
     * @return matching attempts belonging to the organization
     */
    @Query("SELECT attempt FROM AttemptEntity attempt WHERE attempt.organizationId = :organizationId "
            + "AND attempt.status = :status AND attempt.deletedAt IS NULL "
            + "AND (attempt.updatedAt < :cutoff OR (attempt.updatedAt IS NULL AND attempt.submittedAt < :cutoff))")
    List<AttemptEntity> findOverduePendingManualAttemptsForOrganization(
            @Param("organizationId") UUID organizationId,
            @Param("status") AttemptStatus status,
            @Param("cutoff") LocalDateTime cutoff);

    /**
     * Lists non-deleted attempts of a student across multiple challenges.
     *
     * @param organizationId requester's organization
     * @param studentId student identifier
     * @param challengeIds challenges to match
     * @return matching attempts
     */
    List<AttemptEntity> findByOrganizationIdAndStudentIdAndChallengeIdInAndDeletedAtIsNull(
            UUID organizationId, UUID studentId, Collection<UUID> challengeIds);

    /**
     * Lists non-deleted attempts of a student across multiple challenges in a specific course cohort.
     *
     * @param organizationId requester's organization
     * @param studentId student identifier
     * @param courseId course cohort identifier
     * @param challengeIds challenges to match
     * @return matching attempts
     */
    List<AttemptEntity> findByOrganizationIdAndStudentIdAndCourseIdAndChallengeIdInAndDeletedAtIsNull(
            UUID organizationId, UUID studentId, UUID courseId, Collection<UUID> challengeIds);

    /**
     * Lists every non-deleted attempt of one course or cohort for a set of students.
     *
     * <p>One read feeds a whole course grade view: the caller groups the rows by student and
     * challenge instead of issuing one query per student.
     *
     * @param organizationId requester's organization
     * @param courseId course or cohort identifier
     * @param studentIds students whose attempts are requested; the caller must not pass an empty list
     * @return matching attempts in no particular order
     */
    List<AttemptEntity> findByOrganizationIdAndCourseIdAndStudentIdInAndDeletedAtIsNull(
            UUID organizationId, UUID courseId, Collection<UUID> studentIds);

    /** Loads requested attempts only when they belong to the caller's organization.
     * @param organizationId request organization
     * @param ids requested attempt identifiers
     * @return matching, non-deleted attempts
     */
    List<AttemptEntity> findByOrganizationIdAndIdInAndDeletedAtIsNull(UUID organizationId, Collection<UUID> ids);

    /**
     * Lists the non-deleted attempts of one course or cohort in any of the requested states.
     *
     * @param organizationId requester's organization
     * @param courseId course or cohort identifier
     * @param statuses lifecycle states to include; the caller must not pass an empty list
     * @return matching attempts, newest first
     */
    List<AttemptEntity> findByOrganizationIdAndCourseIdAndStatusInAndDeletedAtIsNullOrderByStartedAtDesc(
            UUID organizationId, UUID courseId, Collection<AttemptStatus> statuses);

    /**
     * Lists the distinct students that hold attempts in one course or cohort, ordered by identity.
     *
     * @param organizationId requester's organization
     * @param courseId course or cohort identifier
     * @return student identities in ascending order
     */
    @Query("SELECT DISTINCT a.studentId FROM AttemptEntity a WHERE a.organizationId = :organizationId "
            + "AND a.courseId = :courseId AND a.deletedAt IS NULL ORDER BY a.studentId")
    List<UUID> findDistinctStudentIdsByCourseId(
            @Param("organizationId") UUID organizationId, @Param("courseId") UUID courseId);

    /** Reads course-level obligatoriness independently of any requested student subset.
     * @param organizationId requester's organization
     * @param courseId course or cohort identifier
     * @return distinct challenge and pinned mandatory flag pairs, excluding deleted attempts
     */
    @Query("SELECT DISTINCT a.challengeId AS challengeId, a.isMandatory AS mandatory FROM AttemptEntity a "
            + "WHERE a.organizationId = :organizationId AND a.courseId = :courseId AND a.deletedAt IS NULL")
    List<CourseChallengeFlag> findCourseChallengeFlags(
            @Param("organizationId") UUID organizationId, @Param("courseId") UUID courseId);

    /** Course challenge metadata pinned by Roadmap at attempt opening. */
    interface CourseChallengeFlag {
        /** @return challenge identity */
        UUID getChallengeId();

        /** @return whether the attempt pinned the challenge as mandatory */
        boolean getMandatory();
    }

    /**
     * Reads the graded history of a student in a course cohort for streak calculations.
     * Uses the {@code idx_attempt_student_history} index on {@code (course_id, student_id, submitted_at)}.
     *
     * @param courseId course cohort identifier
     * @param studentId student identifier
     * @return graded attempts with their academic results, ordered by submission time
     */
    @Query("SELECT a.id AS attemptId, a.challengeId AS challengeId, "
            + "a.submittedAt AS submittedAt, a.completedAt AS completedAt, "
            + "r.status AS status, a.category AS category "
            + "FROM AttemptEntity a JOIN AttemptResultEntity r ON r.attemptId = a.id "
            + "WHERE a.courseId = :courseId AND a.studentId = :studentId "
            + "AND a.deletedAt IS NULL AND r.deletedAt IS NULL "
            + "AND a.status = ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus.COMPLETED "
            + "AND a.submittedAt IS NOT NULL AND a.rewardsSuppressed = FALSE "
            + "AND a.category <> ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory.RECOVERY "
            + "AND r.status IN (ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus.PASSED, "
            + "ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus.FAILED) "
            + "ORDER BY a.submittedAt ASC, a.id ASC")
    List<GradedAttemptHistoryItem> findGradedHistoryForStreaks(
            @Param("courseId") UUID courseId,
            @Param("studentId") UUID studentId);

    /** Finds the latest eligible attempt that has frozen streak counters.
     * UUID halves are ordered as signed values to match Java's UUID comparison.
     * Closure ordering assumes the production storage zone has no daylight-saving transitions.
     * @param courseId course cohort identifier
     * @param studentId student identifier
     * @return latest snapshot identity, if any
     */
    @Query(value = "SELECT a.id FROM attempt a JOIN attempt_result r ON r.attempt_id = a.id "
            + "JOIN attempt_streak_snapshot s ON s.attempt_id = a.id "
            + "WHERE a.course_id = :courseId AND a.student_id = :studentId "
            + "AND a.deleted_at IS NULL AND r.deleted_at IS NULL "
            + "AND a.status = 'COMPLETED' AND a.submitted_at IS NOT NULL "
            + "AND a.rewards_suppressed = FALSE AND a.category <> 'RECOVERY' "
            + "AND r.status IN ('PASSED', 'FAILED') "
            + "ORDER BY COALESCE(a.completed_at, a.submitted_at) DESC, "
            + "(substring(CAST(a.id AS text), 1, 1) >= '8') ASC, "
            + "substring(CAST(a.id AS text), 1, 18) DESC, "
            + "(substring(CAST(a.id AS text), 20, 1) >= '8') ASC, a.id DESC LIMIT 1",
            nativeQuery = true)
    Optional<UUID> findLatestStreakSnapshotAttempt(
            @Param("courseId") UUID courseId, @Param("studentId") UUID studentId);

    /** Counts today's distinct passed challenges using the same eligibility as streak history.
     * @param courseId course cohort identifier
     * @param studentId student identifier
     * @param start inclusive day start in the timestamp storage zone
     * @param end exclusive next day start in the timestamp storage zone
     * @return distinct passed challenge count
     */
    @Query("SELECT COUNT(DISTINCT a.challengeId) FROM AttemptEntity a "
            + "JOIN AttemptResultEntity r ON r.attemptId = a.id "
            + "WHERE a.courseId = :courseId AND a.studentId = :studentId "
            + "AND a.deletedAt IS NULL AND r.deletedAt IS NULL "
            + "AND a.status = ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus.COMPLETED "
            + "AND a.submittedAt >= :start AND a.submittedAt < :end AND a.rewardsSuppressed = FALSE "
            + "AND a.category <> ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory.RECOVERY "
            + "AND r.status = ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus.PASSED")
    int countDistinctPassedChallengesForStreaks(
            @Param("courseId") UUID courseId, @Param("studentId") UUID studentId,
            @Param("start") LocalDateTime start, @Param("end") LocalDateTime end);

    /** Graded attempt history item for streak calculations. */
    interface GradedAttemptHistoryItem {
        /** @return attempt identity */
        UUID getAttemptId();

        /** @return challenge identity */
        UUID getChallengeId();

        /** @return moment the attempt was submitted */
        LocalDateTime getSubmittedAt();

        /** @return moment the attempt closed, null if unavailable */
        LocalDateTime getCompletedAt();

        /** @return academic grading result */
        AcademicResultStatus getStatus();

        /** @return challenge category */
        ChallengeCategory getCategory();
    }
}
