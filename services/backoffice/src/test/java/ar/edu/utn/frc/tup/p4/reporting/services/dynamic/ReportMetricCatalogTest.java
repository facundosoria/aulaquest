package ar.edu.utn.frc.tup.p4.reporting.services.dynamic;

import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.MetricAvailability;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetricInfoDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.contracts.ContractStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Specification of the metric catalog of US-15: the closed allow-list of
 * metrics with the theme that supplies each one and whether it can be used
 * today. A metric that depends on a theme is available only once the contract
 * with that theme is AGREED; until then it waits for the contract.
 */
@Tag("unit")
class ReportMetricCatalogTest {

    private static final Set<ReportMetric> T03_METRICS = EnumSet.of(ReportMetric.ACTIVE_STUDENTS,
            ReportMetric.WEEKLY_ACTIVITY, ReportMetric.RESOLUTION_PACE, ReportMetric.APPROVAL_RATE,
            ReportMetric.FAILURE_RATE, ReportMetric.AVG_RESOLUTION_TIME, ReportMetric.XP_EARNED);

    private static final Set<ReportMetric> SURVEY_METRICS = EnumSet.of(ReportMetric.CSAT_SATISFIED_PCT,
            ReportMetric.CSAT_DETRACTOR_PCT, ReportMetric.SURVEY_RESPONSES, ReportMetric.SURVEY_ABSTENTIONS);

    private static final Set<ReportMetric> OUTCOME_METRICS = EnumSet.of(ReportMetric.PROMOTION_RATE,
            ReportMetric.DROPOUT_RATE);

    private static Map<ReportMetric, ReportMetricInfoDto> byMetric(Map<String, ContractStatus> contracts) {
        Map<ReportMetric, ReportMetricInfoDto> result = new EnumMap<>(ReportMetric.class);
        ReportMetricCatalog.describeAll(contracts).forEach(info -> result.put(info.getMetric(), info));
        return result;
    }

    static Stream<ContractStatus> statusesThatDoNotAgree() {
        return Arrays.stream(ContractStatus.values()).filter(status -> status != ContractStatus.AGREED);
    }

    @Test
    @DisplayName("Every metric the catalog offers has exactly one entry, in declaration order")
    void describeAll_everyOfferedMetric_hasExactlyOneEntryInDeclarationOrder() {
        // GIVEN: no contract is known
        Map<String, ContractStatus> contracts = Map.of();

        // WHEN
        List<ReportMetricInfoDto> catalog = ReportMetricCatalog.describeAll(contracts);

        // THEN
        assertEquals(Arrays.stream(ReportMetric.values()).filter(metric -> metric != ReportMetric.AI_TUTOR_USAGE).toList(),
                catalog.stream().map(ReportMetricInfoDto::getMetric).toList());
    }

    @Test
    @DisplayName("Every entry names the theme that supplies the metric")
    void describeAll_everyEntry_namesItsSourceTheme() {
        // GIVEN
        Map<String, ContractStatus> contracts = Map.of();

        // WHEN
        List<ReportMetricInfoDto> catalog = ReportMetricCatalog.describeAll(contracts);

        // THEN
        catalog.forEach(info -> assertTrue(info.getSourceTeam() != null && !info.getSourceTeam().isBlank(),
                "Missing source for " + info.getMetric()));
    }

    @ParameterizedTest(name = "{0} with the T03 contract AGREED")
    @EnumSource(value = ReportMetric.class, names = {"ACTIVE_STUDENTS", "WEEKLY_ACTIVITY", "RESOLUTION_PACE",
            "APPROVAL_RATE", "FAILURE_RATE", "AVG_RESOLUTION_TIME", "XP_EARNED"})
    @DisplayName("A T03 metric is available once the T03 contract is agreed")
    void describeAll_t03MetricWithAgreedContract_isAvailable(ReportMetric metric) {
        // GIVEN
        Map<String, ContractStatus> contracts = Map.of("T03", ContractStatus.AGREED);

        // WHEN
        ReportMetricInfoDto info = byMetric(contracts).get(metric);

        // THEN
        assertEquals("T03", info.getSourceTeam());
        assertEquals(MetricAvailability.AVAILABLE, info.getAvailability());
    }

    @ParameterizedTest(name = "T03 contract {0}")
    @MethodSource("statusesThatDoNotAgree")
    @DisplayName("A T03 metric waits for the contract while it is not agreed")
    void describeAll_t03MetricsWithoutAgreedContract_awaitTheContract(ContractStatus status) {
        // GIVEN
        Map<String, ContractStatus> contracts = Map.of("T03", status);

        // WHEN
        Map<ReportMetric, ReportMetricInfoDto> catalog = byMetric(contracts);

        // THEN
        T03_METRICS.forEach(metric -> assertEquals(MetricAvailability.AWAITING_CONTRACT,
                catalog.get(metric).getAvailability(), metric + " must wait for the T03 contract"));
    }

    @Test
    @DisplayName("The AI tutor usage left the catalog: it is not offered whatever the contracts say")
    void describeAll_aiTutorUsage_isNotOfferedEvenWithEveryContractAgreed() {
        // GIVEN: every contract is agreed
        Map<String, ContractStatus> contracts = Map.of("T02", ContractStatus.AGREED, "T03", ContractStatus.AGREED,
                "T05", ContractStatus.AGREED);

        // WHEN
        Map<ReportMetric, ReportMetricInfoDto> catalog = byMetric(contracts);

        // THEN
        assertFalse(catalog.containsKey(ReportMetric.AI_TUTOR_USAGE));
    }

    @Test
    @DisplayName("The XP earned is available but carries a note: it is an approximation of T10's exact XP")
    void describeAll_xpEarned_isAvailableWithAnApproximationNote() {
        // GIVEN: the T03 contract is agreed
        Map<String, ContractStatus> contracts = Map.of("T03", ContractStatus.AGREED);

        // WHEN
        ReportMetricInfoDto info = byMetric(contracts).get(ReportMetric.XP_EARNED);

        // THEN
        assertEquals(MetricAvailability.AVAILABLE, info.getAvailability());
        assertNotNull(info.getNote());
        assertTrue(info.getNote().contains("T10"), "The note must say T10 owns the exact XP");
    }

    @Test
    @DisplayName("The risk distribution comes from our own read model and needs no contract")
    void describeAll_riskDistribution_isAvailableWithoutAnyContract() {
        // GIVEN: no contract is known
        Map<String, ContractStatus> contracts = Map.of();

        // WHEN
        ReportMetricInfoDto info = byMetric(contracts).get(ReportMetric.RISK_DISTRIBUTION);

        // THEN
        assertEquals("T12", info.getSourceTeam());
        assertEquals(MetricAvailability.AVAILABLE, info.getAvailability());
    }

    @ParameterizedTest(name = "{0} with the T02 contract AGREED")
    @EnumSource(value = ReportMetric.class, names = {"CSAT_SATISFIED_PCT", "CSAT_DETRACTOR_PCT",
            "SURVEY_RESPONSES", "SURVEY_ABSTENTIONS"})
    @DisplayName("A survey metric is available once the T02 contract is agreed, and says it is aggregated only")
    void describeAll_surveyMetricWithAgreedContract_isAvailableAndAggregatedOnly(ReportMetric metric) {
        // GIVEN
        Map<String, ContractStatus> contracts = Map.of("T02", ContractStatus.AGREED);

        // WHEN
        ReportMetricInfoDto info = byMetric(contracts).get(metric);

        // THEN
        assertEquals("T02", info.getSourceTeam());
        assertEquals(MetricAvailability.AVAILABLE, info.getAvailability());
        assertNotNull(info.getNote());
        assertTrue(info.getNote().contains("PAR-18"), "The note must warn about the PAR-18 minimum sample");
        assertTrue(info.getNote().contains("Without grouping, the total adds up only the courses that show"),
                "The note must say that an ungrouped total leaves out the courses that do not show their values");
    }

    @ParameterizedTest(name = "T02 contract {0}")
    @MethodSource("statusesThatDoNotAgree")
    @DisplayName("The survey metrics wait for the contract while the T02 contract is not agreed")
    void describeAll_surveyMetricsWithoutAgreedContract_awaitTheContract(ContractStatus status) {
        // GIVEN
        Map<String, ContractStatus> contracts = Map.of("T02", status);

        // WHEN
        Map<ReportMetric, ReportMetricInfoDto> catalog = byMetric(contracts);

        // THEN
        SURVEY_METRICS.forEach(metric -> assertEquals(MetricAvailability.AWAITING_CONTRACT,
                catalog.get(metric).getAvailability(), metric + " must wait for the T02 contract"));
    }

    @Test
    @DisplayName("Promotion and dropout follow the T02 contract: the final academic status comes from Courses")
    void describeAll_outcomeMetrics_followTheT02Contract() {
        // GIVEN: T02 is still in progress, then agreed
        Map<String, ContractStatus> inProgressContracts = Map.of("T02", ContractStatus.IN_PROGRESS);
        Map<String, ContractStatus> agreedContracts = Map.of("T02", ContractStatus.AGREED);

        // WHEN
        Map<ReportMetric, ReportMetricInfoDto> inProgress = byMetric(inProgressContracts);
        Map<ReportMetric, ReportMetricInfoDto> agreed = byMetric(agreedContracts);

        // THEN
        OUTCOME_METRICS.forEach(metric -> {
            assertEquals("T02", inProgress.get(metric).getSourceTeam());
            assertEquals(MetricAvailability.AWAITING_CONTRACT, inProgress.get(metric).getAvailability());
            assertEquals(MetricAvailability.AVAILABLE, agreed.get(metric).getAvailability());
            assertTrue(agreed.get(metric).getNote().contains("archived"),
                    "The note must say that only archived cohorts have data");
        });
    }

    @Test
    @DisplayName("Late submissions follow the T05 contract")
    void describeAll_lateSubmissions_followsTheT05Contract() {
        // GIVEN: T05 is pending, then agreed
        Map<String, ContractStatus> pendingContracts = Map.of("T05", ContractStatus.PENDING);
        Map<String, ContractStatus> agreedContracts = Map.of("T05", ContractStatus.AGREED);

        // WHEN
        Map<ReportMetric, ReportMetricInfoDto> pending = byMetric(pendingContracts);
        Map<ReportMetric, ReportMetricInfoDto> agreed = byMetric(agreedContracts);

        // THEN
        assertEquals("T05", pending.get(ReportMetric.LATE_SUBMISSIONS).getSourceTeam());
        assertEquals(MetricAvailability.AWAITING_CONTRACT, pending.get(ReportMetric.LATE_SUBMISSIONS).getAvailability());
        assertEquals(MetricAvailability.AVAILABLE, agreed.get(ReportMetric.LATE_SUBMISSIONS).getAvailability());
    }

    @Test
    @DisplayName("A theme without a contract row makes its metrics wait for the contract")
    void describeAll_themeWithoutContractRow_awaitsTheContract() {
        // GIVEN: the registry only knows T03
        Map<String, ContractStatus> contracts = Map.of("T03", ContractStatus.AGREED);

        // WHEN
        Map<ReportMetric, ReportMetricInfoDto> catalog = byMetric(contracts);

        // THEN
        assertEquals(MetricAvailability.AWAITING_CONTRACT, catalog.get(ReportMetric.LATE_SUBMISSIONS).getAvailability());
        assertEquals(MetricAvailability.AWAITING_CONTRACT, catalog.get(ReportMetric.CSAT_SATISFIED_PCT).getAvailability());
        assertEquals(MetricAvailability.AWAITING_CONTRACT, catalog.get(ReportMetric.PROMOTION_RATE).getAvailability());
    }

    @Test
    @DisplayName("A metric that is not available is never reported as available")
    void describeAll_noContractAgreed_onlyOurOwnMetricIsAvailable() {
        // GIVEN: no contract is agreed
        Map<String, ContractStatus> contracts = Map.of("T02", ContractStatus.REQUEST_READY,
                "T03", ContractStatus.PENDING, "T05", ContractStatus.PENDING, "T10", ContractStatus.IN_PROGRESS);

        // WHEN
        List<ReportMetric> available = ReportMetricCatalog.describeAll(contracts).stream()
                .filter(info -> info.getAvailability() == MetricAvailability.AVAILABLE)
                .map(ReportMetricInfoDto::getMetric)
                .toList();

        // THEN
        assertEquals(List.of(ReportMetric.RISK_DISTRIBUTION), available);
        assertFalse(available.contains(ReportMetric.CSAT_SATISFIED_PCT));
    }

    @Test
    @DisplayName("The contracts are required")
    void describeAll_nullContracts_isRejected() {
        // GIVEN
        Map<String, ContractStatus> contracts = null;

        // WHEN
        Executable describing = () -> ReportMetricCatalog.describeAll(contracts);

        // THEN
        assertThrows(NullPointerException.class, describing);
    }

    @Test
    @DisplayName("A metric awaiting its contract gets a note naming the source theme")
    void describeAll_awaitingContract_noteNamesTheSourceTeam() {
        // GIVEN: no contract is known
        Map<String, ContractStatus> contracts = Map.of();

        // WHEN
        ReportMetricInfoDto info = byMetric(contracts).get(ReportMetric.ACTIVE_STUDENTS);

        // THEN
        assertEquals(MetricAvailability.AWAITING_CONTRACT, info.getAvailability());
        assertNotNull(info.getNote());
        assertTrue(info.getNote().contains("T03"), "The waiting note must name the source theme");
    }

    @Test
    @DisplayName("Describing the catalog twice with the same contracts is stable")
    void describeAll_calledTwice_isStable() {
        // GIVEN
        Map<String, ContractStatus> contracts = Map.of("T03", ContractStatus.AGREED,
                "T02", ContractStatus.AGREED, "T10", ContractStatus.PENDING);

        // WHEN
        List<String> first = ReportMetricCatalog.describeAll(contracts).stream()
                .map(info -> info.getMetric() + ":" + info.getAvailability()).toList();
        List<String> second = ReportMetricCatalog.describeAll(contracts).stream()
                .map(info -> info.getMetric() + ":" + info.getAvailability()).toList();

        // THEN
        assertEquals(first, second);
    }
}
