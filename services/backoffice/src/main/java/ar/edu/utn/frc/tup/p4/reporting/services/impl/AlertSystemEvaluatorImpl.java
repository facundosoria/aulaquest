package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.AlertResponseDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.Alert;
import ar.edu.utn.frc.tup.p4.reporting.entities.AlertThreshold;
import ar.edu.utn.frc.tup.p4.reporting.repositories.AlertThresholdRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.CourseOrganizationRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.AlertMetricCalculator;
import ar.edu.utn.frc.tup.p4.reporting.services.AlertSystemEvaluator;
import ar.edu.utn.frc.tup.p4.reporting.services.MinimumSampleProvider;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScope;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TenantContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.modelmapper.ModelMapper;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * System-level evaluator processing enabled alert thresholds.
 * Evaluates metrics per course in isolated transactions.
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class AlertSystemEvaluatorImpl implements AlertSystemEvaluator {

    /** Repository managing configurable alert thresholds. */
    private final AlertThresholdRepository alertThresholdRepository;

    /** Organization ownership of reported courses. */
    private final CourseOrganizationRepository courseOrganizationRepository;

    /** Calculator computing metric values for indicators. */
    private final AlertMetricCalculator alertMetricCalculator;

    /** Tenant context for applying RLS scopes. */
    private final TenantContext tenantContext;

    /** Transaction manager for isolated evaluations. */
    private final PlatformTransactionManager transactionManager;

    /** ModelMapper for entity-DTO transformations. */
    private final ModelMapper modelMapper;

    /** Evaluation engine managing threshold checks and alert persistence. */
    private final AlertEvaluationEngine alertEvaluationEngine;

    /** Provider for minimum CSAT sample size from PAR-18. */
    private final MinimumSampleProvider minimumSampleProvider;

    /**
     * {@inheritDoc}
     */
    @Override
    public List<AlertResponseDto> evaluateAll() {
        return evaluate(Optional.empty());
    }

    /** {@inheritDoc} */
    @Override
    public List<AlertResponseDto> evaluateOrganization(UUID organizationId) {
        if (organizationId == null) {
            throw new IllegalArgumentException("Organization ID must not be null");
        }
        return evaluate(Optional.of(organizationId));
    }

    private List<AlertResponseDto> evaluate(Optional<UUID> organizationId) {
        final TransactionTemplate readOnlyTx = new TransactionTemplate(transactionManager);
        readOnlyTx.setReadOnly(true);

        final EvaluationTargets targets = loadEvaluationTargets(readOnlyTx, organizationId);
        if (targets == null || targets.thresholds() == null || targets.thresholds().isEmpty()) {
            return List.of();
        }

        final int minimumSample = minimumSampleProvider.getMinimumSample();
        final TransactionTemplate writeTx = new TransactionTemplate(transactionManager);
        writeTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

        final List<AlertResponseDto> results = new ArrayList<>();
        for (AlertThreshold threshold : targets.thresholds()) {
            evaluateThresholdForCourses(
                    threshold, targets.courses(), minimumSample, readOnlyTx, writeTx, results);
        }

        return results;
    }

    private EvaluationTargets loadEvaluationTargets(final TransactionTemplate readOnlyTx,
                                                   final Optional<UUID> organizationId) {
        return readOnlyTx.execute(status -> {
            if (organizationId.isPresent()) {
                tenantContext.apply(ReportScope.forOrganization(organizationId.get()));
            } else {
                tenantContext.applySystemScope();
            }
            final List<AlertThreshold> thresholds =
                    alertThresholdRepository.findByEnabledTrueAndDeletedAtIsNull();
            final List<String> courses = alertMetricCalculator.getAvailableCourses();
            return new EvaluationTargets(thresholds, courses);
        });
    }

    private void evaluateThresholdForCourses(final AlertThreshold threshold,
                                             final List<String> availableCourses,
                                             final int minimumSample,
                                             final TransactionTemplate readOnlyTx,
                                             final TransactionTemplate writeTx,
                                             final List<AlertResponseDto> results) {
        final List<String> targetCourses = resolveCoursesForThreshold(threshold, availableCourses);
        for (String courseId : targetCourses) {
            evaluateCourseThresholdPair(threshold, courseId, minimumSample, readOnlyTx, writeTx)
                    .ifPresent(results::add);
        }
    }

    private List<String> resolveCoursesForThreshold(final AlertThreshold threshold,
                                                    final List<String> availableCourses) {
        if (threshold.getCourseId() != null) {
            return courseOrganizationRepository.findById(threshold.getCourseId())
                    .filter(course -> threshold.getOrganizationId().equals(course.getOrganizationId()))
                    .map(course -> List.of(course.getCourseId()))
                    .orElseGet(List::of);
        }
        if (availableCourses == null) {
            return List.of();
        }
        return availableCourses.stream()
                .filter(courseId -> courseOrganizationRepository.findById(courseId)
                        .map(course -> threshold.getOrganizationId().equals(course.getOrganizationId()))
                        .orElse(false))
                .toList();
    }

    private Optional<AlertResponseDto> evaluateCourseThresholdPair(final AlertThreshold threshold,
                                                                   final String courseId,
                                                                   final int minimumSample,
                                                                   final TransactionTemplate readOnlyTx,
                                                                   final TransactionTemplate writeTx) {
        try {
            final BigDecimal metricValue = readOnlyTx.execute(status -> {
                tenantContext.apply(ReportScope.forCourse(courseId, threshold.getOrganizationId()));
                return alertMetricCalculator.computeMetric(
                        threshold.getIndicator(), courseId, minimumSample);
            });

            if (metricValue == null) {
                return Optional.empty();
            }

            final Optional<Alert> alert = writeTx.execute(status -> {
                tenantContext.apply(ReportScope.forCourse(courseId, threshold.getOrganizationId()));
                return alertEvaluationEngine.evaluate(threshold, courseId, metricValue);
            });

            return alert.map(this::mapToResponse);
        } catch (Exception ex) {
            log.error("Failed to evaluate alert threshold id={} for course {}: {}",
                    threshold.getId(), courseId, ex.getMessage(), ex);
            return Optional.empty();
        }
    }

    private AlertResponseDto mapToResponse(final Alert entity) {
        final AlertResponseDto dto = modelMapper.map(entity, AlertResponseDto.class);
        if (entity.getThreshold() != null) {
            dto.setThresholdId(entity.getThreshold().getId());
        }
        return dto;
    }

    private record EvaluationTargets(List<AlertThreshold> thresholds, List<String> courses) { }
}
