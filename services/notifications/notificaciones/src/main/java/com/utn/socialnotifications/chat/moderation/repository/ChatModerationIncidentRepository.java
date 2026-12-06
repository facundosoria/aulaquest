package com.utn.socialnotifications.chat.moderation.repository;

import com.utn.socialnotifications.chat.moderation.model.ChatModerationIncident;
import com.utn.socialnotifications.chat.moderation.model.IncidentStatus;
import com.utn.socialnotifications.chat.moderation.model.ModerationSeverity;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

/**
 * Spring Data JPA repository for {@link ChatModerationIncident}.
 */
public interface ChatModerationIncidentRepository extends JpaRepository<ChatModerationIncident, UUID>,
        JpaSpecificationExecutor<ChatModerationIncident> {

    /**
     * Finds the moderation incident by its associated message identifier.
     *
     * @param messageId message identifier.
     * @return optional containing the incident if found.
     */
    Optional<ChatModerationIncident> findByMessageId(UUID messageId);

    /**
     * Finds moderation incidents associated with the given message identifiers
     * in batch.
     *
     * @param messageIds collection of message identifiers.
     * @return list of matching incidents.
     */
    List<ChatModerationIncident> findByMessageIdIn(Collection<UUID> messageIds);

    /**
     * Finds all moderation incidents with a given status.
     *
     * @param status target incident status.
     * @return list of matching incidents.
     */
    List<ChatModerationIncident> findByStatus(IncidentStatus status);

    /**
     * Finds paginated moderation incidents filtered by status.
     *
     * @param status target incident status.
     * @param pageable pagination parameters.
     * @return page of matching incidents.
     */
    Page<ChatModerationIncident> findByStatus(IncidentStatus status, Pageable pageable);

    /**
     * Finds paginated moderation incidents filtered by severity.
     *
     * @param severity target moderation severity.
     * @param pageable pagination parameters.
     * @return page of matching incidents.
     */
    Page<ChatModerationIncident> findBySeverity(ModerationSeverity severity, Pageable pageable);

    /**
     * Finds paginated moderation incidents filtered by status and severity.
     *
     * @param status target incident status.
     * @param severity target moderation severity.
     * @param pageable pagination parameters.
     * @return page of matching incidents.
     */
    Page<ChatModerationIncident> findByStatusAndSeverity(
            IncidentStatus status, ModerationSeverity severity, Pageable pageable);

    /**
     * Checks if a message is subject to an active retention hold.
     *
     * @param messageId message identifier.
     * @return true if retention hold is active.
     */
    boolean existsByMessageIdAndRetentionHoldTrue(UUID messageId);

    /**
     * Checks if a message has an incident in a specific status.
     *
     * @param messageId message identifier.
     * @param status status to check.
     * @return true if incident exists in the requested status.
     */
    boolean existsByMessageIdAndStatus(UUID messageId, IncidentStatus status);
}
