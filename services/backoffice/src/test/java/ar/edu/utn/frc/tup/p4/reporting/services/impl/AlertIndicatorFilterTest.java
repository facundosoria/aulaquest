package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.AlertHistoryPageQueryDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.AlertPageDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.AlertResponseDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.Alert;
import ar.edu.utn.frc.tup.p4.reporting.entities.AlertIndicator;
import ar.edu.utn.frc.tup.p4.reporting.entities.AlertStatus;
import ar.edu.utn.frc.tup.p4.reporting.entities.AlertThreshold;
import ar.edu.utn.frc.tup.p4.reporting.repositories.AlertRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.ManualAlertRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScope;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScopeResolver;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.modelmapper.ModelMapper;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.test.context.TestConstructor;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;

/**
 * The exact indicator filter of the alert history, run through the real service and repository on the
 * embedded database: the filter is an AND on the stored code, it is added only when present, and the
 * total counts the filtered rows.
 */
@DataJpaTest
@Tag("unit")
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
class AlertIndicatorFilterTest {

    private static final OffsetDateTime BASE = OffsetDateTime.of(2026, 10, 1, 12, 0, 0, 0, ZoneOffset.UTC);

    private final AlertRepository alertRepository;

    private final ManualAlertRepository manualAlertRepository;

    private final EntityManager entityManager;

    private AlertHistoryServiceImpl service;

    AlertIndicatorFilterTest(final AlertRepository alertRepository, final ManualAlertRepository manualAlertRepository,
                             final EntityManager entityManager) {
        this.alertRepository = alertRepository;
        this.manualAlertRepository = manualAlertRepository;
        this.entityManager = entityManager;
    }

    /**
     * Five alerts: values 1 and 2 are FAILURE_RATE (1 active, 2 resolved, 2 about course c-1), 3 is
     * DROPOUT_RATE (active, details mention "failure"), 4 and 5 are CSAT_DETRACTORS.
     */
    @BeforeEach
    void setUp() {
        final ReportScopeResolver resolver = Mockito.mock(ReportScopeResolver.class);
        Mockito.when(resolver.resolve(any())).thenReturn(ReportScope.all());
        service = new AlertHistoryServiceImpl(alertRepository, manualAlertRepository, resolver, new ModelMapper());
        final AlertThreshold threshold = new AlertThreshold();
        threshold.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        threshold.setIndicator(AlertIndicator.FAILURE_RATE);
        threshold.setMinValue(BigDecimal.ZERO);
        threshold.setMaxValue(new BigDecimal("30"));
        threshold.setEnabled(true);
        entityManager.persist(threshold);
        persist(threshold, 1, AlertIndicator.FAILURE_RATE, AlertStatus.ACTIVE, null, "rate");
        persist(threshold, 2, AlertIndicator.FAILURE_RATE, AlertStatus.RESOLVED, "c-1", "rate");
        persist(threshold, 3, AlertIndicator.DROPOUT_RATE, AlertStatus.ACTIVE, null, "failure mentioned");
        persist(threshold, 4, AlertIndicator.CSAT_DETRACTORS, AlertStatus.ACTIVE, "c-1", "csat");
        persist(threshold, 5, AlertIndicator.CSAT_DETRACTORS, AlertStatus.RESOLVED, null, "csat");
        entityManager.flush();
        entityManager.clear();
    }

    private void persist(final AlertThreshold threshold, final int value, final AlertIndicator indicator,
                         final AlertStatus status, final String courseId, final String details) {
        final Alert alert = new Alert();
        alert.setThreshold(threshold);
        alert.setIndicator(indicator);
        alert.setStatus(status);
        alert.setCourseId(courseId);
        alert.setDetails(details);
        alert.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        alert.setCurrentValue(BigDecimal.valueOf(value));
        alert.setTriggeredAt(BASE.plusMinutes(value));
        entityManager.persist(alert);
    }

    private static List<Integer> values(final AlertPageDto<AlertResponseDto> page) {
        return page.getItems().stream().map(alert -> alert.getCurrentValue().intValue()).toList();
    }

    private static AlertHistoryPageQueryDto query() {
        final AlertHistoryPageQueryDto query = new AlertHistoryPageQueryDto();
        query.setSort("current_value,asc");
        return query;
    }

    @Test
    @DisplayName("without an indicator every alert is listed")
    void alerts_noIndicator_listsEveryAlert() {
        // GIVEN
        final AlertHistoryPageQueryDto query = query();

        // WHEN
        final AlertPageDto<AlertResponseDto> page = service.alerts(query);

        // THEN
        assertEquals(List.of(1, 2, 3, 4, 5), values(page));
        assertEquals(5, page.getTotalElements());
    }

    @Test
    @DisplayName("an indicator keeps only the alerts of that exact indicator and the total reflects it")
    void alerts_indicator_keepsOnlyThatIndicator() {
        // GIVEN
        final AlertHistoryPageQueryDto query = query();
        query.setIndicator(AlertIndicator.FAILURE_RATE);

        // WHEN
        final AlertPageDto<AlertResponseDto> page = service.alerts(query);

        // THEN the DROPOUT_RATE alert that mentions "failure" in its details is not a match
        assertEquals(List.of(1, 2), values(page));
        assertEquals(2, page.getTotalElements());
    }

    @Test
    @DisplayName("the indicator filter combines with status, course and paging")
    void alerts_indicatorWithStatusCourseAndPaging_combinesAsAnd() {
        // GIVEN
        final AlertHistoryPageQueryDto byStatus = query();
        byStatus.setIndicator(AlertIndicator.CSAT_DETRACTORS);
        byStatus.setStatus(AlertStatus.ACTIVE);
        final AlertHistoryPageQueryDto byCourse = query();
        byCourse.setIndicator(AlertIndicator.FAILURE_RATE);
        byCourse.setCourseId("c-1");
        final AlertHistoryPageQueryDto paged = query();
        paged.setIndicator(AlertIndicator.CSAT_DETRACTORS);
        paged.setSize(1);
        paged.setPage(1);

        // WHEN
        final AlertPageDto<AlertResponseDto> statusPage = service.alerts(byStatus);
        final AlertPageDto<AlertResponseDto> coursePage = service.alerts(byCourse);
        final AlertPageDto<AlertResponseDto> secondPage = service.alerts(paged);

        // THEN
        assertEquals(List.of(4), values(statusPage));
        assertEquals(List.of(2), values(coursePage));
        assertEquals(List.of(5), values(secondPage));
        assertEquals(2, secondPage.getTotalElements());
    }

    @Test
    @DisplayName("the indicator filter is independent of the text search and ANDs with it")
    void alerts_indicatorWithText_isAnAndNotAnAlternative() {
        // GIVEN the text "failure" matches the details of alert 3 only
        final AlertHistoryPageQueryDto query = query();
        query.setQ("failure");
        query.setIndicators(List.of(AlertIndicator.FAILURE_RATE));
        query.setIndicator(AlertIndicator.DROPOUT_RATE);

        // WHEN
        final AlertPageDto<AlertResponseDto> both = service.alerts(query);
        query.setIndicator(AlertIndicator.CSAT_DETRACTORS);
        final AlertPageDto<AlertResponseDto> none = service.alerts(query);

        // THEN the search alternatives (text or FAILURE_RATE) still apply, and the exact filter narrows them
        assertEquals(List.of(3), values(both));
        assertEquals(List.of(), values(none));
    }
}
