package com.utn.socialnotifications.chat.incident.repository;

import com.utn.socialnotifications.chat.incident.model.ChatIncidentMessage;
import com.utn.socialnotifications.chat.incident.model.ChatIncidentStatus;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/**
 * Spring Data JPA repository for {@link ChatIncidentMessage} (HU 5/3, BR-02).
 */
@Repository
@SuppressWarnings("PMD.CommentSize")
public interface ChatIncidentMessageRepository extends JpaRepository<ChatIncidentMessage, UUID> {

    /**
     * Finds all message relations attached to an incident.
     *
     * @param incidentId incident identifier.
     * @return list of incident message records.
     */
    List<ChatIncidentMessage> findByIncidentId(UUID incidentId);

    /**
     * Finds all incident attachments for a specific message.
     *
     * @param messageId message identifier.
     * @return list of incident message records.
     */
    List<ChatIncidentMessage> findByMessageId(UUID messageId);

    /**
     * Determines whether message is protected by an incident with the given status (BR-02).
     *
     * @param messageId message identifier.
     * @param status incident lifecycle status.
     * @return true if currently protected by an incident in that status.
     */
    @Query("SELECT CASE WHEN COUNT(cim) > 0 THEN true ELSE false END FROM ChatIncidentMessage cim "
            + "JOIN cim.incident ci "
            + "WHERE cim.messageId = :messageId AND ci.status = :status")
    boolean isMessageProtectedByActiveIncident(@Param("messageId") UUID messageId,
                                              @Param("status") ChatIncidentStatus status);

    /**
     * Convenience method to check protection by an open incident (BR-02).
     *
     * @param messageId message identifier.
     * @return true if protected by an ABIERTO incident.
     */
    default boolean isMessageProtectedByActiveIncident(final UUID messageId) {
        return isMessageProtectedByActiveIncident(messageId, ChatIncidentStatus.ABIERTO);
    }

    /**
     * Determines whether message is protected by another incident with the given status (BR-02, BR-03).
     *
     * @param messageId message identifier.
     * @param excludedIncidentId incident identifier to exclude.
     * @param status incident lifecycle status.
     * @return true if currently protected by an incident in that status other than excludedIncidentId.
     */
    @Query("SELECT CASE WHEN COUNT(cim) > 0 THEN true ELSE false END FROM ChatIncidentMessage cim "
            + "JOIN cim.incident ci "
            + "WHERE cim.messageId = :messageId AND ci.status = :status AND ci.id <> :excludedIncidentId")
    boolean isMessageProtectedByOtherActiveIncident(@Param("messageId") UUID messageId,
                                                    @Param("excludedIncidentId") UUID excludedIncidentId,
                                                    @Param("status") ChatIncidentStatus status);

    /**
     * Convenience method to check protection by another open incident (BR-02, BR-03).
     *
     * @param messageId message identifier.
     * @param excludedIncidentId incident identifier to exclude.
     * @return true if protected by another ABIERTO incident.
     */
    default boolean isMessageProtectedByOtherActiveIncident(final UUID messageId, final UUID excludedIncidentId) {
        return isMessageProtectedByOtherActiveIncident(messageId, excludedIncidentId, ChatIncidentStatus.ABIERTO);
    }

    /**
     * Counts how many incidents with the given status protect this message (BR-02).
     *
     * @param messageId message identifier.
     * @param status incident lifecycle status.
     * @return count of protecting incidents.
     */
    @Query("SELECT COUNT(ci) FROM ChatIncidentMessage cim "
            + "JOIN cim.incident ci "
            + "WHERE cim.messageId = :messageId AND ci.status = :status")
    long countActiveIncidentsProtectingMessage(@Param("messageId") UUID messageId,
                                              @Param("status") ChatIncidentStatus status);

    /**
     * Convenience method to count open incidents protecting this message (BR-02).
     *
     * @param messageId message identifier.
     * @return count of active protecting incidents.
     */
    default long countActiveIncidentsProtectingMessage(final UUID messageId) {
        return countActiveIncidentsProtectingMessage(messageId, ChatIncidentStatus.ABIERTO);
    }
}
