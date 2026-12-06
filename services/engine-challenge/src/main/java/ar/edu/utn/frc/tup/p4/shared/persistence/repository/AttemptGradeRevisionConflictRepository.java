package ar.edu.utn.frc.tup.p4.shared.persistence.repository;

import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptGradeRevisionConflictEntity;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Evidence of contradictory grade revision receipts. */
public interface AttemptGradeRevisionConflictRepository
        extends JpaRepository<AttemptGradeRevisionConflictEntity, UUID> {
    /** Newest contradictions first, for manual resolution.
     * @param organizationId organization of the attempt owner
     * @param page bounded page
     * @return contradictions
     */
    @Query(value = "SELECT conflict FROM AttemptGradeRevisionConflictEntity conflict "
            + "JOIN AttemptEntity attempt ON attempt.id = conflict.attemptId "
            + "WHERE attempt.organizationId = :organizationId ORDER BY conflict.detectedAt DESC, conflict.id DESC",
            countQuery = "SELECT COUNT(conflict) FROM AttemptGradeRevisionConflictEntity conflict "
            + "JOIN AttemptEntity attempt ON attempt.id = conflict.attemptId "
            + "WHERE attempt.organizationId = :organizationId")
    Page<AttemptGradeRevisionConflictEntity> findByOrganization(
            @Param("organizationId") UUID organizationId, Pageable page);

    /** Whether a redelivered contradiction is already recorded.
     * @param attemptId attempt
     * @param sourceEventId contradicting event
     * @param reason contradiction kind
     * @return whether the evidence exists
     */
    boolean existsByAttemptIdAndSourceEventIdAndReason(UUID attemptId, UUID sourceEventId, String reason);
}
