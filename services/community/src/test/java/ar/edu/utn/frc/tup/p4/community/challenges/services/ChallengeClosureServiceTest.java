package ar.edu.utn.frc.tup.p4.community.challenges.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.challenges.repositories.ChallengeClosureJpaRepository;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.dedup.ProcessedEventRepository;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ChallengeClosureServiceTest {

    private static final UUID USER_ID = UUID.fromString("3fa85f64-5717-4562-b3fc-2c963f66afa6");
    private static final UUID CHALLENGE_ID = UUID.fromString("e5f6a7b8-8888-4c9d-8e0f-000000000070");
    private static final UUID COHORT_ID = UUID.fromString("7d2c5e1a-9b3f-4c8d-a1e2-3f4b5c6d7e8f");
    private static final UUID ORGANIZATION_ID = TestOrganizations.ORGANIZATION_ID;
    private static final UUID EVENT_ID = UUID.fromString("11111111-2222-3333-4444-555555555555");
    private static final String TOPIC = "challenges.events";
    private static final Instant CLOSED_AT = Instant.parse("2026-10-21T18:00:00Z");
    private static final String EVENT_TYPE = "CHALLENGE_COMPLETED";
    private static final ChallengeClosureCommand CLOSURE = new ChallengeClosureCommand(
            USER_ID, CHALLENGE_ID, COHORT_ID, ORGANIZATION_ID, CLOSED_AT, EVENT_TYPE);

    private ChallengeClosureJpaRepository repository;
    private ProcessedEventRepository dedupRepository;
    private ChallengeReleaseService releaseService;
    private ChallengeClosureService service;

    @BeforeEach
    void setUp() {
        repository = mock(ChallengeClosureJpaRepository.class);
        dedupRepository = mock(ProcessedEventRepository.class);
        releaseService = mock(ChallengeReleaseService.class);
        service = new ChallengeClosureService(repository, dedupRepository, releaseService);
    }

    @Test
    @DisplayName("processClosure procesa nuevo evento, deduplica e inserta cierre exitosamente")
    void processClosureProcessesNewEventSuccessfully() {
        when(dedupRepository.markProcessed(EVENT_ID, TOPIC, ORGANIZATION_ID)).thenReturn(true);
        when(repository.insertIfAbsent(USER_ID, CHALLENGE_ID, COHORT_ID, ORGANIZATION_ID,
                CLOSED_AT, EVENT_TYPE)).thenReturn(1);

        final boolean result = service.processClosure(EVENT_ID, TOPIC, CLOSURE);

        assertThat(result).isTrue();
        verify(dedupRepository).markProcessed(EVENT_ID, TOPIC, ORGANIZATION_ID);
        verify(repository).insertIfAbsent(USER_ID, CHALLENGE_ID, COHORT_ID, ORGANIZATION_ID,
                CLOSED_AT, EVENT_TYPE);
        verify(releaseService).invalidateEvaluation(COHORT_ID, CHALLENGE_ID);
    }

    @Test
    @DisplayName("processClosure ignora evento duplicado ya registrado en deduplicacion")
    void processClosureIgnoresDuplicateEventId() {
        when(dedupRepository.markProcessed(EVENT_ID, TOPIC, ORGANIZATION_ID)).thenReturn(false);

        final boolean result = service.processClosure(EVENT_ID, TOPIC, CLOSURE);

        assertThat(result).isFalse();
        verify(dedupRepository).markProcessed(EVENT_ID, TOPIC, ORGANIZATION_ID);
        verify(repository, never()).insertIfAbsent(USER_ID, CHALLENGE_ID, COHORT_ID, ORGANIZATION_ID,
                CLOSED_AT, EVENT_TYPE);
        verify(releaseService, never()).invalidateEvaluation(COHORT_ID, CHALLENGE_ID);
    }

    @Test
    @DisplayName("processClosure maneja tupla ya existente en base de datos ignorando conflicto")
    void processClosureHandlesExistingClosureTuple() {
        when(dedupRepository.markProcessed(EVENT_ID, TOPIC, ORGANIZATION_ID)).thenReturn(true);
        when(repository.insertIfAbsent(USER_ID, CHALLENGE_ID, COHORT_ID, ORGANIZATION_ID,
                CLOSED_AT, EVENT_TYPE)).thenReturn(0);

        final boolean result = service.processClosure(EVENT_ID, TOPIC, CLOSURE);

        assertThat(result).isTrue();
        verify(dedupRepository).markProcessed(EVENT_ID, TOPIC, ORGANIZATION_ID);
        verify(repository).insertIfAbsent(USER_ID, CHALLENGE_ID, COHORT_ID, ORGANIZATION_ID,
                CLOSED_AT, EVENT_TYPE);
        verify(releaseService).invalidateEvaluation(COHORT_ID, CHALLENGE_ID);
    }

    @Test
    @DisplayName("invalidates the release evaluation cache directly upon recording a closure")
    void invalidatesReleaseEvaluationDirectly() {
        when(dedupRepository.markProcessed(EVENT_ID, TOPIC, ORGANIZATION_ID)).thenReturn(true);
        when(repository.insertIfAbsent(USER_ID, CHALLENGE_ID, COHORT_ID, ORGANIZATION_ID,
                CLOSED_AT, EVENT_TYPE)).thenReturn(1);

        service.processClosure(EVENT_ID, TOPIC, CLOSURE);

        verify(releaseService).invalidateEvaluation(COHORT_ID, CHALLENGE_ID);
    }

    @Test
    @DisplayName("a duplicate event does not touch the release cache")
    void doesNotInvalidateOnADuplicateEvent() {
        when(dedupRepository.markProcessed(EVENT_ID, TOPIC, ORGANIZATION_ID)).thenReturn(false);

        service.processClosure(EVENT_ID, TOPIC, CLOSURE);

        verify(releaseService, never()).invalidateEvaluation(COHORT_ID, CHALLENGE_ID);
    }
}
