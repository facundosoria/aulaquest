package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** The run corroboration rule: identity by runId against the server observation (TML-003). */
class RunObservationCorrelationServiceTest {

    private static final String ATTEMPT = "11111111-1111-1111-1111-111111111111";

    private static final UUID SESSION = UUID.fromString("22222222-2222-2222-2222-222222222222");

    private final AssessmentEventReadRepository events = mock(AssessmentEventReadRepository.class);

    private final RunObservationCorrelationService service = new RunObservationCorrelationService(events);

    @Test
    void corroboratesEveryClientDeclarationOfAnObservedRun() {
        UUID started = UUID.randomUUID();
        UUID finished = UUID.randomUUID();
        UUID observed = UUID.randomUUID();
        when(events.findRunEvents(ATTEMPT)).thenReturn(List.of(
                new AssessmentEventReadRepository.RunEvent(started, SESSION, "CLIENT", "RUN_STARTED", "run-1"),
                new AssessmentEventReadRepository.RunEvent(finished, SESSION, "CLIENT", "RUN_FINISHED", "run-1"),
                new AssessmentEventReadRepository.RunEvent(observed, SESSION, "SERVER", "RUN_FINISHED", "run-1")));

        Map<UUID, CorroborationPort.Corroboration> matches = service.corroborationsFor(ATTEMPT);

        assertThat(matches).containsOnlyKeys(started, finished);
        assertThat(matches.get(finished).rule()).isEqualTo("RUN_OBSERVED_MATCH");
        assertThat(matches.get(finished).referenceEventIds()).containsExactly(observed);
    }

    @Test
    void anUnobservedRunStaysClientReported() {
        UUID finished = UUID.randomUUID();
        when(events.findRunEvents(ATTEMPT)).thenReturn(List.of(
                new AssessmentEventReadRepository.RunEvent(finished, SESSION, "CLIENT", "RUN_FINISHED", "run-1")));

        assertThat(service.corroborationsFor(ATTEMPT)).isEmpty();
    }

    @Test
    void anObservationOfAnotherSessionDoesNotMatch() {
        UUID finished = UUID.randomUUID();
        when(events.findRunEvents(ATTEMPT)).thenReturn(List.of(
                new AssessmentEventReadRepository.RunEvent(finished, SESSION, "CLIENT", "RUN_FINISHED", "run-1"),
                new AssessmentEventReadRepository.RunEvent(UUID.randomUUID(), UUID.randomUUID(), "SERVER",
                        "RUN_FINISHED", "run-1")));

        assertThat(service.corroborationsFor(ATTEMPT)).isEmpty();
    }

    @Test
    void aServerObservationWithoutAClientDeclarationMatchesNothing() {
        when(events.findRunEvents(ATTEMPT)).thenReturn(List.of(
                new AssessmentEventReadRepository.RunEvent(UUID.randomUUID(), SESSION, "SERVER",
                        "RUN_FINISHED", "run-1")));

        assertThat(service.corroborationsFor(ATTEMPT)).isEmpty();
    }
}
