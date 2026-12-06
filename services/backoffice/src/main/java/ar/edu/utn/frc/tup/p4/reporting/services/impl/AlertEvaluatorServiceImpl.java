package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.common.exceptions.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.AlertNotificationRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.AlertPageDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.AlertResponseDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.Alert;
import ar.edu.utn.frc.tup.p4.reporting.entities.AlertIndicator;
import ar.edu.utn.frc.tup.p4.reporting.entities.AlertStatus;
import ar.edu.utn.frc.tup.p4.reporting.entities.AlertThreshold;
import ar.edu.utn.frc.tup.p4.reporting.repositories.AlertRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.AlertThresholdRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.AlertEvaluatorService;
import ar.edu.utn.frc.tup.p4.reporting.services.AlertSystemEvaluator;
import ar.edu.utn.frc.tup.p4.reporting.services.audit.AlertAuditor;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScope;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScopeResolver;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TenantContext;
import ar.edu.utn.frc.tup.p4.common.exceptions.BusinessConflictException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.modelmapper.ModelMapper;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.Assert;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Service evaluating metric values against configurable alert thresholds
 * (HU14, Task #327) and maintaining the internal alert lifecycle.
 * Student notices are delegated to the notification dispatcher.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AlertEvaluatorServiceImpl implements AlertEvaluatorService {

    /** Repository managing configurable alert thresholds. */
    private final AlertThresholdRepository alertThresholdRepository;

    /** Repository managing internal alerts. */
    private final AlertRepository alertRepository;

    /** Scope resolver applying RLS policies to authenticated transactions. */
    private final ReportScopeResolver reportScopeResolver;

    /** Applies a trusted organization scope before alert records are loaded. */
    private final TenantContext tenantContext;

    /** ModelMapper for entity-DTO transformations. */
    private final ModelMapper modelMapper;

    /** Evaluation engine managing threshold checks and alert persistence. */
    private final AlertEvaluationEngine alertEvaluationEngine;

    /** System-level evaluator executing batch background evaluations. */
    private final AlertSystemEvaluator alertSystemEvaluator;

    /** Dispatcher managing student notifications and resolution (S3-28). */
    private final AlertNotificationDispatcher alertNotificationDispatcher;

    /** Records successful manual alert administration in this transaction. */
    private final AlertAuditor alertAuditor;

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional
    public Optional<AlertResponseDto> evaluateThreshold(final UUID thresholdId, final BigDecimal metricValue) {
        applyAdminScope();
        if (thresholdId == null) {
            throw new IllegalArgumentException("Threshold ID must not be null");
        }
        if (metricValue == null) {
            throw new IllegalArgumentException("Metric value must not be null");
        }

        final AlertThreshold threshold = alertThresholdRepository.findByIdAndDeletedAtIsNull(thresholdId)
                .orElseThrow(() -> new ResourceNotFoundException("Alert threshold not found with ID: " + thresholdId));

        if (!threshold.isEnabled()) {
            log.debug("Threshold {} is disabled, skipping evaluation", thresholdId);
            return Optional.empty();
        }

        return alertEvaluationEngine.evaluate(threshold, threshold.getCourseId(), metricValue)
                .map(this::mapToResponse);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional
    public List<AlertResponseDto> evaluateIndicator(final AlertIndicator indicator, final String courseId,
                                                    final BigDecimal metricValue) {
        applyScope(courseId);
        if (indicator == null) {
            throw new IllegalArgumentException("Indicator must not be null");
        }
        if (metricValue == null) {
            throw new IllegalArgumentException("Metric value must not be null");
        }

        final List<AlertThreshold> enabledThresholds =
                alertThresholdRepository.findByEnabledTrueAndDeletedAtIsNull();
        final List<AlertResponseDto> evaluatedAlerts = new ArrayList<>();

        for (AlertThreshold threshold : enabledThresholds) {
            if (threshold.getIndicator() != indicator) {
                continue;
            }
            final String targetCourseId = resolveTargetCourseId(threshold, courseId);
            if (targetCourseId != null) {
                final Optional<Alert> result = alertEvaluationEngine.evaluate(threshold, targetCourseId, metricValue);
                result.ifPresent(alert -> evaluatedAlerts.add(mapToResponse(alert)));
            }
        }

        return evaluatedAlerts;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional(readOnly = true)
    public List<AlertResponseDto> getAlerts(final AlertStatus status, final String courseId) {
        applyScope(courseId);
        final List<Alert> entities = alertEvaluationEngine.findAlerts(status, courseId);
        if (entities == null || entities.isEmpty()) {
            return List.of();
        }
        return entities.stream()
                .map(this::mapToResponse)
                .collect(Collectors.toList());
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional(readOnly = true)
    public AlertPageDto<AlertResponseDto> getAlertsPage(final AlertStatus status, final String courseId, final Pageable pageable) {
        applyScope(courseId);
        final Page<Alert> pageResult = alertEvaluationEngine.findAlertsPage(status, courseId, pageable);
        final List<AlertResponseDto> items = pageResult.getContent().stream()
                .map(this::mapToResponse)
                .collect(Collectors.toList());

        return new AlertPageDto<>(items, pageResult.getNumber(), pageResult.getSize(),
                pageResult.getTotalElements());
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional
    public AlertResponseDto resolveAlert(final UUID alertId) {
        final UUID organizationId = OrganizationContext.requireOrganizationId();
        applyAdminScope();
        Assert.notNull(alertId, "Alert ID must not be null");

        // Organization is validated here in case write transactions bypass RLS.
        final Alert alert = alertRepository.findById(alertId)
                .filter(candidate -> organizationId.equals(candidate.getOrganizationId()))
                .orElseThrow(() -> new ResourceNotFoundException("Alert not found with ID: " + alertId));

        final AlertStatus statusBefore = alert.getStatus();
        final Alert resolved = alertEvaluationEngine.resolveManually(alert);
        if (statusBefore != AlertStatus.RESOLVED) {
            alertAuditor.resolved(resolved, statusBefore);
        }
        return mapToResponse(resolved);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public List<AlertResponseDto> evaluateAll() {
        return alertSystemEvaluator.evaluateAll();
    }

    /** {@inheritDoc} */
    @Override
    public List<AlertResponseDto> evaluateOrganization() {
        return alertSystemEvaluator.evaluateOrganization(OrganizationContext.requireOrganizationId());
    }

    /**
     * Periodic scheduled evaluation of active alert thresholds against read models.
     */
    @Scheduled(cron = "${app.reports.alert-evaluator-cron:0 */15 * * * *}")
    @SchedulerLock(name = "alertEvaluator", lockAtMostFor = "PT10M", lockAtLeastFor = "PT1M")
    public void scheduledEvaluation() {
        log.debug("Starting periodic alert threshold evaluation");
        final List<AlertResponseDto> results = evaluateAll();
        if (!results.isEmpty()) {
            log.info("Periodic alert evaluation completed: {} alerts triggered or updated", results.size());
        }
    }

    private String resolveTargetCourseId(final AlertThreshold threshold, final String requestedCourseId) {
        if (threshold.getCourseId() == null) {
            return requestedCourseId != null ? requestedCourseId.trim() : null;
        }
        if (requestedCourseId != null && threshold.getCourseId().equalsIgnoreCase(requestedCourseId.trim())) {
            return threshold.getCourseId();
        }
        return null;
    }

    private void applyScope(final String courseId) {
        reportScopeResolver.resolve(courseId);
    }

    private void applyAdminScope() {
        reportScopeResolver.resolve(null);
    }

    private AlertResponseDto mapToResponse(final Alert entity) {
        final AlertResponseDto dto = modelMapper.map(entity, AlertResponseDto.class);
        if (entity.getThreshold() != null) {
            dto.setThresholdId(entity.getThreshold().getId());
        }
        return dto;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional
    public AlertResponseDto notifyAlert(final UUID alertId, final AlertNotificationRequestDto request) {
        final UUID organizationId = OrganizationContext.requireOrganizationId();
        tenantContext.apply(ReportScope.forOrganization(organizationId));
        if (alertId == null) {
            throw new IllegalArgumentException("Alert ID must not be null");
        }

        final Alert alert = alertRepository.findById(alertId)
                .filter(candidate -> organizationId.equals(candidate.getOrganizationId()))
                .orElseThrow(() -> new ResourceNotFoundException("Alert not found with ID: " + alertId));

        applyScope(alert.getCourseId());

        if (alert.getStatus() != AlertStatus.ACTIVE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Only active alerts can be notified");
        }

        if (alert.getCourseId() == null || alert.getCourseId().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Alert must be associated with a course to notify students");
        }

        if (alert.getNotifiedAt() != null) {
            throw new BusinessConflictException(
                    "Alert has already been notified on " + alert.getNotifiedAt());
        }

        final OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        final String actorId = alertNotificationDispatcher.resolveCurrentActor();

        final int updatedRows = alertRepository.markNotified(alertId, now, actorId);
        if (updatedRows == 0) {
            throw new BusinessConflictException(
                    "Alert has already been notified or is no longer active");
        }

        alert.setNotifiedAt(now);
        alert.setNotifiedBy(actorId);

        final int dispatchedCount = alertNotificationDispatcher.dispatchAlertNotifications(alert, request);

        final AlertResponseDto responseDto = mapToResponse(alert);
        responseDto.setDispatchedNoticesCount(dispatchedCount);
        return responseDto;
    }
}
