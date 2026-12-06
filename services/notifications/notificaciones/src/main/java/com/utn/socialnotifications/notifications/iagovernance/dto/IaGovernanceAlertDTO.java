package com.utn.socialnotifications.notifications.iagovernance.dto;

import com.utn.socialnotifications.notifications.iagovernance.model.GovernanceEventType;
import com.utn.socialnotifications.notifications.iagovernance.model.GovernanceRecipientType;
import com.utn.socialnotifications.notifications.iagovernance.model.GovernanceSeverity;
import com.utn.socialnotifications.notifications.iagovernance.model.IaGovernanceAlert;
import java.time.Instant;
import java.util.UUID;

/**
 * One AI-governance alert as exposed by the consultation API (G02 HU2/6, T05).
 *
 * @param id alert identifier.
 * @param recipientId docente titular or admin the alert was addressed to.
 * @param recipientType role the alert was addressed to.
 * @param eventType governance condition that produced the alert.
 * @param courseId affected course.
 * @param deviationMetric reported deviation percentage; null for preventive alerts.
 * @param severity severity, which the UI renders as a badge.
 * @param targetUrl deep link to the calibration console of the affected course.
 * @param eventDate moment the condition was detected, in UTC.
 * @param read whether the recipient already opened the alert.
 * @param readAt moment the alert was read; null while unread.
 * @param createdAt creation timestamp.
 */
@SuppressWarnings("PMD.CommentSize")
public record IaGovernanceAlertDTO(
        UUID id,
        UUID recipientId,
        GovernanceRecipientType recipientType,
        GovernanceEventType eventType,
        UUID courseId,
        Double deviationMetric,
        GovernanceSeverity severity,
        String targetUrl,
        Instant eventDate,
        boolean read,
        Instant readAt,
        Instant createdAt) {

    /**
     * Maps an alert to its API representation.
     *
     * @param alert persisted alert.
     * @return the DTO.
     */
    public static IaGovernanceAlertDTO from(final IaGovernanceAlert alert) {
        return new IaGovernanceAlertDTO(
                alert.getId(),
                alert.getRecipientId(),
                alert.getRecipientType(),
                alert.getEventType(),
                alert.getCourseId(),
                alert.getDeviationMetric(),
                alert.getSeverity(),
                alert.getTargetUrl(),
                alert.getEventDate(),
                alert.isRead(),
                alert.getReadAt(),
                alert.getCreatedAt());
    }
}
