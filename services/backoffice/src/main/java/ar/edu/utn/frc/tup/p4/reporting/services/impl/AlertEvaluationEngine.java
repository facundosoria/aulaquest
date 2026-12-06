package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.entities.Alert;
import ar.edu.utn.frc.tup.p4.reporting.entities.AlertStatus;
import ar.edu.utn.frc.tup.p4.reporting.entities.AlertThreshold;
import ar.edu.utn.frc.tup.p4.reporting.repositories.AlertRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

/**
 * Evaluates metric values against thresholds and updates alert states (HU14).
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class AlertEvaluationEngine {

    /** Repository managing internal alerts. */
    private final AlertRepository alertRepository;
    /** Persistent timing for thresholds that require sustained breaches. */
    private final AlertBreachTracker breachTracker;

    /**
     * Evaluates a threshold against a metric value, updating or creating alert.
     * @param threshold alert threshold definition
     * @param targetCourseId target course identifier
     * @param metricValue observed metric value
     * @return alert entity if triggered or resolved, empty if within boundaries
     */
    @Transactional
    public Optional<Alert> evaluate(final AlertThreshold threshold,
                                    final String targetCourseId,
                                    final BigDecimal metricValue) {
        final boolean isBreach = isThresholdBreached(threshold, metricValue);
        boolean durationReady = true;
        if (threshold.getDurationMinutes() != null) {
            if (!isBreach) {
                breachTracker.clear(threshold.getId(), targetCourseId);
            } else {
                durationReady = breachTracker.ready(threshold, targetCourseId);
            }
        }
        final Optional<Alert> existingActive = alertRepository
                .findByThresholdIdAndCourseIdAndStatus(
                        threshold.getId(), targetCourseId, AlertStatus.ACTIVE);

        if (isBreach) {
            // Existing alerts still follow each measurement after a configuration reset.
            if (!durationReady && existingActive.isEmpty()) {
                return Optional.empty();
            }
            return Optional.of(handleBreach(
                    threshold, targetCourseId, metricValue, existingActive));
        }
        return handleAcceptable(threshold, metricValue, existingActive);
    }

    /**
     * Checks whether the metric value falls outside threshold boundaries.
     * @param threshold alert threshold definition
     * @param metricValue observed metric value
     * @return true if breached, false otherwise
     */
    private boolean isThresholdBreached(final AlertThreshold threshold,
                                       final BigDecimal metricValue) {
        final boolean belowMin = threshold.getMinValue() != null
                && metricValue.compareTo(threshold.getMinValue()) < 0;
        final boolean aboveMax = threshold.getMaxValue() != null
                && metricValue.compareTo(threshold.getMaxValue()) > 0;
        return belowMin || aboveMax;
    }

    /**
     * Handles threshold breach by creating or updating an active alert.
     * @param threshold alert threshold definition
     * @param targetCourseId target course identifier
     * @param metricValue observed metric value
     * @param existingActive existing active alert if present
     * @return saved alert entity
     */
    private Alert handleBreach(final AlertThreshold threshold,
                               final String targetCourseId,
                               final BigDecimal metricValue,
                               final Optional<Alert> existingActive) {
        if (existingActive.isPresent()) {
            final Alert activeAlert = existingActive.get();
            activeAlert.setCurrentValue(metricValue);
            activeAlert.setDetails(buildBreachDetails(threshold, metricValue));
            final Alert saved = alertRepository.save(activeAlert);
            log.debug("Updated active alert id={} for indicator={}",
                    saved.getId(), threshold.getIndicator());
            return saved;
        }
        final Alert newAlert = new Alert();
        newAlert.setThreshold(threshold);
        newAlert.setIndicator(threshold.getIndicator());
        newAlert.setOrganizationId(threshold.getOrganizationId());
        newAlert.setCourseId(targetCourseId);
        newAlert.setCurrentValue(metricValue);
        newAlert.setStatus(AlertStatus.ACTIVE);
        newAlert.setTriggeredAt(OffsetDateTime.now(ZoneOffset.UTC));
        newAlert.setDetails(buildBreachDetails(threshold, metricValue));
        newAlert.setDurationMinutes(threshold.getDurationMinutes());
        final Alert saved = alertRepository.save(newAlert);
        log.info("Triggered new alert id={} for indicator={} on course={}",
                saved.getId(), saved.getIndicator(), saved.getCourseId());
        return saved;
    }

    /**
     * Handles within-boundary metric value by resolving active alerts.
     * @param threshold alert threshold definition
     * @param metricValue observed metric value
     * @param existingActive existing active alert if present
     * @return resolved alert if one was active, empty otherwise
     */
    private Optional<Alert> handleAcceptable(final AlertThreshold threshold,
                                             final BigDecimal metricValue,
                                             final Optional<Alert> existingActive) {
        if (existingActive.isPresent()) {
            final Alert activeAlert = existingActive.get();
            activeAlert.setStatus(AlertStatus.RESOLVED);
            activeAlert.setResolvedAt(OffsetDateTime.now(ZoneOffset.UTC));
            activeAlert.setCurrentValue(metricValue);
            activeAlert.setDetails(String.format(
                    "Indicator %s value %s restored to acceptable boundaries (min: %s, max: %s)",
                    threshold.getIndicator(), metricValue,
                    threshold.getMinValue(), threshold.getMaxValue()));
            final Alert saved = alertRepository.save(activeAlert);
            log.info("Resolved alert id={} for indicator={}",
                    saved.getId(), saved.getIndicator());
            return Optional.of(saved);
        }
        return Optional.empty();
    }

    /**
     * Finds alerts filtered by status and course identifier.
     * @param status optional status filter
     * @param courseId optional course filter
     * @return list of matching alert entities
     */
    public List<Alert> findAlerts(final AlertStatus status, final String courseId) {
        final String cleanCourseId = (courseId != null && !courseId.isBlank()) ? courseId.trim() : null;
        if (status != null && cleanCourseId != null) {
            return alertRepository.findByStatusAndCourseIdOrderByTriggeredAtDesc(status, cleanCourseId);
        }
        if (status != null) {
            return alertRepository.findByStatusOrderByTriggeredAtDesc(status);
        }
        if (cleanCourseId != null) {
            return alertRepository.findByCourseIdOrderByTriggeredAtDesc(cleanCourseId);
        }
        return alertRepository.findAllByOrderByTriggeredAtDesc();
    }

    /**
     * Finds paginated alerts filtered by status and course identifier.
     * @param status optional status filter
     * @param courseId optional course filter
     * @param pageable pagination parameters
     * @return page of matching alert entities
     */
    public Page<Alert> findAlertsPage(final AlertStatus status, final String courseId, final Pageable pageable) {
        final String cleanCourseId = (courseId != null && !courseId.isBlank()) ? courseId.trim() : null;
        if (status != null && cleanCourseId != null) {
            return alertRepository.findByStatusAndCourseIdOrderByTriggeredAtDesc(status, cleanCourseId, pageable);
        }
        if (status != null) {
            return alertRepository.findByStatusOrderByTriggeredAtDesc(status, pageable);
        }
        if (cleanCourseId != null) {
            return alertRepository.findByCourseIdOrderByTriggeredAtDesc(cleanCourseId, pageable);
        }
        return alertRepository.findAllByOrderByTriggeredAtDesc(pageable);
    }

    /**
     * Resolves an alert manually with administrator annotation.
     * @param alert target alert entity
     * @return updated and saved alert entity
     */
    public Alert resolveManually(final Alert alert) {
        if (alert.getStatus() == AlertStatus.RESOLVED) {
            return alert;
        }
        alert.setStatus(AlertStatus.RESOLVED);
        alert.setResolvedAt(OffsetDateTime.now(ZoneOffset.UTC));
        final String orig = alert.getDetails() != null ? alert.getDetails() : "";
        alert.setDetails(orig.isEmpty()
                ? "Alert resolved manually by administrator"
                : orig + " | Alert resolved manually by administrator");
        final Alert saved = alertRepository.save(alert);
        if (alert.getThreshold() != null) {
            breachTracker.clear(alert.getThreshold().getId(), alert.getCourseId());
        }
        log.info("Manually resolved alert id={}", saved.getId());
        return saved;
    }

    /**
     * Builds detail message describing threshold breach.
     * @param threshold alert threshold definition
     * @param metricValue observed metric value
     * @return breach description string
     */
    private String buildBreachDetails(final AlertThreshold threshold,
                                      final BigDecimal metricValue) {
        return String.format(
                "Indicator %s breached threshold: current value=%s (boundaries: min=%s, max=%s)",
                threshold.getIndicator(), metricValue,
                threshold.getMinValue(), threshold.getMaxValue());
    }
}
