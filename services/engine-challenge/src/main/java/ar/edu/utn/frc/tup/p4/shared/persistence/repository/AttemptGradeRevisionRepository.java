package ar.edu.utn.frc.tup.p4.shared.persistence.repository;

import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptGradeRevisionEntity;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Stores received academic revisions separately from the current attempt result. */
public interface AttemptGradeRevisionRepository extends JpaRepository<AttemptGradeRevisionEntity, UUID> {
    /** Returns all revisions of an attempt in academic order.
     * @param attemptId existing attempt
     * @return revisions ordered by source revision
     */
    List<AttemptGradeRevisionEntity> findByAttemptIdOrderBySourceRevisionAsc(UUID attemptId);

    /** Returns all revisions of an attempt with criteria fetched in one query.
     * @param attemptId existing attempt
     * @return revisions ordered by source revision
     */
    @Query("SELECT DISTINCT revision FROM AttemptGradeRevisionEntity revision "
            + "LEFT JOIN FETCH revision.criteria "
            + "WHERE revision.attemptId = :attemptId "
            + "ORDER BY revision.sourceRevision ASC")
    List<AttemptGradeRevisionEntity> findWithCriteriaByAttemptIdOrderBySourceRevisionAsc(
            @Param("attemptId") UUID attemptId);

    /** Returns the applied revisions of a batch of attempts in academic order.
     * @param attemptIds attempts of a history page
     * @return applied revisions ordered by attempt and source revision
     */
    @Query("SELECT revision FROM AttemptGradeRevisionEntity revision WHERE revision.attemptId IN :attemptIds "
            + "AND revision.applicationStatus = 'APPLIED' ORDER BY revision.attemptId, revision.sourceRevision")
    List<AttemptGradeRevisionEntity> findAppliedByAttemptIdIn(@Param("attemptIds") Collection<UUID> attemptIds);

    /** Returns all revisions of a batch of attempts with criteria in one query.
     * @param attemptIds attempts of a history page
     * @return revisions ordered by attempt and source revision
     */
    @Query("SELECT DISTINCT revision FROM AttemptGradeRevisionEntity revision "
            + "LEFT JOIN FETCH revision.criteria "
            + "WHERE revision.attemptId IN :attemptIds "
            + "ORDER BY revision.attemptId ASC, revision.sourceRevision ASC")
    List<AttemptGradeRevisionEntity> findWithCriteriaByAttemptIdIn(@Param("attemptIds") Collection<UUID> attemptIds);

    /** Finds a source revision even when Kafka redelivers it under another event ID.
     * @param attemptId existing attempt
     * @param source content owner
     * @param sourceRevision academic revision number
     * @return matching revision if present
     */
    Optional<AttemptGradeRevisionEntity> findByAttemptIdAndSourceAndSourceRevision(
            UUID attemptId, String source, Integer sourceRevision);

    /** Finds the revision that already carries a source audit identity.
     * @param attemptId existing attempt
     * @param source content owner
     * @param sourceAuditId source audit identity
     * @return matching revision if present
     */
    Optional<AttemptGradeRevisionEntity> findByAttemptIdAndSourceAndSourceAuditId(
            UUID attemptId, String source, String sourceAuditId);

    /** Finds the revision received under a transport identity.
     * @param sourceEventId platform event identity
     * @return matching revision if present
     */
    Optional<AttemptGradeRevisionEntity> findBySourceEventId(UUID sourceEventId);

    /** Revisions in one state received before a cutoff, oldest first.
     * @param organizationId organization of the attempt owner
     * @param status processing state
     * @param receivedBefore only revisions received earlier
     * @param page bounded page
     * @return matching revisions
     */
    @Query(value = "SELECT revision FROM AttemptGradeRevisionEntity revision "
            + "JOIN AttemptEntity attempt ON attempt.id = revision.attemptId "
            + "WHERE attempt.organizationId = :organizationId AND revision.applicationStatus = :status "
            + "AND revision.receivedAt < :receivedBefore ORDER BY revision.receivedAt ASC, revision.id ASC",
            countQuery = "SELECT COUNT(revision) FROM AttemptGradeRevisionEntity revision "
            + "JOIN AttemptEntity attempt ON attempt.id = revision.attemptId "
            + "WHERE attempt.organizationId = :organizationId AND revision.applicationStatus = :status "
            + "AND revision.receivedAt < :receivedBefore")
    Page<AttemptGradeRevisionEntity> findByOrganizationAndStatusBefore(
            @Param("organizationId") UUID organizationId, @Param("status") String status,
            @Param("receivedBefore") Instant receivedBefore, Pageable page);

    /** Counts revisions in one processing state.
     * @param status processing state
     * @return number of revisions
     */
    long countByApplicationStatus(String status);

    /** Oldest revision still in one processing state.
     * @param status processing state
     * @return oldest revision, if any
     */
    Optional<AttemptGradeRevisionEntity> findFirstByApplicationStatusOrderByReceivedAtAsc(String status);

    /** Counts applied revisions; the Motor result revision is this plus one.
     * @param attemptId rectified attempt
     * @param status applied state
     * @return number of applied revisions
     */
    long countByAttemptIdAndApplicationStatus(UUID attemptId, String status);
}
