package ar.edu.utn.frc.tup.p4.reporting.services;

import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.AlertNotificationRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.AlertPageDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.AlertResponseDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.AlertIndicator;
import ar.edu.utn.frc.tup.p4.reporting.entities.AlertStatus;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Evaluates metrics against alert thresholds and maintains alert lifecycle.
 * Student notices go through the notification dispatcher.
 */
public interface AlertEvaluatorService {

    /**
     * Evaluates a current metric value against a specific threshold ID.
     *
     * @param thresholdId threshold identifier
     * @param metricValue observed indicator value
     * @return resulting alert if triggered or resolved, empty if within range
     */
    Optional<AlertResponseDto> evaluateThreshold(UUID thresholdId, BigDecimal metricValue);

    /**
     * Evaluates a metric against matching indicator and course thresholds.
     * @param indicator indicator type
     * @param courseId course identifier, or null for global
     * @param metricValue observed indicator value
     * @return list of alerts triggered or resolved
     */
    List<AlertResponseDto> evaluateIndicator(
            AlertIndicator indicator, String courseId, BigDecimal metricValue);

    /**
     * Retrieves alerts filtered by status and course identifier.
     *
     * @param status optional status filter (ACTIVE, RESOLVED)
     * @param courseId optional course filter
     * @return list of matching alerts
     */
    List<AlertResponseDto> getAlerts(AlertStatus status, String courseId);

    /**
     * Retrieves paginated alerts filtered by status and course identifier.
     *
     * @param status optional status filter (ACTIVE, RESOLVED)
     * @param courseId optional course filter
     * @param pageable pagination parameters
     * @return paginated response containing alerts
     */
    AlertPageDto<AlertResponseDto> getAlertsPage(AlertStatus status, String courseId, Pageable pageable);

    /**
     * Manually resolves an active alert.
     *
     * @param alertId alert identifier
     * @return resolved alert response
     */
    AlertResponseDto resolveAlert(UUID alertId);

    /**
     * Runs periodic evaluation of all enabled thresholds against read models.
     *
     * @return list of processed alerts
     */
    List<AlertResponseDto> evaluateAll();

    /**
     * Evaluates the request's organization-scoped alerts.
     *
     * @return generated or updated alerts for the current organization
     */
    List<AlertResponseDto> evaluateOrganization();

    /**
     * Dispatches pedagogical notices to affected students (S3-28).
     *
     * @param alertId alert identifier
     * @param request optional request with student IDs and reason
     * @return updated alert response
     */
    AlertResponseDto notifyAlert(UUID alertId, AlertNotificationRequestDto request);
}
