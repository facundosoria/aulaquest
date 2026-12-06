package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.time.Instant;

import org.junit.jupiter.api.Test;

import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.ConfidenceProjection;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** CON-500 and TML-003: the projection labels each fact and never alters the stored row. */
class ConfidenceProjectionServiceTest {

    private static final UUID CLIENT_EVENT = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID SERVER_EVENT = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID SESSION_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");

    private final CorroborationPort corroboration = mock(CorroborationPort.class);
    private final ConfidenceProjectionService service = new ConfidenceProjectionService(corroboration);

    @Test
    void presentsAServerObservedFactAsAttestedWithoutConsultingAnyRule() {
        ConfidenceProjection projection = service.project(fact(SERVER_EVENT, "SERVER", "ATTESTED"));

        assertThat(projection.label()).isEqualTo("ATTESTED");
        assertThat(projection.references()).isEmpty();
        assertThat(projection.explanation()).contains("Observed by the server");
        verifyNoInteractions(corroboration);
    }

    @Test
    void keepsAClientFactDeclaredWhenNoRuleMatches() {
        when(corroboration.corroborate(any())).thenReturn(Optional.empty());

        ConfidenceProjection projection = service.project(fact(CLIENT_EVENT, "CLIENT", "CLIENT_REPORTED"));

        assertThat(projection.label()).isEqualTo("CLIENT_REPORTED");
        assertThat(projection.references()).isEmpty();
        assertThat(projection.explanation()).contains("Declared by the client machine");
    }

    @Test
    void promotesAClientFactWhenAStubRuleMatchesWithAServerReference() {
        when(corroboration.corroborate(any())).thenReturn(Optional.of(
                new CorroborationPort.Corroboration("GIT_PUSH_MATCH", List.of(SERVER_EVENT))));

        ConfidenceProjection projection = service.project(fact(CLIENT_EVENT, "CLIENT", "CLIENT_REPORTED"));

        assertThat(projection.label()).isEqualTo("CORROBORATED");
        assertThat(projection.references()).containsExactly(SERVER_EVENT);
        assertThat(projection.explanation()).contains("GIT_PUSH_MATCH");
    }

    @Test
    void keepsARunMatchClientReportedBecauseBothPathsComeFromTheSameClient() {
        when(corroboration.corroborate(any())).thenReturn(Optional.of(
                new CorroborationPort.Corroboration("RUN_OBSERVED_MATCH", List.of(SERVER_EVENT))));

        ConfidenceProjection projection = service.project(fact(CLIENT_EVENT, "CLIENT", "CLIENT_REPORTED"));

        assertThat(projection.label()).isEqualTo("CLIENT_REPORTED");
        assertThat(projection.references()).isEmpty();
        assertThat(projection.explanation()).contains("runId").contains("not the execution")
                .contains("same client");
    }

    @Test
    void ignoresAMatchThatCarriesNoServerReference() {
        when(corroboration.corroborate(any())).thenReturn(Optional.of(
                new CorroborationPort.Corroboration("CLIENT_LABEL_ONLY", List.of())));

        ConfidenceProjection projection = service.project(fact(CLIENT_EVENT, "CLIENT", "CLIENT_REPORTED"));

        assertThat(projection.label()).isEqualTo("CLIENT_REPORTED");
        assertThat(projection.references()).isEmpty();
    }

    @Test
    void neverPromotesAnAttestedFact() {
        ConfidenceProjection projection = service.project(fact(SERVER_EVENT, "SERVER", "ATTESTED"));

        assertThat(projection.label()).isEqualTo("ATTESTED");
        verify(corroboration, never()).corroborate(any());
    }

    @Test
    void keepsAStoredLabelTheReadModelDoesNotDefine() {
        ConfidenceProjection projection = service.project(fact(CLIENT_EVENT, "CLIENT", "UNKNOWN_LABEL"));

        assertThat(projection.label()).isEqualTo("UNKNOWN_LABEL");
        assertThat(projection.explanation()).contains("no read-time projection");
    }

    @Test
    void countsTheProjectedLabelsWithTheThreeLabelsAlwaysPresent() {
        CorroborationPort.Corroboration match =
                new CorroborationPort.Corroboration("GIT_PUSH_MATCH", List.of(SERVER_EVENT));
        when(corroboration.corroborateAll(any())).thenReturn(Map.of(CLIENT_EVENT, match));

        Map<String, Integer> counts = service.countsByLabel(List.of(
                fact(CLIENT_EVENT, "CLIENT", "CLIENT_REPORTED"),
                fact(SERVER_EVENT, "SERVER", "ATTESTED")));

        assertThat(counts)
                .containsEntry("CORROBORATED", 1)
                .containsEntry("ATTESTED", 1)
                .containsEntry("CLIENT_REPORTED", 0);
    }

    @Test
    void neverModifiesTheStoredFactPassedToTheProjection() {
        CorroborationPort.EvidenceFact stored = fact(CLIENT_EVENT, "CLIENT", "CLIENT_REPORTED");
        CorroborationPort.EvidenceFact before = fact(CLIENT_EVENT, "CLIENT", "CLIENT_REPORTED");
        when(corroboration.corroborate(any())).thenReturn(Optional.of(
                new CorroborationPort.Corroboration("GIT_PUSH_MATCH", List.of(SERVER_EVENT))));

        ConfidenceProjection projection = service.project(stored);

        assertThat(projection.label()).isEqualTo("CORROBORATED");
        assertThat(stored).isEqualTo(before);
    }

    @Test
    void countsNeverInventConfidenceWithoutAMatch() {
        when(corroboration.corroborateAll(any())).thenReturn(Map.of());

        Map<String, Integer> counts = service.countsByLabel(List.of(
                fact(CLIENT_EVENT, "CLIENT", "CLIENT_REPORTED"),
                fact(SERVER_EVENT, "SERVER", "ATTESTED")));

        assertThat(counts)
                .containsOnly(
                        entry("ATTESTED", 1),
                        entry("CLIENT_REPORTED", 1),
                        entry("CORROBORATED", 0));
    }

    @Test
    void projectAllLooksUpCorroborationsOnceKeyedByEventId() {
        CorroborationPort.Corroboration match =
                new CorroborationPort.Corroboration("GIT_PUSH_MATCH", List.of(SERVER_EVENT));
        when(corroboration.corroborateAll(any())).thenReturn(Map.of(CLIENT_EVENT, match));

        Map<UUID, ConfidenceProjection> projections = service.projectAll(List.of(
                fact(CLIENT_EVENT, "CLIENT", "CLIENT_REPORTED"),
                fact(SERVER_EVENT, "SERVER", "ATTESTED")));

        assertThat(projections).containsOnlyKeys(CLIENT_EVENT, SERVER_EVENT);
        assertThat(projections.get(CLIENT_EVENT).label()).isEqualTo("CORROBORATED");
        assertThat(projections.get(CLIENT_EVENT).references()).containsExactly(SERVER_EVENT);
        assertThat(projections.get(SERVER_EVENT).label()).isEqualTo("ATTESTED");
        verify(corroboration, times(1)).corroborateAll(any());
        verify(corroboration, never()).corroborate(any());
    }

    @Test
    void projectAllNeverConsultsCorroborationForAttestedOnlyFacts() {
        Map<UUID, ConfidenceProjection> projections = service.projectAll(List.of(
                fact(SERVER_EVENT, "SERVER", "ATTESTED")));

        assertThat(projections.get(SERVER_EVENT).label()).isEqualTo("ATTESTED");
        verifyNoInteractions(corroboration);
    }

    @Test
    void countsByLabelNeverConsultsCorroborationForAttestedOnlyFacts() {
        Map<String, Integer> counts = service.countsByLabel(List.of(
                fact(SERVER_EVENT, "SERVER", "ATTESTED")));

        assertThat(counts).containsOnly(
                entry("ATTESTED", 1),
                entry("CLIENT_REPORTED", 0),
                entry("CORROBORATED", 0));
        verifyNoInteractions(corroboration);
    }

    private CorroborationPort.EvidenceFact fact(UUID eventId, String stream, String confidence) {
        return new CorroborationPort.EvidenceFact(eventId, "attempt-1", SESSION_ID,
                Instant.parse("2026-10-05T10:00:00Z"), stream, "HEARTBEAT", "AGENT", confidence);
    }
}
