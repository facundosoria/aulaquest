package com.utn.socialnotifications.notifications.repository;

import com.utn.socialnotifications.notifications.model.Notification;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Notification persistence.
 */
public interface NotificationRepository extends JpaRepository<Notification, UUID> {

    /**
     * Finds all notifications for a recipient, newest first.
     *
     * @param recipientId recipient identifier.
     * @return all notifications.
     */
    List<Notification> findByRecipientIdOrderByCreatedAtDesc(UUID recipientId);

    /**
     * Finds a recipient's unread notifications, newest first.
     *
     * @param recipientId recipient identifier.
     * @return unread notifications.
     */
    List<Notification> findByRecipientIdAndReadIsFalseOrderByCreatedAtDesc(UUID recipientId);

    /**
     * Finds unread notifications belonging to one recipient in one organization.
     *
     * @param recipientId recipient identifier.
     * @param organizationId organization identifier.
     * @return unread notifications.
     */
    List<Notification> findByRecipientIdAndOrganizationIdAndReadIsFalseOrderByCreatedAtDesc(
            UUID recipientId, UUID organizationId);

    /**
     * Finds a page of unread notifications in one organization, newest first.
     *
     * @param recipientId recipient identifier.
     * @param organizationId organization identifier.
     * @param pageable page number and size.
     * @return unread notification page.
     */
    Page<Notification> findByRecipientIdAndOrganizationIdAndReadIsFalseOrderByCreatedAtDesc(
            UUID recipientId, UUID organizationId, Pageable pageable);

    /**
     * Finds a recipient's notification history, newest first.
     *
     * @param recipientId recipient identifier.
     * @param pageable pagination parameters.
     * @return notification page.
     */
    Page<Notification> findByRecipientIdOrderByCreatedAtDesc(UUID recipientId, Pageable pageable);

    /**
     * Finds notification history scoped to both recipient and organization.
     *
     * @param recipientId recipient identifier.
     * @param organizationId organization identifier.
     * @param pageable pagination parameters.
     * @return notification page.
     */
    Page<Notification> findByRecipientIdAndOrganizationIdOrderByCreatedAtDesc(
            UUID recipientId, UUID organizationId, Pageable pageable);

    /**
     * Finds a notification by id, scoped to its recipient.
     *
     * @param id notification identifier.
     * @param recipientId recipient identifier.
     * @return the notification, when it exists and belongs to that recipient.
     */
    Optional<Notification> findByIdAndRecipientId(UUID id, UUID recipientId);

    /**
     * Finds a notification only when its recipient and organization match the caller.
     *
     * @param id notification identifier.
     * @param recipientId recipient identifier.
     * @param organizationId organization identifier.
     * @return the notification when both scopes match.
     */
    Optional<Notification> findByIdAndRecipientIdAndOrganizationId(UUID id, UUID recipientId, UUID organizationId);
}
