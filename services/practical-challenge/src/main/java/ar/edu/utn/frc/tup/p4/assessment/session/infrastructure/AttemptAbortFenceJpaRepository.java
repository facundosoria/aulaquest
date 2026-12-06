package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

/**
 * Persistence of the durable attempt create/abort identity fence.
 */
public interface AttemptAbortFenceJpaRepository extends JpaRepository<AttemptAbortFenceEntity, UUID> {

    /**
     * Reads the fence of an organization-scoped attempt identity.
     * @param organizationId authenticated service organization
     * @param attemptId attempt identity
     * @return the fence, or empty when the identity was never reserved
     */
    Optional<AttemptAbortFenceEntity> findByOrganizationIdAndAttemptId(UUID organizationId, String attemptId);

    /**
     * Locks the fence so creation and an absent-abort serialize on the same row
     * before either persists an attempt or acknowledges the abort.
     * @param organizationId authenticated service organization
     * @param attemptId attempt identity
     * @return the locked fence, or empty when the identity was never reserved
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select f from AttemptAbortFenceEntity f "
            + "where f.organizationId = :organizationId and f.attemptId = :attemptId")
    Optional<AttemptAbortFenceEntity> findByOrganizationIdAndAttemptIdForUpdate(
            @Param("organizationId") UUID organizationId, @Param("attemptId") String attemptId);
}
