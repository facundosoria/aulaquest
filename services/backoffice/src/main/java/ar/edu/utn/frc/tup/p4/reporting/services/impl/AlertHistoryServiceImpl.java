package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.AlertHistoryPageQueryDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.AlertPageDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.AlertPageQueryDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.AlertResponseDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.AlertSummaryDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.ManualAlertResponseDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.Alert;
import ar.edu.utn.frc.tup.p4.reporting.entities.AlertStatus;
import ar.edu.utn.frc.tup.p4.reporting.entities.ManualAlert;
import ar.edu.utn.frc.tup.p4.reporting.repositories.AlertRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.ManualAlertRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.AlertHistoryService;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScopeResolver;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import lombok.RequiredArgsConstructor;
import org.modelmapper.ModelMapper;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** Database pagination and counts; no complete history is loaded in memory. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AlertHistoryServiceImpl implements AlertHistoryService {
    /** Java persistence property shared by exact and translated course filters. */
    private static final String COURSE_ID = "courseId";
    /** Java persistence property that holds the owning organization. */
    private static final String ORGANIZATION_ID = "organizationId";
    /** Threshold alert persistence. */
    private final AlertRepository alertRepository;
    /** Manual alert persistence. */
    private final ManualAlertRepository manualAlerts;
    /** Applies the authenticated ADMIN scope before every query. */
    private final ReportScopeResolver scope;
    /** Shared DTO mapper. */
    private final ModelMapper mapper;

    /** {@inheritDoc} */
    @Override
    public AlertPageDto<AlertResponseDto> alerts(final AlertPageQueryDto query) {
        scope.resolve(null);
        final Page<Alert> page = alertRepository.findAll(alertFilter(query),
                PageRequest.of(query.getPage(), query.getSize(), AlertSortResolver.resolveAlerts(query.getSort())));
        final List<AlertResponseDto> rows = page.getContent().stream().map(this::alertDto).toList();
        return new AlertPageDto<>(rows, page.getNumber(), page.getSize(), page.getTotalElements());
    }

    /** {@inheritDoc} */
    @Override
    public AlertPageDto<ManualAlertResponseDto> manual(final AlertPageQueryDto query) {
        final UUID organizationId = scope.resolve(null).getOrganizationId();
        final Specification<ManualAlert> filter = (root, criteria, builder) -> {
            // A removed alert leaves the history; its record and its notices stay.
            final Predicate ownedByOrganization = builder.and(
                    builder.equal(root.get(ORGANIZATION_ID), organizationId),
                    builder.isNull(root.get("deletedAt")));
            return query.getCourseId() == null
                    ? ownedByOrganization
                    : builder.and(ownedByOrganization, builder.equal(root.get(COURSE_ID), query.getCourseId()));
        };
        final Page<ManualAlert> page = manualAlerts.findAll(filter,
                PageRequest.of(query.getPage(), query.getSize(), AlertSortResolver.resolveManual(query.getSort())));
        final List<ManualAlertResponseDto> rows = page.getContent().stream()
                .map(alert -> mapper.map(alert, ManualAlertResponseDto.class)).toList();
        return new AlertPageDto<>(rows, page.getNumber(), page.getSize(), page.getTotalElements());
    }

    /** {@inheritDoc} */
    @Override
    public AlertSummaryDto summary() {
        final UUID organizationId = scope.resolve(null).getOrganizationId();
        final Specification<Alert> active = (root, query, builder) -> builder.equal(root.get("status"), AlertStatus.ACTIVE);
        return new AlertSummaryDto(alertRepository.count(active), manualAlerts.countByOrganizationIdAndDeletedAtIsNull(organizationId));
    }

    /**
     * Maps the threshold identity without exposing a persistence proxy.
     * @param alert stored alert
     * @return HTTP response
     */
    private AlertResponseDto alertDto(final Alert alert) {
        final AlertResponseDto dto = mapper.map(alert, AlertResponseDto.class);
        if (alert.getThreshold() != null) {
            dto.setThresholdId(alert.getThreshold().getId());
        }
        return dto;
    }

    /**
     * Combines exact filters and translated search candidates in SQL.
     * @param query request filters
     * @return database predicate
     */
    private Specification<Alert> alertFilter(final AlertPageQueryDto query) {
        return (root, criteria, builder) -> {
            final List<Predicate> filters = new ArrayList<>();
            if (query.getStatus() != null) {
                filters.add(builder.equal(root.get("status"), query.getStatus()));
            }
            if (query instanceof AlertHistoryPageQueryDto history && history.getIndicator() != null) {
                filters.add(builder.equal(root.get("indicator"), history.getIndicator()));
            }
            if (query.isPlatform()) {
                filters.add(builder.isNull(root.get(COURSE_ID)));
            } else if (query.getCourseId() != null) {
                filters.add(builder.equal(root.get(COURSE_ID), query.getCourseId()));
            }
            if (query.getQ() != null && !query.getQ().isBlank()) {
                filters.add(searchPredicate(root, builder, query));
            }
            return builder.and(filters.toArray(Predicate[]::new));
        };
    }

    /**
     * Combines literal text and translated candidates without widening scope.
     * @param root alert entity root
     * @param builder SQL predicate factory
     * @param query translated search candidates
     * @return alternatives for the search filter
     */
    private Predicate searchPredicate(final Root<Alert> root, final CriteriaBuilder builder,
                                      final AlertPageQueryDto query) {
        final String text = query.getQ().trim().toLowerCase(Locale.ROOT)
                .replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
        final List<Predicate> matches = new ArrayList<>();
        matches.add(builder.like(builder.lower(root.get("details")), "%" + text + "%", '\\'));
        if (!query.getIndicators().isEmpty()) {
            matches.add(root.get("indicator").in(query.getIndicators()));
        }
        if (!query.getCourses().isEmpty()) {
            matches.add(root.get(COURSE_ID).in(query.getCourses()));
        }
        if (query.isGlobalMatch()) {
            matches.add(builder.isNull(root.get(COURSE_ID)));
        }
        return builder.or(matches.toArray(Predicate[]::new));
    }
}
