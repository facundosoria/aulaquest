package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.AlertPageQueryDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.AlertSummaryDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.Alert;
import ar.edu.utn.frc.tup.p4.reporting.entities.ManualAlert;
import ar.edu.utn.frc.tup.p4.reporting.repositories.AlertRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.ManualAlertRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScope;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScopeResolver;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.modelmapper.ModelMapper;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests of {@link AlertHistoryServiceImpl}: the manual alert history and its counter never
 * read beyond the organization of the resolved scope.
 */
@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("AlertHistoryServiceImpl: manual alerts are limited to the organization of the scope")
class AlertHistoryServiceImplTest {

    private static final UUID ORGANIZATION = UUID.fromString("33333333-3333-4333-8333-333333333333");

    @Mock
    private AlertRepository alertRepository;

    @Mock
    private ManualAlertRepository manualAlertRepository;

    @Mock
    private ReportScopeResolver reportScopeResolver;

    @Mock
    private Root<ManualAlert> root;

    @Mock
    private CriteriaBuilder builder;

    @Mock
    private Path<Object> organizationPath;

    @Mock
    private Predicate organizationPredicate;

    @Mock
    private Path<Object> deletedAtPath;

    @Mock
    private Predicate listedPredicate;

    @Mock
    private Predicate scopePredicate;

    private AlertHistoryServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new AlertHistoryServiceImpl(alertRepository, manualAlertRepository, reportScopeResolver,
                new ModelMapper());
        when(reportScopeResolver.resolve(null)).thenReturn(ReportScope.forOrganization(ORGANIZATION));
    }

    @Test
    @DisplayName("manual without a course lists the alerts of the organization of the scope that were not removed")
    @SuppressWarnings("unchecked")
    void manual_withoutCourse_filtersByTheOrganizationOfTheScope() {
        // GIVEN
        final Page<ManualAlert> empty = new PageImpl<>(List.of());
        when(manualAlertRepository.findAll(any(Specification.class), any(Pageable.class))).thenReturn(empty);
        when(root.get("organizationId")).thenReturn(organizationPath);
        when(root.get("deletedAt")).thenReturn(deletedAtPath);
        when(builder.equal(organizationPath, ORGANIZATION)).thenReturn(organizationPredicate);
        when(builder.isNull(deletedAtPath)).thenReturn(listedPredicate);
        when(builder.and(organizationPredicate, listedPredicate)).thenReturn(scopePredicate);

        // WHEN
        service.manual(new AlertPageQueryDto());

        // THEN the specification handed to the repository is the organization and not-removed predicate
        final ArgumentCaptor<Specification<ManualAlert>> captured = ArgumentCaptor.forClass(Specification.class);
        verify(manualAlertRepository).findAll(captured.capture(), any(Pageable.class));
        assertEquals(scopePredicate, captured.getValue().toPredicate(root, null, builder));
    }

    @Test
    @DisplayName("alerts without sort asks for the current order: status asc, triggeredAt desc, id desc")
    @SuppressWarnings("unchecked")
    void alerts_withoutSort_keepsTheCurrentOrder() {
        // GIVEN
        when(alertRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<Alert>(List.of()));

        // WHEN
        service.alerts(new AlertPageQueryDto());

        // THEN
        final ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(alertRepository).findAll(any(Specification.class), pageable.capture());
        assertEquals(AlertSortResolver.ALERTS_DEFAULT, pageable.getValue().getSort());
    }

    @Test
    @DisplayName("alerts with a sort hands the resolved order to the repository, so the database orders the whole history")
    @SuppressWarnings("unchecked")
    void alerts_withSort_ordersInTheRepositoryQuery() {
        // GIVEN
        when(alertRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<Alert>(List.of()));
        final AlertPageQueryDto query = new AlertPageQueryDto();
        query.setSort("current_value,DESC");

        // WHEN
        service.alerts(query);

        // THEN
        final ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(alertRepository).findAll(any(Specification.class), pageable.capture());
        assertEquals(AlertSortResolver.resolveAlerts("current_value,desc"), pageable.getValue().getSort());
    }

    @Test
    @DisplayName("manual without sort asks for the current order: createdAt desc, id desc")
    @SuppressWarnings("unchecked")
    void manual_withoutSort_keepsTheCurrentOrder() {
        // GIVEN
        when(manualAlertRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<ManualAlert>(List.of()));

        // WHEN
        service.manual(new AlertPageQueryDto());

        // THEN
        final ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(manualAlertRepository).findAll(any(Specification.class), pageable.capture());
        assertEquals(AlertSortResolver.MANUAL_DEFAULT, pageable.getValue().getSort());
    }

    @Test
    @DisplayName("manual with a sort hands the resolved order to the repository")
    @SuppressWarnings("unchecked")
    void manual_withSort_ordersInTheRepositoryQuery() {
        // GIVEN
        when(manualAlertRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<ManualAlert>(List.of()));
        final AlertPageQueryDto query = new AlertPageQueryDto();
        query.setSort("title");

        // WHEN
        service.manual(query);

        // THEN
        final ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(manualAlertRepository).findAll(any(Specification.class), pageable.capture());
        assertEquals(AlertSortResolver.resolveManual("title"), pageable.getValue().getSort());
    }

    @Test
    @DisplayName("summary counts the manual alerts of the organization of the scope only")
    void summary_countsOnlyTheManualAlertsOfTheOrganization() {
        // GIVEN
        when(manualAlertRepository.countByOrganizationIdAndDeletedAtIsNull(ORGANIZATION)).thenReturn(4L);

        // WHEN
        final AlertSummaryDto summary = service.summary();

        // THEN
        assertEquals(4L, summary.getManualAlerts());
        verify(manualAlertRepository).countByOrganizationIdAndDeletedAtIsNull(ORGANIZATION);
    }
}
