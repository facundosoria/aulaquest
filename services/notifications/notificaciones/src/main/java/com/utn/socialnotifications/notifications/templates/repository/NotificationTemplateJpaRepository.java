package com.utn.socialnotifications.notifications.templates.repository;

import com.utn.socialnotifications.notifications.templates.model.TemplateStatus;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

/**
 * Spring Data access to {@code notification_templates}. Used only by
 * {@link JpaNotificationTemplateRepository}; the module uses the port instead.
 */
@SuppressWarnings("PMD.CommentSize")
public interface NotificationTemplateJpaRepository
        extends JpaRepository<NotificationTemplateEntity, NotificationTemplateId> {

    /**
     * Lists every version of a template, oldest first.
     *
     * @param templateId template identifier.
     * @return rows ordered by version.
     */
    List<NotificationTemplateEntity> findByTemplateIdOrderByVersionAsc(String templateId);

    /**
     * Finds the row with a given status for an event type. With APROBADA
     * the partial unique index guarantees at most one result.
     *
     * @param eventType event type identifier.
     * @param status lifecycle status.
     * @return the matching row when it exists.
     */
    Optional<NotificationTemplateEntity> findByEventTypeAndStatus(String eventType, TemplateStatus status);

    /**
     * Lists the row with the highest version of every template identifier.
     *
     * @return latest version per template identifier, ordered by identifier.
     */
    @Query("select e from NotificationTemplateEntity e where e.version = "
            + "(select max(v.version) from NotificationTemplateEntity v where v.templateId = e.templateId) "
            + "order by e.templateId asc")
    List<NotificationTemplateEntity> findLatestVersions();

    /**
     * Lists every row with the given status; the partial unique index gives at most one approved row
     * per event type (BR-02).
     *
     * @param status lifecycle status to match.
     * @return the matching rows.
     */
    List<NotificationTemplateEntity> findByStatus(TemplateStatus status);
}
