package ar.edu.utn.frc.tup.p4.shared.persistence.repository;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.CopyOperationStatus;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeCopyOperationEntity;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

/** Copy operation journal for copying challenges into a course cohort. */
public interface ChallengeCopyOperationRepository
        extends JpaRepository<ChallengeCopyOperationEntity, UUID> {

    /**
     * Recovers an operation by its external scope.
     * Same organization, requester and key mean the same request.
     * @param organizationId requesting organization
     * @param requesterId requesting person
     * @param idempotencyKey client-generated request key
     * @return known operation, or empty for a new request
     */
    Optional<ChallengeCopyOperationEntity> findByOrganizationIdAndRequesterIdAndIdempotencyKey(
            UUID organizationId, UUID requesterId, String idempotencyKey);

    /**
     * Pages pending operations whose backoff already elapsed, oldest due first.
     * @param status operation state to recover
     * @param at recovery instant upper bound
     * @param page recovery page
     * @return due operations in backoff order
     */
    List<ChallengeCopyOperationEntity> findByStatusAndNextRetryAtBeforeOrderByNextRetryAtAsc(
            CopyOperationStatus status, LocalDateTime at, Pageable page);

    /**
     * Live or finished copies of one origin into one destination cohort, newest first.
     * A copy already running counts, so a repeated request joins it.
     * @param sourceChallengeId origin challenge
     * @param destinationCourseCohortId destination course cohort
     * @param statuses operation states to match
     * @return matching operations, newest first
     */
    List<ChallengeCopyOperationEntity>
            findBySourceChallengeIdAndDestinationCourseCohortIdAndStatusInOrderByCreatedAtDesc(
                    UUID sourceChallengeId, UUID destinationCourseCohortId,
                    Collection<CopyOperationStatus> statuses);
}
