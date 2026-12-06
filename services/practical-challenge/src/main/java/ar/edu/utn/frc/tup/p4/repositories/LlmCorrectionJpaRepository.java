package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.LlmCorrectionEntity;
import ar.edu.utn.frc.tup.p4.enums.LlmCorrectionStatus;
import ar.edu.utn.frc.tup.p4.enums.LlmResultDisposition;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;
import java.util.Optional;
import java.util.Collection;

/**
 * JPA repository for {@link LlmCorrectionEntity}.
 */
public interface LlmCorrectionJpaRepository extends JpaRepository<LlmCorrectionEntity, UUID> {

    /**
     * Checks event idempotency.
     * @param eventId LLM event id
     * @return whether it was already processed
     */
    boolean existsByLlmCallId(String eventId);

    /**
     * Finds the newest audit row, including unapplied events; not the effective state.
     * @param attemptId attempt identifier
     * @return latest correction
     */
    Optional<LlmCorrectionEntity> findFirstByAttemptIdOrderByResponseDatetimeDesc(String attemptId);

    /**
     * Finds the latest accepted result, excluding audit-only events.
     * @param attemptId attempt identifier
     * @param disposition application disposition
     * @return latest accepted result
     */
    Optional<LlmCorrectionEntity> findFirstByAttemptIdAndDispositionOrderByResponseDatetimeDesc(
            String attemptId, LlmResultDisposition disposition);

    /**
     * Finds a terminal accepted result, irrespective of later deferred timestamps.
     * @param attemptId attempt identifier
     * @param disposition application disposition
     * @param statuses terminal statuses
     * @return terminal result if present
     */
    Optional<LlmCorrectionEntity> findFirstByAttemptIdAndDispositionAndStatusInOrderByResponseDatetimeDesc(
            String attemptId, LlmResultDisposition disposition, Collection<LlmCorrectionStatus> statuses);
}
