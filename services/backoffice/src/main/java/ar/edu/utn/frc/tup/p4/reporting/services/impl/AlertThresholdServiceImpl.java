package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeErrorCode;
import ar.edu.utn.frc.tup.p4.common.exceptions.BusinessConflictException;
import ar.edu.utn.frc.tup.p4.common.exceptions.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.AlertThresholdRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.AlertThresholdResponseDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.Alert;
import ar.edu.utn.frc.tup.p4.reporting.entities.AlertStatus;
import ar.edu.utn.frc.tup.p4.reporting.entities.AlertThreshold;
import ar.edu.utn.frc.tup.p4.reporting.repositories.AlertRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.AlertThresholdRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.CourseOrganizationRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.AlertThresholdService;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScopeResolver;
import ar.edu.utn.frc.tup.p4.reporting.services.audit.AlertThresholdAuditor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.modelmapper.ModelMapper;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Service managing configurable alert threshold definitions (HU14).
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class AlertThresholdServiceImpl implements AlertThresholdService {

    /** Parameter name for threshold identifier. */
    private static final String THRESHOLD_ID_PARAM = "thresholdId";

    /** Message prefix when a threshold id matches no threshold. */
    private static final String THRESHOLD_NOT_FOUND = "Alert threshold not found with ID: ";

    /** Repository managing alert thresholds. */
    private final AlertThresholdRepository alertThresholdRepository;

    /** Repository managing alerts. */
    private final AlertRepository alertRepository;

    /** Organization ownership of reported courses. */
    private final CourseOrganizationRepository courseOrganizationRepository;

    /** Scope resolver applying RLS policies to the transaction. */
    private final ReportScopeResolver reportScopeResolver;

    /** ModelMapper for entity-DTO transformations. */
    private final ModelMapper modelMapper;

    /** Validator for threshold requests. */
    private final AlertThresholdValidator alertThresholdValidator;

    /** Invalidates pending observations on threshold changes. */
    private final AlertBreachTracker breachTracker;

    /** Records successful changes in this service's transaction. */
    private final AlertThresholdAuditor auditor;

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional
    public AlertThresholdResponseDto createThreshold(final AlertThresholdRequestDto request) {
        applyAdminScope();
        alertThresholdValidator.validateRequest(request);
        final String sanitizedCourseId = alertThresholdValidator.sanitizeCourseId(request.getCourseId());
        final UUID organizationId = OrganizationContext.requireOrganizationId();
        validateCourseOrganization(sanitizedCourseId, organizationId);

        if (alertThresholdRepository.findByIndicatorAndCourseIdAndDeletedAtIsNull(
                request.getIndicator(), sanitizedCourseId).isPresent()) {
            throw new BusinessConflictException(
                    BackofficeErrorCode.BACKOFFICE_ALERT_THRESHOLD_DUPLICATE,
                    Map.of("indicator", String.valueOf(request.getIndicator()),
                            "courseId", sanitizedCourseId != null ? sanitizedCourseId : ""),
                    "A threshold already exists for indicator " + request.getIndicator()
                            + " and course " + sanitizedCourseId);
        }

        final AlertThreshold threshold = new AlertThreshold();
        threshold.setIndicator(request.getIndicator());
        threshold.setOrganizationId(organizationId);
        threshold.setCourseId(sanitizedCourseId);
        threshold.setMinValue(request.getMinValue());
        threshold.setMaxValue(request.getMaxValue());
        threshold.setEnabled(request.getEnabled() == null || request.getEnabled());
        threshold.setDurationMinutes(request.getDurationMinutes());

        final AlertThreshold saved;
        try {
            saved = alertThresholdRepository.saveAndFlush(threshold);
        } catch (DataIntegrityViolationException ex) {
            throw new BusinessConflictException(
                    BackofficeErrorCode.BACKOFFICE_ALERT_THRESHOLD_DUPLICATE,
                    Map.of("indicator", String.valueOf(request.getIndicator()),
                            "courseId", sanitizedCourseId != null ? sanitizedCourseId : ""),
                    "A threshold already exists for indicator " + request.getIndicator()
                            + " and course " + sanitizedCourseId, ex);
        }
        auditor.created(saved);
        log.info("Created alert threshold: id={}, indicator={}, courseId={}",
                saved.getId(), saved.getIndicator(), saved.getCourseId());
        return modelMapper.map(saved, AlertThresholdResponseDto.class);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional
    public AlertThresholdResponseDto updateThreshold(final UUID id, final AlertThresholdRequestDto request) {
        applyAdminScope();
        if (id == null) {
            throw new IllegalArgumentException("Threshold ID must not be null");
        }
        alertThresholdValidator.validateRequest(request);

        final AlertThreshold threshold = alertThresholdRepository.findByIdAndDeletedAtIsNull(id)
                .orElseThrow(() -> new ResourceNotFoundException(
                        BackofficeErrorCode.BACKOFFICE_ALERT_THRESHOLD_NOT_FOUND,
                        Map.of(THRESHOLD_ID_PARAM, String.valueOf(id)),
                        THRESHOLD_NOT_FOUND + id));
        validateThresholdOrganization(threshold, OrganizationContext.requireOrganizationId());

        final String sanitizedCourseId = alertThresholdValidator.sanitizeCourseId(request.getCourseId());
        validateCourseOrganization(sanitizedCourseId, OrganizationContext.requireOrganizationId());
        alertThresholdValidator.validateUpdate(threshold, request, sanitizedCourseId);

        final boolean changed = !isUnchanged(threshold, request);
        final Map<String, Object> before = AlertThresholdAuditor.snapshot(threshold);
        threshold.setMinValue(request.getMinValue());
        threshold.setMaxValue(request.getMaxValue());
        // An absent field keeps the duration: only an explicit null clears it.
        if (request.isDurationMinutesPresent()) {
            threshold.setDurationMinutes(request.getDurationMinutes());
        }
        breachTracker.reset(threshold.getId());

        if (request.getEnabled() != null) {
            final boolean wasEnabled = threshold.isEnabled();
            threshold.setEnabled(request.getEnabled());
            if (wasEnabled && !threshold.isEnabled()) {
                resolveActiveAlerts(threshold.getId(), "Resolved because threshold was disabled");
            }
        }

        final AlertThreshold updated = alertThresholdRepository.save(threshold);
        if (changed) {
            auditor.updated(updated, before);
        }
        log.info("Updated alert threshold: id={}, indicator={}, courseId={}",
                updated.getId(), updated.getIndicator(), updated.getCourseId());
        return modelMapper.map(updated, AlertThresholdResponseDto.class);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional
    public void deleteThreshold(final UUID id) {
        applyAdminScope();
        if (id == null) {
            throw new IllegalArgumentException("Threshold ID must not be null");
        }
        final AlertThreshold threshold = alertThresholdRepository.findByIdAndDeletedAtIsNull(id)
                .orElseThrow(() -> new ResourceNotFoundException(
                        BackofficeErrorCode.BACKOFFICE_ALERT_THRESHOLD_NOT_FOUND,
                        Map.of(THRESHOLD_ID_PARAM, String.valueOf(id)),
                        THRESHOLD_NOT_FOUND + id));
        validateThresholdOrganization(threshold, OrganizationContext.requireOrganizationId());

        final Map<String, Object> before = AlertThresholdAuditor.snapshot(threshold);
        threshold.setEnabled(false);
        breachTracker.reset(threshold.getId());
        threshold.setDeletedAt(OffsetDateTime.now(ZoneOffset.UTC));
        alertThresholdRepository.save(threshold);
        resolveActiveAlerts(threshold.getId(), "Resolved because threshold was deactivated");
        auditor.deleted(threshold, before);
        log.info("Deactivated alert threshold (soft delete): id={}", id);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional(readOnly = true)
    public AlertThresholdResponseDto getThresholdById(final UUID id) {
        applyAdminScope();
        if (id == null) {
            throw new IllegalArgumentException("Threshold ID must not be null");
        }
        final AlertThreshold threshold = alertThresholdRepository.findByIdAndDeletedAtIsNull(id)
                .orElseThrow(() -> new ResourceNotFoundException(
                        BackofficeErrorCode.BACKOFFICE_ALERT_THRESHOLD_NOT_FOUND,
                        Map.of(THRESHOLD_ID_PARAM, String.valueOf(id)),
                        THRESHOLD_NOT_FOUND + id));
        validateThresholdOrganization(threshold, OrganizationContext.requireOrganizationId());

        return modelMapper.map(threshold, AlertThresholdResponseDto.class);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional(readOnly = true)
    public List<AlertThresholdResponseDto> getThresholds(final String courseId) {
        applyAdminScope();

        final List<AlertThreshold> entities;
        if (courseId != null && !courseId.isBlank()) {
            final String cleanCourseId = alertThresholdValidator.sanitizeCourseId(courseId);
            validateCourseOrganization(cleanCourseId, OrganizationContext.requireOrganizationId());
            entities = alertThresholdRepository.findByCourseIdAndDeletedAtIsNull(cleanCourseId);
        } else {
            entities = alertThresholdRepository.findByDeletedAtIsNull();
        }

        if (entities == null || entities.isEmpty()) {
            return List.of();
        }

        return entities.stream()
                .map(entity -> modelMapper.map(entity, AlertThresholdResponseDto.class))
                .collect(Collectors.toList());
    }

    /** Checks configurable fields using numerical boundary equality.
     * @param threshold current threshold
     * @param request validated update
     * @return true when the effective update changes nothing
     */
    private boolean isUnchanged(AlertThreshold threshold, AlertThresholdRequestDto request) {
        return sameBoundary(threshold.getMinValue(), request.getMinValue())
                && sameBoundary(threshold.getMaxValue(), request.getMaxValue())
                && (request.getEnabled() == null || threshold.isEnabled() == request.getEnabled())
                && (!request.isDurationMinutesPresent()
                || Objects.equals(threshold.getDurationMinutes(), request.getDurationMinutes()));
    }

    /** Compares optional decimals without treating scale as a change.
     * @param previous stored boundary
     * @param requested requested boundary
     * @return true for equal numbers or two absent boundaries
     */
    private boolean sameBoundary(BigDecimal previous, BigDecimal requested) {
        return previous == null ? requested == null : requested != null && previous.compareTo(requested) == 0;
    }

    private void applyAdminScope() {
        reportScopeResolver.resolve(null);
        OrganizationContext.requireOrganizationId();
    }

    private void validateThresholdOrganization(final AlertThreshold threshold, final UUID organizationId) {
        if (threshold.getOrganizationId() != null && !threshold.getOrganizationId().equals(organizationId)) {
            throw new ResourceNotFoundException(
                    BackofficeErrorCode.BACKOFFICE_ALERT_THRESHOLD_NOT_FOUND,
                    Map.of(THRESHOLD_ID_PARAM, String.valueOf(threshold.getId())),
                    THRESHOLD_NOT_FOUND + threshold.getId());
        }
    }

    private void validateCourseOrganization(String courseId, UUID organizationId) {
        if (courseId == null) {
            return;
        }
        boolean belongsToOrganization = courseOrganizationRepository.findById(courseId)
                .map(course -> organizationId.equals(course.getOrganizationId()))
                .orElse(false);
        if (!belongsToOrganization) {
            throw new ResourceNotFoundException("Alert threshold course not found");
        }
    }

    private void resolveActiveAlerts(final UUID thresholdId, final String resolutionReason) {
        final List<Alert> activeAlerts = alertRepository.findByThresholdIdAndStatus(
                thresholdId, AlertStatus.ACTIVE);
        final OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        for (Alert alert : activeAlerts) {
            alert.setStatus(AlertStatus.RESOLVED);
            alert.setResolvedAt(now);
            final String existingDetails = alert.getDetails() != null ? alert.getDetails() : "";
            alert.setDetails(existingDetails.isEmpty()
                    ? resolutionReason
                    : existingDetails + " | " + resolutionReason);
            alertRepository.save(alert);
        }
    }
}
