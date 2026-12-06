package ar.edu.utn.frc.tup.p4.community.cohorts.repositories;

import ar.edu.utn.frc.tup.p4.community.cohorts.entities.CohortModeratorAssignmentEntity;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/**
 * Spring Data JPA repository for cohort student moderator assignments.
 */
@Repository
@SuppressWarnings("PMD.CommentSize")
public interface CohortModeratorAssignmentJpaRepository
        extends JpaRepository<CohortModeratorAssignmentEntity, UUID> {

    /** Named query parameter for the cohort identifier. */
    String COHORT_ID_PARAMETER = "cohortId";

    /** Named query parameter for the student identifier. */
    String STUDENT_USER_ID_PARAMETER = "studentUserId";

    /** Named query parameter for the revocation timestamp. */
    String REVOKED_AT_PARAMETER = "revokedAt";

    /**
     * Checks if a student has an active moderator assignment in the given cohort.
     * The condition mirrors {@link CohortModeratorAssignmentEntity#isActiveAt(Instant)}.
     *
     * @param cohortId unique identifier of the cohort community
     * @param studentUserId unique identifier of the student
     * @param now current timestamp for expiration verification
     * @return true if an active moderator assignment exists
     */
    @Query("""
            SELECT CASE WHEN COUNT(a) > 0 THEN true ELSE false END
            FROM CohortModeratorAssignmentEntity a
            WHERE a.cohortId = :cohortId
              AND a.studentUserId = :studentUserId
              AND a.revokedAt IS NULL
              AND (a.expiresAt IS NULL OR a.expiresAt > :now)
            """)
    boolean existsActiveModeratorAssignment(
            @Param(COHORT_ID_PARAMETER) UUID cohortId,
            @Param(STUDENT_USER_ID_PARAMETER) UUID studentUserId,
            @Param("now") Instant now);

    /**
     * Lists the students with an active moderator assignment in the given cohort.
     * The condition mirrors {@link CohortModeratorAssignmentEntity#isActiveAt(Instant)}.
     *
     * @param cohortId unique identifier of the cohort community
     * @param now current timestamp for expiration verification
     * @return the distinct student identifiers
     */
    @Query("""
            SELECT DISTINCT a.studentUserId
            FROM CohortModeratorAssignmentEntity a
            WHERE a.cohortId = :cohortId
              AND a.revokedAt IS NULL
              AND (a.expiresAt IS NULL OR a.expiresAt > :now)
            """)
    List<UUID> findActiveStudentUserIds(@Param(COHORT_ID_PARAMETER) UUID cohortId, @Param("now") Instant now);

    /**
     * Revokes any active moderator assignment for a given student in a cohort.
     *
     * @param cohortId unique identifier of the cohort community
     * @param studentUserId unique identifier of the student
     * @param revokedAt instant when revocation took effect
     * @param reason explanation or event cause for the revocation
     * @return number of affected rows
     */
    @Modifying
    @Query("""
            UPDATE CohortModeratorAssignmentEntity a
            SET a.revokedAt = :revokedAt,
                a.revocationReason = :reason
            WHERE a.cohortId = :cohortId
              AND a.studentUserId = :studentUserId
              AND a.revokedAt IS NULL
            """)
    int revokeActiveAssignments(
            @Param(COHORT_ID_PARAMETER) UUID cohortId,
            @Param(STUDENT_USER_ID_PARAMETER) UUID studentUserId,
            @Param(REVOKED_AT_PARAMETER) Instant revokedAt,
            @Param("reason") String reason);

    /**
     * Lists every assignment of a cohort, active and historical, newest first.
     *
     * @param cohortId unique identifier of the cohort community
     * @return the assignments ordered by designation time, descending
     */
    List<CohortModeratorAssignmentEntity> findByCohortIdOrderByAssignedAtDesc(UUID cohortId);

    /**
     * Lists every assignment, active or not, of one student in a cohort.
     *
     * @param cohortId unique identifier of the cohort community
     * @param studentUserId unique identifier of the student
     * @return the assignments of the student, in no particular order
     */
    List<CohortModeratorAssignmentEntity> findByCohortIdAndStudentUserId(UUID cohortId, UUID studentUserId);

    /**
     * Revokes, in every cohort, the assignments of a student still valid at the given instant.
     *
     * @param studentUserId unique identifier of the student
     * @param revokedAt instant the assignments stop being valid
     * @param revokedByUserId user who caused the revocation
     * @param revocationReason reason stored on each revoked assignment
     * @return number of assignments revoked
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE CohortModeratorAssignmentEntity a
            SET a.revokedAt = :revokedAt,
                a.revokedByUserId = :revokedByUserId,
                a.revocationReason = :revocationReason
            WHERE a.studentUserId = :studentUserId
              AND a.revokedAt IS NULL
              AND (a.expiresAt IS NULL OR a.expiresAt > :revokedAt)
            """)
    int revokeActiveAssignmentsOf(
            @Param(STUDENT_USER_ID_PARAMETER) UUID studentUserId,
            @Param(REVOKED_AT_PARAMETER) Instant revokedAt,
            @Param("revokedByUserId") UUID revokedByUserId,
            @Param("revocationReason") String revocationReason);

    /**
     * Revokes one student's active assignments for a specific cohort and owner organization.
     * @param cohortId cohort identifier
     * @param studentUserId student identifier
     * @param organizationId owner organization
     * @param revokedAt revocation instant
     * @param revocationReason stored reason
     * @return number of assignments revoked
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "UPDATE cohort_moderator_assignments SET revoked_at = :revokedAt, "
            + "revocation_reason = :revocationReason WHERE cohort_id = :cohortId "
            + "AND student_user_id = :studentUserId AND revoked_at IS NULL "
            + "AND (expires_at IS NULL OR expires_at > :revokedAt) "
            + "AND cohort_id IN (SELECT cohort_id FROM cohort_communities WHERE organization_id = :organizationId)",
            nativeQuery = true)
    int revokeActiveAssignmentsInOrganization(
            @Param(COHORT_ID_PARAMETER) UUID cohortId,
            @Param(STUDENT_USER_ID_PARAMETER) UUID studentUserId,
            @Param("organizationId") UUID organizationId,
            @Param(REVOKED_AT_PARAMETER) Instant revokedAt,
            @Param("revocationReason") String revocationReason);
}
