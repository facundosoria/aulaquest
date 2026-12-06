package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.MetricAvailability;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetricInfoDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.contracts.ContractStatus;
import ar.edu.utn.frc.tup.p4.reporting.entities.contracts.SourceContract;
import ar.edu.utn.frc.tup.p4.reporting.repositories.contracts.SourceContractRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.transaction.annotation.Transactional;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

/**
 * The catalog service reads the state of the contracts at request time, so a
 * contract that gets agreed turns its metrics available without a deploy.
 */
@ExtendWith(MockitoExtension.class)
@Tag("unit")
class ReportMetricCatalogServiceImplTest {

    @Mock
    private SourceContractRepository sourceContractRepository;

    private ReportMetricCatalogServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new ReportMetricCatalogServiceImpl(sourceContractRepository);
    }

    private static SourceContract contract(String team, ContractStatus status) {
        SourceContract contract = new SourceContract();
        contract.setSourceTeam(team);
        contract.setContractStatus(status);
        return contract;
    }

    private static Map<ReportMetric, ReportMetricInfoDto> byMetric(List<ReportMetricInfoDto> catalog) {
        Map<ReportMetric, ReportMetricInfoDto> result = new EnumMap<>(ReportMetric.class);
        catalog.forEach(info -> result.put(info.getMetric(), info));
        return result;
    }

    @Test
    @DisplayName("The class reads the registry inside a read-only transaction")
    void transactional_serviceImpl_isReadOnly() {
        // GIVEN
        Class<ReportMetricCatalogServiceImpl> type = ReportMetricCatalogServiceImpl.class;

        // WHEN
        Transactional transactional = AnnotatedElementUtils.findMergedAnnotation(type, Transactional.class);

        // THEN
        assertNotNull(transactional);
        assertTrue(transactional.readOnly());
    }

    @Test
    @DisplayName("The catalog follows the state of each contract in the registry")
    void listMetrics_registryWithMixedContracts_buildsTheCatalogFromIt() {
        // GIVEN: T03 agreed, T02 only written, T10 in progress
        when(sourceContractRepository.findAllByOrderBySourceTeamAsc()).thenReturn(List.of(
                contract("T02", ContractStatus.REQUEST_READY),
                contract("T03", ContractStatus.AGREED),
                contract("T10", ContractStatus.IN_PROGRESS)));

        // WHEN
        Map<ReportMetric, ReportMetricInfoDto> catalog = byMetric(service.listMetrics());

        // THEN
        assertEquals(MetricAvailability.AVAILABLE, catalog.get(ReportMetric.APPROVAL_RATE).getAvailability());
        assertEquals(MetricAvailability.AWAITING_CONTRACT, catalog.get(ReportMetric.CSAT_SATISFIED_PCT).getAvailability());
        assertEquals(MetricAvailability.AWAITING_CONTRACT, catalog.get(ReportMetric.PROMOTION_RATE).getAvailability());
        assertFalse(catalog.containsKey(ReportMetric.AI_TUTOR_USAGE));
    }

    @Test
    @DisplayName("Every metric of the allow-list is listed, but the retired AI tutor usage")
    void listMetrics_anyRegistry_listsEveryMetricButTheRetiredOne() {
        // GIVEN: an empty registry
        when(sourceContractRepository.findAllByOrderBySourceTeamAsc()).thenReturn(List.of());

        // WHEN
        List<ReportMetricInfoDto> catalog = service.listMetrics();

        // THEN
        assertEquals(ReportMetric.values().length - 1, catalog.size());
    }

    @Test
    @DisplayName("When a contract gets agreed its metrics turn available on the next request")
    void listMetrics_contractAgreedBetweenRequests_changesTheAnswer() {
        // GIVEN: T02 is written first and agreed afterwards
        when(sourceContractRepository.findAllByOrderBySourceTeamAsc())
                .thenReturn(List.of(contract("T02", ContractStatus.REQUEST_READY)))
                .thenReturn(List.of(contract("T02", ContractStatus.AGREED)));

        // WHEN
        MetricAvailability before = byMetric(service.listMetrics()).get(ReportMetric.SURVEY_RESPONSES).getAvailability();
        MetricAvailability after = byMetric(service.listMetrics()).get(ReportMetric.SURVEY_RESPONSES).getAvailability();

        // THEN
        assertEquals(MetricAvailability.AWAITING_CONTRACT, before);
        assertEquals(MetricAvailability.AVAILABLE, after);
    }
}
