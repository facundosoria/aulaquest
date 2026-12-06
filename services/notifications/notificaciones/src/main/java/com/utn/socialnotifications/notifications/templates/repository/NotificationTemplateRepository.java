package com.utn.socialnotifications.notifications.templates.repository;

import com.utn.socialnotifications.notifications.templates.model.NotificationTemplate;
import java.util.List;
import java.util.Optional;

/**
 * Persistence port for {@link NotificationTemplate} (G02-T02). The domain never
 * depends on the storage technology; a JPA adapter implements this interface.
 */
@SuppressWarnings("PMD.CommentSize")
public interface NotificationTemplateRepository {

    /**
     * Persists a version; an existing (templateId, version) row is updated.
     *
     * @param template template to persist.
     * @return the persisted template as read back from storage.
     */
    NotificationTemplate save(NotificationTemplate template);

    /**
     * Finds one specific version of a template.
     *
     * @param templateId template identifier.
     * @param version version number.
     * @return the template when it exists.
     */
    Optional<NotificationTemplate> findById(String templateId, int version);

    /**
     * Finds the single approved template for an event type (BR-02: at most 1).
     *
     * @param eventType event type identifier.
     * @return the approved template when one exists.
     */
    Optional<NotificationTemplate> findApprovedByEventType(String eventType);

    /**
     * Lists every persisted version of a template, oldest first.
     *
     * @param templateId template identifier.
     * @return versions ordered by number; empty when the template is unknown.
     */
    List<NotificationTemplate> listVersions(String templateId);

    /**
     * Lists the latest version of every template, one entry per template identifier.
     *
     * @return latest versions ordered by template identifier.
     */
    List<NotificationTemplate> findLatestVersions();

    /**
     * Lists every approved template, one per event type (BR-02 guarantees at most one each).
     *
     * @return the approved templates.
     */
    List<NotificationTemplate> findAllApproved();
}
