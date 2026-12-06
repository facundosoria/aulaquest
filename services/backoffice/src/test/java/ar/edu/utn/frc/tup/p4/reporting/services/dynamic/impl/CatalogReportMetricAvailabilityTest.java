package ar.edu.utn.frc.tup.p4.reporting.services.dynamic.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.MetricAvailability;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetricInfoDto;
import ar.edu.utn.frc.tup.p4.reporting.services.ReportMetricCatalogService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
class CatalogReportMetricAvailabilityTest {

    @Mock
    private ReportMetricCatalogService reportMetricCatalogService;

    @InjectMocks
    private CatalogReportMetricAvailability availability;

    private static ReportMetricInfoDto entry(ReportMetric metric, MetricAvailability metricAvailability) {
        return ReportMetricInfoDto.builder().metric(metric).sourceTeam("T03").availability(metricAvailability)
                .build();
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(MetricAvailability.class)
    @DisplayName("availableMetrics - only a metric the catalog offers as AVAILABLE can run")
    void availableMetrics_catalogEntry_isListedOnlyWhenAvailable(MetricAvailability catalogAnswer) {
        // GIVEN
        when(reportMetricCatalogService.listMetrics()).thenReturn(List.of(
                entry(ReportMetric.APPROVAL_RATE, MetricAvailability.AVAILABLE),
                entry(ReportMetric.WEEKLY_ACTIVITY, catalogAnswer)));

        // WHEN
        Set<ReportMetric> available = availability.availableMetrics();

        // THEN
        assertEquals(catalogAnswer == MetricAvailability.AVAILABLE
                ? EnumSet.of(ReportMetric.APPROVAL_RATE, ReportMetric.WEEKLY_ACTIVITY)
                : EnumSet.of(ReportMetric.APPROVAL_RATE), available);
    }

    @Test
    @DisplayName("availableMetrics - metric missing from the catalog: not available (fail closed)")
    void availableMetrics_metricMissingFromTheCatalog_isNotListed() {
        // GIVEN
        when(reportMetricCatalogService.listMetrics()).thenReturn(List.of(
                entry(ReportMetric.APPROVAL_RATE, MetricAvailability.AVAILABLE)));

        // WHEN
        Set<ReportMetric> available = availability.availableMetrics();

        // THEN
        assertEquals(EnumSet.of(ReportMetric.APPROVAL_RATE), available);
    }

    @Test
    @DisplayName("availableMetrics - empty catalog: nothing is available and the catalog is read once")
    void availableMetrics_emptyCatalog_isEmptyAfterOneRead() {
        // GIVEN
        when(reportMetricCatalogService.listMetrics()).thenReturn(List.of());

        // WHEN
        Set<ReportMetric> available = availability.availableMetrics();

        // THEN
        assertEquals(Set.of(), available);
        verify(reportMetricCatalogService, times(1)).listMetrics();
    }

    @Test
    @DisplayName("availableMetrics - the catalog is asked on every call, so an agreed contract shows without a deploy")
    void availableMetrics_contractGetsAgreed_followsTheCatalogWithoutCaching() {
        // GIVEN
        when(reportMetricCatalogService.listMetrics())
                .thenReturn(List.of(entry(ReportMetric.DROPOUT_RATE, MetricAvailability.AWAITING_CONTRACT)))
                .thenReturn(List.of(entry(ReportMetric.DROPOUT_RATE, MetricAvailability.AVAILABLE)));

        // WHEN
        Set<ReportMetric> before = availability.availableMetrics();
        Set<ReportMetric> after = availability.availableMetrics();

        // THEN
        assertEquals(Set.of(), before);
        assertEquals(EnumSet.of(ReportMetric.DROPOUT_RATE), after);
        verify(reportMetricCatalogService, times(2)).listMetrics();
    }
}
