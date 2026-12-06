package ar.edu.utn.frc.tup.p4.reporting.services.dynamic;

import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("ExecutableMetrics")
class ExecutableMetricsTest {

    @Mock
    private ReportMetricAvailability availability;

    private ExecutableMetrics executableMetrics;

    @BeforeEach
    void setUp() {
        executableMetrics = new ExecutableMetrics(availability);
    }

    @Test
    @DisplayName("of keeps the executable metrics the catalog offers, in the order they were asked")
    void of_executableAndOffered_keepsTheOrderOfTheRequest() {
        // GIVEN
        when(availability.availableMetrics()).thenReturn(EnumSet.allOf(ReportMetric.class));

        // WHEN
        List<ReportMetric> kept = executableMetrics.of(
                List.of(ReportMetric.XP_EARNED, ReportMetric.APPROVAL_RATE, ReportMetric.ACTIVE_STUDENTS));

        // THEN
        assertThat(kept).containsExactly(
                ReportMetric.XP_EARNED, ReportMetric.APPROVAL_RATE, ReportMetric.ACTIVE_STUDENTS);
    }

    @Test
    @DisplayName("of drops an executable metric the catalog does not offer")
    void of_executableButNotOffered_dropsIt() {
        // GIVEN
        Set<ReportMetric> offered = EnumSet.of(ReportMetric.APPROVAL_RATE);
        when(availability.availableMetrics()).thenReturn(offered);

        // WHEN
        List<ReportMetric> kept = executableMetrics.of(
                List.of(ReportMetric.APPROVAL_RATE, ReportMetric.ACTIVE_STUDENTS));

        // THEN
        assertThat(kept).containsExactly(ReportMetric.APPROVAL_RATE);
    }

    @Test
    @DisplayName("of never lets the catalog alone enable a metric the engine cannot compute")
    void of_offeredButNotExecutable_dropsIt() {
        // GIVEN
        when(availability.availableMetrics()).thenReturn(EnumSet.allOf(ReportMetric.class));

        // WHEN
        List<ReportMetric> kept = executableMetrics.of(
                List.of(ReportMetric.AI_TUTOR_USAGE, ReportMetric.APPROVAL_RATE));

        // THEN
        assertThat(kept).containsExactly(ReportMetric.APPROVAL_RATE);
    }

    @Test
    @DisplayName("of skips a null element instead of failing")
    void of_nullElement_skipsIt() {
        // GIVEN
        when(availability.availableMetrics()).thenReturn(EnumSet.allOf(ReportMetric.class));

        // WHEN
        List<ReportMetric> kept = executableMetrics.of(Arrays.asList(null, ReportMetric.APPROVAL_RATE, null));

        // THEN
        assertThat(kept).containsExactly(ReportMetric.APPROVAL_RATE);
    }

    @Test
    @DisplayName("of answers an empty list for a null request without asking the catalog")
    void of_nullRequest_returnsEmptyWithoutAskingTheCatalog() {
        // WHEN
        List<ReportMetric> kept = executableMetrics.of(null);

        // THEN
        assertThat(kept).isEmpty();
        verifyNoInteractions(availability);
    }

    @Test
    @DisplayName("of answers an empty list for an empty request without asking the catalog")
    void of_emptyRequest_returnsEmptyWithoutAskingTheCatalog() {
        // WHEN
        List<ReportMetric> kept = executableMetrics.of(List.of());

        // THEN
        assertThat(kept).isEmpty();
        verifyNoInteractions(availability);
    }
}
