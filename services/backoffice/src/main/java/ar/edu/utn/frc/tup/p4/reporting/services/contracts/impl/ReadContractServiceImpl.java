package ar.edu.utn.frc.tup.p4.reporting.services.contracts.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.SourceIngestionStatsDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.contracts.FreshnessStatus;
import ar.edu.utn.frc.tup.p4.reporting.dtos.contracts.ReadContractResponseDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.contracts.ContractMechanism;
import ar.edu.utn.frc.tup.p4.reporting.entities.contracts.SourceContract;
import ar.edu.utn.frc.tup.p4.reporting.repositories.contracts.SourceContractRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.IngestionStatsQuery;
import ar.edu.utn.frc.tup.p4.reporting.services.contracts.ReadContractService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Joins the read contracts registry with the ingestion stats of S7 (S8, HT01).
 * The registry drives the list: stats of a theme without a contract are left out.
 */
@Service
@RequiredArgsConstructor
public class ReadContractServiceImpl implements ReadContractService {

    /** Separator of the stored event types. */
    private static final String EVENT_TYPES_SEPARATOR = ",";

    /** Registry of the read contracts. */
    private final SourceContractRepository sourceContractRepository;

    /** Ingestion counters and freshness per theme (S7). */
    private final IngestionStatsQuery ingestionStatsQuery;

    // Deliberately not @Transactional: IngestionStatsQuery reads PAR-23 and a
    // missing parameter throws inside its own transaction, which would mark an
    // enclosing one rollback-only and turn the fallback to 15 into a 500.
    /**
     * Every registered contract with its live ingestion state, sorted by team.
     *
     * @return one entry per registered theme, empty when the registry holds none
     */
    @Override
    public List<ReadContractResponseDto> findAll() {
        List<SourceContract> contracts = sourceContractRepository.findAllByOrderBySourceTeamAsc();
        if (contracts.isEmpty()) {
            return List.of();
        }
        Map<String, SourceIngestionStatsDto> statsByTeam = ingestionStatsQuery.findAllSourceStats().stream()
                .collect(Collectors.toMap(SourceIngestionStatsDto::getSourceTeam, Function.identity(),
                        (first, second) -> first));
        return contracts.stream()
                .map(contract -> toResponse(contract, statsByTeam.get(contract.getSourceTeam())))
                .toList();
    }

    /**
     * Builds the card of one theme.
     *
     * @param contract the registered contract
     * @param stats the theme's ingestion stats, or null when it has no ingestion row
     * @return the card
     */
    static ReadContractResponseDto toResponse(SourceContract contract, SourceIngestionStatsDto stats) {
        ReadContractResponseDto.ReadContractResponseDtoBuilder builder = ReadContractResponseDto.builder()
                .sourceTeam(contract.getSourceTeam())
                .sourceName(contract.getSourceName())
                .topic(contract.getTopic())
                .mechanism(contract.getMechanism())
                .eventTypes(splitEventTypes(contract.getEventTypes()))
                .contractStatus(contract.getContractStatus())
                .contractVersion(contract.getContractVersion())
                .freshness(freshnessOf(contract.getMechanism(), stats));
        if (stats != null) {
            builder.lastEventAt(stats.getLastEventAt())
                    .eventsProcessed(stats.getEventsProcessed())
                    .duplicatesDiscarded(stats.getDuplicatesDiscarded())
                    .deadLettered(stats.getDeadLettered())
                    .minutesSinceLastEvent(stats.getMinutesSinceLastEvent())
                    .thresholdMinutes(stats.getThresholdMinutes());
        }
        return builder.build();
    }

    // S7 marks a theme that never published as stale; the card tells the two
    // cases apart so the admin sees "no events yet" instead of "out of date".
    // Freshness is measured on ingested events: a theme without events (NONE, or
    // REST only, like T04 since V171) never gets one, so it does not apply.
    /**
     * Freshness badge of a theme.
     *
     * @param mechanism how the theme delivers its data
     * @param stats the theme's ingestion stats, or null when it has no ingestion row
     * @return the badge
     */
    static FreshnessStatus freshnessOf(ContractMechanism mechanism, SourceIngestionStatsDto stats) {
        if (mechanism == ContractMechanism.NONE || mechanism == ContractMechanism.REST) {
            return FreshnessStatus.NOT_APPLICABLE;
        }
        if (stats == null || stats.getLastEventAt() == null) {
            return FreshnessStatus.NO_EVENTS;
        }
        return stats.isStale() ? FreshnessStatus.STALE : FreshnessStatus.FRESH;
    }

    /**
     * Splits the stored event types.
     *
     * @param eventTypes comma separated event types, may be null or blank
     * @return the trimmed event types, empty when none is stored
     */
    static List<String> splitEventTypes(String eventTypes) {
        if (eventTypes == null || eventTypes.isBlank()) {
            return List.of();
        }
        return Arrays.stream(eventTypes.split(EVENT_TYPES_SEPARATOR))
                .map(String::trim)
                .filter(type -> !type.isEmpty())
                .toList();
    }
}
