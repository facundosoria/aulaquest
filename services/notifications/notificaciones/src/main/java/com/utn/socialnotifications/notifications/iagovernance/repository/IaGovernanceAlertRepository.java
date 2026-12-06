package com.utn.socialnotifications.notifications.iagovernance.repository;

import com.utn.socialnotifications.notifications.iagovernance.model.GovernanceEventType;
import com.utn.socialnotifications.notifications.iagovernance.model.GovernanceSeverity;
import com.utn.socialnotifications.notifications.iagovernance.model.IaGovernanceAlert;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Persistence of AI-governance alerts (G02 HU2/6).
 */
@SuppressWarnings("PMD.CommentSize")
public interface IaGovernanceAlertRepository extends JpaRepository<IaGovernanceAlert, UUID> {

    /**
     * Tells whether a recipient was already alerted about a course with a given severity.
     *
     * <p>This is the deduplication the preventive job relies on: the daily scan may run many times
     * while a course stays inside the window, and each (course, recipient, severity) pair must be
     * notified only once. The partial unique index of V14 enforces the same rule in Postgres.
     *
     * @param courseId affected course.
     * @param recipientId docente titular or admin.
     * @param eventType governance condition.
     * @param severity severity of the alert.
     * @return true when the alert already exists.
     */
    boolean existsByCourseIdAndRecipientIdAndEventTypeAndSeverity(UUID courseId,
                                                                 UUID recipientId,
                                                                 GovernanceEventType eventType,
                                                                 GovernanceSeverity severity);

    /**
     * Tells whether a consumed event already produced alerts.
     *
     * <p>Idempotency guard of the event-driven path: Kafka delivers at least once, so a rebalance
     * can replay a calibration incident, and nobody must be alerted twice for the same run of the
     * evaluator.
     *
     * @param sourceEventId identifier of the consumed event.
     * @return true when that event was already processed.
     */
    boolean existsBySourceEventId(UUID sourceEventId);

    /**
     * Lists the alerts addressed to one recipient inside an organization, newest first.
     *
     * @param organizationId organization of the caller.
     * @param recipientId recipient identifier.
     * @param pageable pagination parameters.
     * @return the page of alerts.
     */
    Page<IaGovernanceAlert> findByOrganizationIdAndRecipientIdOrderByCreatedAtDesc(UUID organizationId,
                                                                                  UUID recipientId,
                                                                                  Pageable pageable);

    /**
     * Lists every alert of an organization, newest first.
     *
     * @param organizationId organization of the caller.
     * @param pageable pagination parameters.
     * @return the page of alerts.
     */
    Page<IaGovernanceAlert> findByOrganizationIdOrderByCreatedAtDesc(UUID organizationId, Pageable pageable);

    /**
     * Lists the alerts of one course inside an organization, newest first.
     *
     * @param organizationId organization of the caller.
     * @param courseId course identifier.
     * @param pageable pagination parameters.
     * @return the page of alerts.
     */
    Page<IaGovernanceAlert> findByOrganizationIdAndCourseIdOrderByCreatedAtDesc(UUID organizationId,
                                                                               UUID courseId,
                                                                               Pageable pageable);

    /**
     * Finds an alert by id, only inside an organization.
     *
     * @param organizationId organization of the caller.
     * @param id alert identifier.
     * @return the alert, or empty when it belongs to another organization.
     */
    Optional<IaGovernanceAlert> findByOrganizationIdAndId(UUID organizationId, UUID id);

    /**
     * Finds an alert by id addressed to a recipient, only inside an organization.
     *
     * @param organizationId organization of the caller.
     * @param id alert identifier.
     * @param recipientId recipient identifier.
     * @return the alert, or empty when it is not theirs or belongs to another organization.
     */
    Optional<IaGovernanceAlert> findByOrganizationIdAndIdAndRecipientId(UUID organizationId, UUID id,
                                                                        UUID recipientId);
}
