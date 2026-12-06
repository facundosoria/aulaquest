package ar.edu.utn.frc.tup.p4.reporting.services.contracts.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.SourceIngestionStatsDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.contracts.ReadContractResponseDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.contracts.ContractMechanism;
import ar.edu.utn.frc.tup.p4.reporting.entities.contracts.ContractStatus;
import ar.edu.utn.frc.tup.p4.reporting.dtos.contracts.FreshnessStatus;
import ar.edu.utn.frc.tup.p4.reporting.entities.contracts.SourceContract;
import ar.edu.utn.frc.tup.p4.reporting.repositories.contracts.SourceContractRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.IngestionStatsQuery;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
class ReadContractServiceImplTest {

    private static final OffsetDateTime LAST_EVENT_AT = OffsetDateTime.of(2026, 9, 27, 12, 0, 0, 0, ZoneOffset.UTC);
    private static final int THRESHOLD = 15;

    @Mock
    private SourceContractRepository sourceContractRepository;

    @Mock
    private IngestionStatsQuery ingestionStatsQuery;

    private ReadContractServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new ReadContractServiceImpl(sourceContractRepository, ingestionStatsQuery);
    }

    private static SourceContract contract(String team, ContractMechanism mechanism, String eventTypes) {
        SourceContract contract = new SourceContract();
        contract.setSourceTeam(team);
        contract.setSourceName("Theme " + team);
        contract.setTopic(mechanism == ContractMechanism.NONE ? null : "topic." + team.toLowerCase());
        contract.setMechanism(mechanism);
        contract.setEventTypes(eventTypes);
        contract.setContractStatus(ContractStatus.AGREED);
        contract.setContractVersion("v1");
        return contract;
    }

    private static SourceIngestionStatsDto stats(String team, boolean stale, long minutesSinceLastEvent) {
        return SourceIngestionStatsDto.builder()
                .sourceTeam(team)
                .lastEventAt(LAST_EVENT_AT)
                .eventsProcessed(10)
                .duplicatesDiscarded(2)
                .deadLettered(1)
                .stale(stale)
                .minutesSinceLastEvent(minutesSinceLastEvent)
                .thresholdMinutes(THRESHOLD)
                .build();
    }

    @Test
    @DisplayName("An empty registry returns an empty list without reading the ingestion stats")
    void findAll_emptyRegistry_returnsEmptyList() {
        // GIVEN
        when(sourceContractRepository.findAllByOrderBySourceTeamAsc()).thenReturn(List.of());

        // WHEN
        List<ReadContractResponseDto> contracts = service.findAll();

        // THEN
        assertTrue(contracts.isEmpty());
        verifyNoInteractions(ingestionStatsQuery);
    }

    @Test
    @DisplayName("A theme with recent events carries its counters and is FRESH")
    void findAll_themeWithRecentEvents_isFreshWithCounters() {
        // GIVEN
        when(sourceContractRepository.findAllByOrderBySourceTeamAsc())
                .thenReturn(List.of(contract("T03", ContractMechanism.KAFKA, "CHALLENGE_COMPLETED")));
        when(ingestionStatsQuery.findAllSourceStats()).thenReturn(List.of(stats("T03", false, 3)));

        // WHEN
        ReadContractResponseDto contract = service.findAll().get(0);

        // THEN
        assertEquals("T03", contract.getSourceTeam());
        assertEquals("topic.t03", contract.getTopic());
        assertEquals(ContractMechanism.KAFKA, contract.getMechanism());
        assertEquals(ContractStatus.AGREED, contract.getContractStatus());
        assertEquals("v1", contract.getContractVersion());
        assertEquals(FreshnessStatus.FRESH, contract.getFreshness());
        assertEquals(LAST_EVENT_AT, contract.getLastEventAt());
        assertEquals(10, contract.getEventsProcessed());
        assertEquals(2, contract.getDuplicatesDiscarded());
        assertEquals(1, contract.getDeadLettered());
        assertEquals(3L, contract.getMinutesSinceLastEvent());
        assertEquals(THRESHOLD, contract.getThresholdMinutes());
    }

    @Test
    @DisplayName("A theme whose last event is older than PAR-23 is STALE")
    void findAll_themeOverThreshold_isStale() {
        // GIVEN
        when(sourceContractRepository.findAllByOrderBySourceTeamAsc())
                .thenReturn(List.of(contract("T02", ContractMechanism.KAFKA, "ROSTER_UPDATED")));
        when(ingestionStatsQuery.findAllSourceStats()).thenReturn(List.of(stats("T02", true, 16)));

        // WHEN
        ReadContractResponseDto contract = service.findAll().get(0);

        // THEN
        assertEquals(FreshnessStatus.STALE, contract.getFreshness());
        assertEquals(16L, contract.getMinutesSinceLastEvent());
    }

    @Test
    @DisplayName("A theme with no ingestion row is NO_EVENTS with zero counters")
    void findAll_themeWithoutStats_isNoEventsWithZeroCounters() {
        // GIVEN
        when(sourceContractRepository.findAllByOrderBySourceTeamAsc())
                .thenReturn(List.of(contract("T10", ContractMechanism.KAFKA, "")));
        when(ingestionStatsQuery.findAllSourceStats()).thenReturn(List.of());

        // WHEN
        ReadContractResponseDto contract = service.findAll().get(0);

        // THEN
        assertEquals(FreshnessStatus.NO_EVENTS, contract.getFreshness());
        assertNull(contract.getLastEventAt());
        assertNull(contract.getMinutesSinceLastEvent());
        assertNull(contract.getThresholdMinutes());
        assertEquals(0, contract.getEventsProcessed());
        assertEquals(0, contract.getDuplicatesDiscarded());
        assertEquals(0, contract.getDeadLettered());
    }

    @Test
    @DisplayName("A theme with a counter row but no event yet is NO_EVENTS, not STALE")
    void findAll_themeWithCounterButNoEvent_isNoEvents() {
        // GIVEN
        SourceIngestionStatsDto neverPublished = SourceIngestionStatsDto.builder()
                .sourceTeam("T03").stale(true).thresholdMinutes(THRESHOLD).build();
        when(sourceContractRepository.findAllByOrderBySourceTeamAsc())
                .thenReturn(List.of(contract("T03", ContractMechanism.KAFKA, "CHALLENGE_COMPLETED")));
        when(ingestionStatsQuery.findAllSourceStats()).thenReturn(List.of(neverPublished));

        // WHEN
        ReadContractResponseDto contract = service.findAll().get(0);

        // THEN
        assertEquals(FreshnessStatus.NO_EVENTS, contract.getFreshness());
        assertEquals(THRESHOLD, contract.getThresholdMinutes());
    }

    @Test
    @DisplayName("A theme without a data mechanism is NOT_APPLICABLE even with no events")
    void findAll_themeWithoutMechanism_isNotApplicable() {
        // GIVEN
        when(sourceContractRepository.findAllByOrderBySourceTeamAsc())
                .thenReturn(List.of(contract("T04", ContractMechanism.NONE, null)));
        when(ingestionStatsQuery.findAllSourceStats()).thenReturn(List.of());

        // WHEN
        ReadContractResponseDto contract = service.findAll().get(0);

        // THEN
        assertEquals(FreshnessStatus.NOT_APPLICABLE, contract.getFreshness());
        assertNull(contract.getTopic());
        assertTrue(contract.getEventTypes().isEmpty());
    }

    @Test
    @DisplayName("A REST only theme publishes no event, so it is NOT_APPLICABLE instead of NO_EVENTS")
    void findAll_restOnlyThemeWithoutEvents_isNotApplicable() {
        // GIVEN
        when(sourceContractRepository.findAllByOrderBySourceTeamAsc())
                .thenReturn(List.of(contract("T04", ContractMechanism.REST, null)));
        when(ingestionStatsQuery.findAllSourceStats()).thenReturn(List.of());

        // WHEN
        ReadContractResponseDto contract = service.findAll().get(0);

        // THEN
        assertEquals(FreshnessStatus.NOT_APPLICABLE, contract.getFreshness());
        assertEquals(ContractMechanism.REST, contract.getMechanism());
        assertTrue(contract.getEventTypes().isEmpty());
    }

    @Test
    @DisplayName("The stored event types are returned as a trimmed list")
    void findAll_commaSeparatedEventTypes_returnsTrimmedList() {
        // GIVEN
        when(sourceContractRepository.findAllByOrderBySourceTeamAsc())
                .thenReturn(List.of(contract("T02", ContractMechanism.KAFKA, "ROSTER_UPDATED, SURVEY_SUBMITTED")));
        when(ingestionStatsQuery.findAllSourceStats()).thenReturn(List.of());

        // WHEN
        ReadContractResponseDto contract = service.findAll().get(0);

        // THEN
        assertEquals(List.of("ROSTER_UPDATED", "SURVEY_SUBMITTED"), contract.getEventTypes());
    }

    @Test
    @DisplayName("A theme without data mechanism stays NOT_APPLICABLE even if it has an ingestion row")
    void findAll_themeWithoutMechanismButWithStats_staysNotApplicableAndShowsCounters() {
        // GIVEN
        when(sourceContractRepository.findAllByOrderBySourceTeamAsc())
                .thenReturn(List.of(contract("T04", ContractMechanism.NONE, null)));
        when(ingestionStatsQuery.findAllSourceStats()).thenReturn(List.of(stats("T04", true, 90)));

        // WHEN
        ReadContractResponseDto contract = service.findAll().get(0);

        // THEN
        assertEquals(FreshnessStatus.NOT_APPLICABLE, contract.getFreshness());
        assertEquals(10, contract.getEventsProcessed());
    }

    @Test
    @DisplayName("A stale theme keeps STALE even when the stats flag it with no minutes yet computed")
    void findAll_staleThemeWithLastEvent_isStale() {
        // GIVEN
        SourceIngestionStatsDto staleStats = SourceIngestionStatsDto.builder()
                .sourceTeam("T08").lastEventAt(LAST_EVENT_AT).stale(true).thresholdMinutes(THRESHOLD).build();
        when(sourceContractRepository.findAllByOrderBySourceTeamAsc())
                .thenReturn(List.of(contract("T08", ContractMechanism.KAFKA_REST, null)));
        when(ingestionStatsQuery.findAllSourceStats()).thenReturn(List.of(staleStats));

        // WHEN
        ReadContractResponseDto contract = service.findAll().get(0);

        // THEN
        assertEquals(FreshnessStatus.STALE, contract.getFreshness());
        assertNull(contract.getMinutesSinceLastEvent());
    }

    @Test
    @DisplayName("Duplicated stats of the same theme do not break the join: the first one wins")
    void findAll_duplicatedStatsForTheme_keepsTheFirst() {
        // GIVEN
        when(sourceContractRepository.findAllByOrderBySourceTeamAsc())
                .thenReturn(List.of(contract("T03", ContractMechanism.KAFKA, "CHALLENGE_COMPLETED")));
        when(ingestionStatsQuery.findAllSourceStats())
                .thenReturn(List.of(stats("T03", false, 2), stats("T03", true, 40)));

        // WHEN
        ReadContractResponseDto contract = service.findAll().get(0);

        // THEN
        assertEquals(FreshnessStatus.FRESH, contract.getFreshness());
        assertEquals(2L, contract.getMinutesSinceLastEvent());
    }

    @Test
    @DisplayName("Blank segments of the stored event types are dropped")
    void findAll_eventTypesWithBlankSegments_dropsThem() {
        // GIVEN
        when(sourceContractRepository.findAllByOrderBySourceTeamAsc())
                .thenReturn(List.of(contract("T02", ContractMechanism.KAFKA, ",ROSTER_UPDATED,, ,SURVEY_SUBMITTED,")));
        when(ingestionStatsQuery.findAllSourceStats()).thenReturn(List.of());

        // WHEN
        ReadContractResponseDto contract = service.findAll().get(0);

        // THEN
        assertEquals(List.of("ROSTER_UPDATED", "SURVEY_SUBMITTED"), contract.getEventTypes());
    }

    @Test
    @DisplayName("Blank stored event types become an empty list, never null")
    void findAll_blankEventTypes_returnsEmptyList() {
        // GIVEN
        when(sourceContractRepository.findAllByOrderBySourceTeamAsc())
                .thenReturn(List.of(contract("T05", ContractMechanism.KAFKA, "   ")));
        when(ingestionStatsQuery.findAllSourceStats()).thenReturn(List.of());

        // WHEN
        ReadContractResponseDto contract = service.findAll().get(0);

        // THEN
        assertTrue(contract.getEventTypes().isEmpty());
    }

    @Test
    @DisplayName("The registry drives the list: stats of an unregistered theme are ignored and order is kept")
    void findAll_statsOfUnregisteredTheme_areIgnoredAndRegistryOrderIsKept() {
        // GIVEN
        when(sourceContractRepository.findAllByOrderBySourceTeamAsc()).thenReturn(List.of(
                contract("T02", ContractMechanism.KAFKA, "ROSTER_UPDATED"),
                contract("T03", ContractMechanism.KAFKA, "CHALLENGE_COMPLETED")));
        when(ingestionStatsQuery.findAllSourceStats()).thenReturn(List.of(
                stats("T99", false, 1), stats("T03", false, 2)));

        // WHEN
        List<ReadContractResponseDto> contracts = service.findAll();

        // THEN
        assertEquals(List.of("T02", "T03"), contracts.stream().map(ReadContractResponseDto::getSourceTeam).toList());
        assertEquals(FreshnessStatus.NO_EVENTS, contracts.get(0).getFreshness());
        assertEquals(FreshnessStatus.FRESH, contracts.get(1).getFreshness());
    }
}
