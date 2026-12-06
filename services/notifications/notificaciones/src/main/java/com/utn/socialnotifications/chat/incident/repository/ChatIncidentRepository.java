package com.utn.socialnotifications.chat.incident.repository;

import com.utn.socialnotifications.chat.incident.model.ChatIncident;
import com.utn.socialnotifications.chat.incident.model.ChatIncidentStatus;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/**
 * Spring Data JPA repository for {@link ChatIncident} (HU 5/3 - T01).
 */
@Repository
@SuppressWarnings("PMD.CommentSize")
public interface ChatIncidentRepository extends JpaRepository<ChatIncident, UUID> {

    /**
     * Finds all incidents for a course.
     *
     * @param courseId course identifier.
     * @return list of incidents.
     */
    List<ChatIncident> findByCourseId(UUID courseId);

    /**
     * Finds a page of incidents for a course.
     *
     * @param courseId course identifier.
     * @param pageable pagination parameters.
     * @return page of incidents.
     */
    Page<ChatIncident> findByCourseId(UUID courseId, Pageable pageable);

    /**
     * Finds all incidents for a course matching the given status.
     *
     * @param courseId course identifier.
     * @param status lifecycle status.
     * @return list of incidents.
     */
    List<ChatIncident> findByCourseIdAndStatus(UUID courseId, ChatIncidentStatus status);

    /**
     * Finds a page of incidents for a course matching the given status.
     *
     * @param courseId course identifier.
     * @param status lifecycle status.
     * @param pageable pagination parameters.
     * @return page of incidents.
     */
    Page<ChatIncident> findByCourseIdAndStatus(UUID courseId, ChatIncidentStatus status, Pageable pageable);

    /**
     * Finds all incidents for a channel.
     *
     * @param channelId channel identifier.
     * @return list of incidents.
     */
    List<ChatIncident> findByChannelId(UUID channelId);

    /**
     * Finds all incidents originating from a specific message.
     *
     * @param originMessageId message identifier.
     * @return list of incidents.
     */
    List<ChatIncident> findByOriginMessageId(UUID originMessageId);

    /**
     * Checks if there is an incident with the given origin message and status.
     *
     * @param originMessageId message identifier.
     * @param status lifecycle status.
     * @return true if an incident exists.
     */
    boolean existsByOriginMessageIdAndStatus(UUID originMessageId, ChatIncidentStatus status);

    /**
     * Counts active incidents in a course matching status.
     *
     * @param courseId course identifier.
     * @param status lifecycle status.
     * @return count of matching incidents.
     */
    long countByCourseIdAndStatus(UUID courseId, ChatIncidentStatus status);

    /**
     * Finds an open user report incident for a specific message and reporter.
     *
     * @param originMessageId message identifier.
     * @param reporterId reporter user identifier.
     * @param reason incident reason (typically USER_REPORT).
     * @param status lifecycle status (typically ABIERTO).
     * @return optional containing the incident if found.
     */
    java.util.Optional<ChatIncident> findByOriginMessageIdAndReporterIdAndReasonAndStatus(
            UUID originMessageId,
            UUID reporterId,
            com.utn.socialnotifications.chat.incident.model.ChatIncidentReason reason,
            ChatIncidentStatus status);

    /**
     * Returns which of the given messages the reporter has already reported, whatever the verdict.
     *
     * <p>The history uses it so a message reported before a page reload is still marked as reported
     * for the person who reported it, and cannot be reported again.</p>
     *
     * @param reporterId reporter user identifier.
     * @param messageIds candidate message identifiers.
     * @return the identifiers among {@code messageIds} that this reporter reported.
     */
    @org.springframework.data.jpa.repository.Query("""
            SELECT DISTINCT i.originMessageId FROM ChatIncident i
            WHERE i.reporterId = :reporterId
              AND i.reason = com.utn.socialnotifications.chat.incident.model.ChatIncidentReason.USER_REPORT
              AND i.originMessageId IN :messageIds
            """)
    List<UUID> findReportedMessageIds(
            @org.springframework.data.repository.query.Param("reporterId") UUID reporterId,
            @org.springframework.data.repository.query.Param("messageIds") java.util.Collection<UUID> messageIds);

    /**
     * Finds all incidents for a given origin message, reason, and status (HU-12 T03/T06).
     *
     * @param originMessageId message identifier.
     * @param reason incident reason.
     * @param status lifecycle status.
     * @return list of matching incidents.
     */
    List<ChatIncident> findByOriginMessageIdAndReasonAndStatus(
            UUID originMessageId,
            com.utn.socialnotifications.chat.incident.model.ChatIncidentReason reason,
            ChatIncidentStatus status);

    /**
     * Checks whether any incident exists for a given origin message and reason (BR-02, HU-12 T03).
     *
     * @param originMessageId message identifier.
     * @param reason incident reason.
     * @return true if at least one incident exists.
     */
    boolean existsByOriginMessageIdAndReason(
            UUID originMessageId,
            com.utn.socialnotifications.chat.incident.model.ChatIncidentReason reason);

    /**
     * Checks whether an incident exists for a message, reason and status (no re-report after LLM).
     *
     * @param originMessageId message identifier.
     * @param reason incident reason.
     * @param status lifecycle status.
     * @return true if at least one incident matches.
     */
    boolean existsByOriginMessageIdAndReasonAndStatus(
            UUID originMessageId,
            com.utn.socialnotifications.chat.incident.model.ChatIncidentReason reason,
            ChatIncidentStatus status);
}
