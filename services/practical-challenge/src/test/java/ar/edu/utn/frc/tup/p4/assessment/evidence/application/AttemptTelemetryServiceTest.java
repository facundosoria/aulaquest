package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception.TelemetryQueryException;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.EvidenceProperties;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.TelemetryProperties;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.TelemetryReadRepository;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.TelemetryReadRepository.Aggregate;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.TelemetryReadRepository.Batch;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.TelemetryReadRepository.Period;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.TelemetryReadRepository.Session;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.TelemetryReadRepository.Transition;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.transaction.CannotCreateTransactionException;
import tools.jackson.databind.json.JsonMapper;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import static ar.edu.utn.frc.tup.p4.assessment.evidence.TelemetryFixtures.ATTEMPT;
import static ar.edu.utn.frc.tup.p4.assessment.evidence.TelemetryFixtures.START;
import static ar.edu.utn.frc.tup.p4.assessment.evidence.TelemetryFixtures.limits;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AttemptTelemetryServiceTest {
    private final TelemetryReadRepository repository = mock(TelemetryReadRepository.class);
    private final AssessmentProperties assessment = mock(AssessmentProperties.class);
    private final AssessmentProperties.Session settings = mock(AssessmentProperties.Session.class);
    private final EvidenceProperties evidence = mock(EvidenceProperties.class);
    private final EvidenceProperties.SignalThresholds thresholds = mock(EvidenceProperties.SignalThresholds.class);

    @BeforeEach
    void snapshotFixture() {
        when(repository.inSnapshot(any())).thenAnswer(invocation -> ((Supplier<?>) invocation.getArgument(0)).get());
        when(repository.snapshotAt()).thenReturn(START.plusSeconds(100));
        when(repository.period(ATTEMPT)).thenReturn(new Period(START, null, null));
        when(assessment.session()).thenReturn(settings);
        when(settings.flushGrace()).thenReturn(Duration.ofMinutes(10));
        when(evidence.thresholds()).thenReturn(thresholds);
        when(thresholds.clockSkewMs()).thenReturn(5000L);
    }

    @Test
    void emptyIntersectionSkipsHistoryButReportsTrueSnapshotAndLateDataPolicy() {
        var result = service(limits()).read(ATTEMPT, START.plusSeconds(200).toString(), START.plusSeconds(300).toString(), null);
        assertThat(result.appliedRange().empty()).isTrue();
        assertThat(result.series()).isEmpty();
        assertThat(result.snapshotAt()).isEqualTo(START.plusSeconds(100));
        assertThat(result.mayReceiveLateEvents()).isTrue();
        verify(repository, never()).batches(any());
        verify(repository, never()).sessions(any());
    }

    @Test
    void completeReadHasObservedSpansBatchesMutableTutorAndNoSummaryReimplementation() {
        UUID session = UUID.randomUUID();
        when(repository.sessions(ATTEMPT)).thenReturn(List.of(new Session(session, START, null, "ACTIVE", "ONLINE")));
        when(repository.transitions(ATTEMPT)).thenReturn(List.of(new Transition(session, UUID.randomUUID(), START,
                1, "SESSION_STARTED", "SERVER", "SESSION_SERVICE", null, null, false, "UNDETERMINED", null, "ATTESTED")));
        when(repository.batches(ATTEMPT)).thenReturn(List.of(new Batch(session, UUID.randomUUID(), START, -6000, 1, 1)));
        when(repository.events(eq(ATTEMPT), any(), anyInt())).thenReturn(List.of(
                new Aggregate(START, "FILE_CHANGED", "CLIENT", "AGENT", null, 3)));
        when(repository.tutor(eq(ATTEMPT), any(), anyInt())).thenReturn(List.of(
                new Aggregate(START, "TUTOR_INTERACTION", "STORE", "TUTOR", "PENDING", 1)));
        var result = service(limits()).read(ATTEMPT, null, null, null);
        assertThat(result.series()).hasSize(5);
        assertThat(result.spans()).hasSize(2);
        assertThat(result.clockEpisodes()).hasSize(1);
        assertThat(result.lanes()).allMatch(lane -> !lane.historyComplete());
        assertThat(JsonMapper.builder().build().writeValueAsString(result)).doesNotContain("\"payload\"", "question", "response_message");
    }

    @Test
    void invalidQueriesNeverOpenTheDatabaseSnapshot() {
        assertThatThrownBy(() -> service(limits()).read(ATTEMPT, "bad", null, null))
                .isInstanceOf(TelemetryQueryException.class);
        assertThatThrownBy(() -> service(limits()).read(ATTEMPT, null, null, 7))
                .isInstanceOf(TelemetryQueryException.class);
        verifyNoInteractions(repository);
    }

    @Test
    void boundsSeriesSpansMarkersAndSerializedBytesWithoutTruncation() {
        List<Aggregate> tooMany = new ArrayList<>();
        for (int index = 0; index < 65; index++) {
            tooMany.add(new Aggregate(START, "TYPE_" + index, "CLIENT", "AGENT", null, 1));
        }
        when(repository.events(eq(ATTEMPT), any(), anyInt())).thenReturn(tooMany);
        assertBudget(service(limits()));
        when(repository.events(eq(ATTEMPT), any(), anyInt())).thenReturn(List.of());
        UUID session = UUID.randomUUID();
        when(repository.sessions(ATTEMPT)).thenReturn(List.of(new Session(session, START, null, "ACTIVE", "ONLINE")));
        var lowSpans = new TelemetryProperties(64, 50, 1, 1000, 1048576, 20000, 6000, 2, 8, 2, 5, Duration.ofMinutes(2));
        assertBudget(service(lowSpans));
        when(repository.transitions(ATTEMPT)).thenReturn(List.of(
                new Transition(session, UUID.randomUUID(), START, 1, "RUN_STARTED", "CLIENT", "RUNNER", null, null,
                        false, "UNDETERMINED", null, "CLIENT_REPORTED"),
                new Transition(session, UUID.randomUUID(), START.plusSeconds(1), 2, "RUN_FINISHED", "CLIENT", "RUNNER", null, null,
                        false, "UNDETERMINED", null, "CLIENT_REPORTED")));
        var lowMarkers = new TelemetryProperties(64, 50, 2000, 1, 1048576, 20000, 6000, 2, 8, 2, 5, Duration.ofMinutes(2));
        assertBudget(service(lowMarkers));
        when(repository.transitions(ATTEMPT)).thenReturn(List.of());
        var lowBytes = new TelemetryProperties(64, 50, 2000, 1000, 100, 20000, 6000, 2, 8, 2, 5, Duration.ofMinutes(2));
        assertBudget(service(lowBytes));
    }

    @Test
    void queryTimeoutAndTransactionFailureBecomeSanitizedRetryableErrors() {
        when(repository.snapshotAt()).thenThrow(new QueryTimeoutException("SQL secrets must not escape"));
        assertThatThrownBy(() -> service(limits()).read(ATTEMPT, null, null, null))
                .isInstanceOf(TelemetryQueryException.class).hasMessage("UNAVAILABLE");
        doThrow(new CannotCreateTransactionException("connection secret")).when(repository).inSnapshot(any());
        assertThatThrownBy(() -> service(limits()).read(ATTEMPT, null, null, null))
                .isInstanceOf(TelemetryQueryException.class).hasMessage("UNAVAILABLE");
    }

    private AttemptTelemetryService service(TelemetryProperties properties) {
        return new AttemptTelemetryService(repository, properties, evidence, assessment, JsonMapper.builder().build(),
                Clock.fixed(START.plusSeconds(101), ZoneOffset.UTC));
    }

    private void assertBudget(AttemptTelemetryService service) {
        assertThatThrownBy(() -> service.read(ATTEMPT, null, null, null)).isInstanceOf(TelemetryQueryException.class)
                .hasMessage("BUDGET_EXCEEDED");
    }
}
