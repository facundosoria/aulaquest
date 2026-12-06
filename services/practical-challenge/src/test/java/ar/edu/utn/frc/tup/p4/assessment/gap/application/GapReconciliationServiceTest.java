package ar.edu.utn.frc.tup.p4.assessment.gap.application;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentEventHasher;
import ar.edu.utn.frc.tup.p4.assessment.contract.ClientEventEnvelope;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.AssessmentGap;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.ChainLink;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.GapReconciliation;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.GapRepositoryPort;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.GapSourcePort;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.ReconciliationOutcome;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.SeqRange;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.SilenceInterval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Hash-continuity verdicts over late data for an unexplained sequence gap (ING-006). */
class GapReconciliationServiceTest {

    private static final Instant NOW = Instant.parse("2026-10-05T12:00:00Z");
    private static final UUID SESSION_ID = UUID.randomUUID();
    private static final UUID BATCH_ID = UUID.randomUUID();

    private final GapRepositoryPort gaps = mock(GapRepositoryPort.class);
    private final GapSourcePort source = mock(GapSourcePort.class);
    private final GapReconciliationService service = new GapReconciliationService(gaps, source,
            Clock.fixed(NOW, ZoneOffset.UTC));

    private AssessmentGap gap;
    private List<ClientEventEnvelope> fill;
    private ClientEventEnvelope before;
    private ClientEventEnvelope after;

    @BeforeEach
    void storedChainWithAGap() {
        gap = AssessmentGap.sequence(SESSION_ID, new SeqRange(21, 24), NOW.minusSeconds(60));
        before = EventChainFixture.event(SESSION_ID, 20, "1".repeat(64));
        fill = EventChainFixture.chain(SESSION_ID, 21, 24, before.hash());
        after = EventChainFixture.event(SESSION_ID, 25, fill.get(3).hash());
        when(gaps.findById(gap.id())).thenReturn(Optional.of(gap));
        when(gaps.findReconciliations(gap.id())).thenReturn(List.of());
        when(gaps.appendReconciliation(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(source.clientEventLink(SESSION_ID, 20)).thenReturn(Optional.of(link(before)));
        when(source.clientEventLink(SESSION_ID, 25)).thenReturn(Optional.of(link(after)));
    }

    @Test
    @DisplayName("Complete recovery: the whole range with an intact chain is RECOVERED")
    void completeIntactFillIsRecovered() {
        GapReconciliation result = service.reconcile(gap.id(), BATCH_ID, reversed(fill));

        assertThat(result.outcome()).isEqualTo(ReconciliationOutcome.RECOVERED);
        assertThat(result.recovered()).isEqualTo(new SeqRange(21, 24));
        assertThat(result.gapId()).isEqualTo(gap.id());
        assertThat(result.batchId()).isEqualTo(BATCH_ID);
        assertThat(result.recordedAt()).isEqualTo(NOW);
        verify(gaps).appendReconciliation(result);
        verify(gaps, never()).recordIfAbsent(any());
    }

    @Test
    @DisplayName("Partial recovery: an intact but incomplete fill is PARTIAL with the received span")
    void incompleteFillIsPartial() {
        GapReconciliation result = service.reconcile(gap.id(), BATCH_ID, fill.subList(0, 2));

        assertThat(result.outcome()).isEqualTo(ReconciliationOutcome.PARTIAL);
        assertThat(result.recovered()).isEqualTo(new SeqRange(21, 22));
    }

    @Test
    @DisplayName("A fill whose neighbours are unknown cannot be proven intact and stays PARTIAL")
    void unverifiableNeighboursArePartial() {
        when(source.clientEventLink(SESSION_ID, 25)).thenReturn(Optional.empty());

        assertThat(service.reconcile(gap.id(), BATCH_ID, fill).outcome()).isEqualTo(ReconciliationOutcome.PARTIAL);
    }

    @Test
    @DisplayName("A missing start of stream is anchored to the genesis hash")
    void leadingGapUsesTheGenesisHash() {
        AssessmentGap leading = AssessmentGap.sequence(SESSION_ID, new SeqRange(1, 2), NOW);
        List<ClientEventEnvelope> leadingFill = EventChainFixture.chain(SESSION_ID, 1, 2,
                AssessmentEventHasher.genesisHash());
        ClientEventEnvelope third = EventChainFixture.event(SESSION_ID, 3, leadingFill.get(1).hash());
        when(gaps.findById(leading.id())).thenReturn(Optional.of(leading));
        when(gaps.findReconciliations(leading.id())).thenReturn(List.of());
        when(source.clientEventLink(SESSION_ID, 3)).thenReturn(Optional.of(link(third)));

        assertThat(service.reconcile(leading.id(), BATCH_ID, leadingFill).outcome())
                .isEqualTo(ReconciliationOutcome.RECOVERED);
        verify(source, never()).clientEventLink(SESSION_ID, 0);
    }

    @Test
    @DisplayName("Altered data: a payload that does not match its hash is REJECTED_ALTERED")
    void alteredPayloadIsRejected() {
        List<ClientEventEnvelope> altered = new ArrayList<>(fill);
        altered.set(1, EventChainFixture.withAlteredPayload(fill.get(1)));

        GapReconciliation result = service.reconcile(gap.id(), BATCH_ID, altered);

        assertThat(result.outcome()).isEqualTo(ReconciliationOutcome.REJECTED_ALTERED);
        assertThat(result.recovered()).isNull();
    }

    @Test
    @DisplayName("Altered data: a fill that does not link to the event before the gap is REJECTED_ALTERED")
    void brokenLinkToThePreviousEventIsRejected() {
        List<ClientEventEnvelope> foreign = EventChainFixture.chain(SESSION_ID, 21, 24, "2".repeat(64));

        assertThat(service.reconcile(gap.id(), BATCH_ID, foreign).outcome())
                .isEqualTo(ReconciliationOutcome.REJECTED_ALTERED);
    }

    @Test
    @DisplayName("Altered data: a fill the event after the gap does not link to is REJECTED_ALTERED")
    void brokenLinkToTheNextEventIsRejected() {
        when(source.clientEventLink(SESSION_ID, 25)).thenReturn(Optional.of(new ChainLink("3".repeat(64),
                after.hash())));

        assertThat(service.reconcile(gap.id(), BATCH_ID, fill).outcome())
                .isEqualTo(ReconciliationOutcome.REJECTED_ALTERED);
    }

    @Test
    @DisplayName("Altered data: consecutive late events that do not link are REJECTED_ALTERED")
    void brokenInternalLinkIsRejected() {
        List<ClientEventEnvelope> broken = new ArrayList<>(fill.subList(0, 2));
        broken.add(EventChainFixture.event(SESSION_ID, 23, "4".repeat(64)));

        assertThat(service.reconcile(gap.id(), BATCH_ID, broken).outcome())
                .isEqualTo(ReconciliationOutcome.REJECTED_ALTERED);
    }

    @Test
    @DisplayName("Altered data: a repeated seq is REJECTED_ALTERED")
    void repeatedSeqIsRejected() {
        List<ClientEventEnvelope> repeated = List.of(fill.get(0), fill.get(0));

        assertThat(service.reconcile(gap.id(), BATCH_ID, repeated).outcome())
                .isEqualTo(ReconciliationOutcome.REJECTED_ALTERED);
    }

    @Test
    @DisplayName("Re-sending the same batch returns the stored reconciliation without appending")
    void sameBatchIsIdempotent() {
        GapReconciliation stored = GapReconciliation.of(gap.id(), BATCH_ID, ReconciliationOutcome.PARTIAL,
                new SeqRange(21, 22), NOW.minusSeconds(5));
        when(gaps.findReconciliations(gap.id())).thenReturn(List.of(stored));

        assertThat(service.reconcile(gap.id(), BATCH_ID, fill)).isEqualTo(stored);
        verify(gaps, never()).appendReconciliation(any());
    }

    @Test
    @DisplayName("A gap already reconciled accepts no further fills")
    void reconciledGapRejectsNewFills() {
        when(gaps.findReconciliations(gap.id())).thenReturn(List.of(GapReconciliation.of(gap.id(),
                UUID.randomUUID(), ReconciliationOutcome.RECOVERED, new SeqRange(21, 24), NOW)));

        assertThatThrownBy(() -> service.reconcile(gap.id(), BATCH_ID, fill))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("Unknown gaps, heartbeat gaps, empty fills and foreign events are invalid requests")
    void invalidRequestsAreRejected() {
        AssessmentGap heartbeat = AssessmentGap.heartbeat(SESSION_ID, new SilenceInterval(NOW, NOW), NOW);
        when(gaps.findById(heartbeat.id())).thenReturn(Optional.of(heartbeat));
        List<ClientEventEnvelope> outOfRange = List.of(after);
        List<ClientEventEnvelope> otherSession = EventChainFixture.chain(UUID.randomUUID(), 21, 21, before.hash());

        assertThatThrownBy(() -> service.reconcile(UUID.randomUUID(), BATCH_ID, fill))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.reconcile(heartbeat.id(), BATCH_ID, fill))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.reconcile(gap.id(), BATCH_ID, List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.reconcile(gap.id(), BATCH_ID, outOfRange))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.reconcile(gap.id(), BATCH_ID, otherSession))
                .isInstanceOf(IllegalArgumentException.class);
        verify(gaps, never()).appendReconciliation(any());
    }

    private static ChainLink link(ClientEventEnvelope event) {
        return new ChainLink(event.prevHash(), event.hash());
    }

    private static List<ClientEventEnvelope> reversed(List<ClientEventEnvelope> events) {
        List<ClientEventEnvelope> copy = new ArrayList<>(events);
        Collections.reverse(copy);
        return copy;
    }
}
