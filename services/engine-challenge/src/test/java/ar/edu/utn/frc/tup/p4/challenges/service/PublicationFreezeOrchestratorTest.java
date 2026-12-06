package ar.edu.utn.frc.tup.p4.challenges.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.challenges.integration.PracticalFreezePort;
import ar.edu.utn.frc.tup.p4.challenges.integration.UnavailablePracticalFreezePort;
import ar.edu.utn.frc.tup.p4.challenges.model.FreezeAnswer;
import ar.edu.utn.frc.tup.p4.challenges.model.PracticalIdentity;
import ar.edu.utn.frc.tup.p4.challenges.model.PublicationJournal;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.PublicationRevisionStatus;
import ar.edu.utn.frc.tup.p4.shared.error.PublicationFreezeConflictException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Three-phase freeze: the peer is called outside any transaction and nothing fakes a confirmation. */
@SuppressWarnings("PMD.CommentSize")
class PublicationFreezeOrchestratorTest {

    private static final UUID CHALLENGE = UUID.fromString("aaaaaaaa-0000-0000-0000-000000000001");
    private static final UUID OPERATION = UUID.fromString("bbbbbbbb-0000-0000-0000-000000000001");
    private static final UUID ROW = UUID.fromString("cccccccc-0000-0000-0000-000000000001");
    private static final UUID EDITOR = UUID.fromString("dddddddd-0000-0000-0000-000000000001");
    private static final UUID ORGANIZATION = UUID.fromString("eeeeeeee-0000-0000-0000-000000000001");
    private static final String PUBLICATION = "f0f0f0f0-0000-4000-8000-000000000001";

    private final PublicationFreezeTransactions transactions = mock(PublicationFreezeTransactions.class);

    private static PublicationJournal journal(PublicationRevisionStatus status) {
        return new PublicationJournal(ROW, CHALLENGE, OPERATION, status, "digest", null, null, null);
    }

    private static FreezeAnswer frozen() {
        PracticalIdentity identity = new PracticalIdentity("a".repeat(40), "b".repeat(40), UUID.randomUUID(),
                "c".repeat(64), "d".repeat(64));
        return new FreezeAnswer(FreezeAnswer.Outcome.FROZEN, PUBLICATION, "rev-1", identity, List.of());
    }

    private PublicationFreezeOrchestrator orchestrator(boolean enabled, PracticalFreezePort peer) {
        return new PublicationFreezeOrchestrator(new PublicationRevisionProperties(enabled), transactions, peer);
    }

    @Test
    @DisplayName("a disabled gate refuses before touching the journal or the peer")
    void disabledTouchesNothing() {
        PracticalFreezePort peer = mock(PracticalFreezePort.class);

        assertThatThrownBy(() -> orchestrator(false, peer).freeze(CHALLENGE, OPERATION, EDITOR, ORGANIZATION))
                .isInstanceOfSatisfying(PublicationFreezeConflictException.class,
                        e -> assertThat(e.getReason()).isEqualTo(PublicationFreezeConflictException.Reason.DISABLED));
        verifyNoInteractions(transactions, peer);
    }

    @Test
    @DisplayName("the peer is called with no transaction active, between begin and settle")
    void peerRunsOutsideTransactions() {
        AtomicBoolean transactional = new AtomicBoolean(true);
        PracticalFreezePort peer = request -> {
            transactional.set(TransactionSynchronizationManager.isActualTransactionActive());
            return frozen();
        };
        when(transactions.begin(CHALLENGE, OPERATION)).thenReturn(journal(PublicationRevisionStatus.FROZEN_PENDING));
        when(transactions.settle(any(), any())).thenReturn(new PublicationJournal(ROW, CHALLENGE, OPERATION,
                PublicationRevisionStatus.CONFIRMED, "digest", PUBLICATION, "rev-1", frozen().identity()));

        PublicationFreezeOrchestrator.Result result = orchestrator(true, peer).freeze(CHALLENGE, OPERATION, EDITOR, ORGANIZATION);

        assertThat(transactional.get()).isFalse();
        assertThat(result.status()).isEqualTo(PublicationRevisionStatus.CONFIRMED);
        assertThat(result.publicationId()).isEqualTo(PUBLICATION);
    }

    @Test
    @DisplayName("a replayed settled operation never calls the peer again")
    void settledReplayDoesNotCallPeer() {
        PracticalFreezePort peer = mock(PracticalFreezePort.class);
        when(transactions.begin(CHALLENGE, OPERATION)).thenReturn(journal(PublicationRevisionStatus.CONFIRMED));

        PublicationFreezeOrchestrator.Result result = orchestrator(true, peer).freeze(CHALLENGE, OPERATION, EDITOR, ORGANIZATION);

        assertThat(result.status()).isEqualTo(PublicationRevisionStatus.CONFIRMED);
        verifyNoInteractions(peer);
        verify(transactions, never()).settle(any(), any());
    }

    @Test
    @DisplayName("an unavailable peer leaves the freeze pending instead of faking success")
    void unavailablePeerStaysPending() {
        when(transactions.begin(CHALLENGE, OPERATION)).thenReturn(journal(PublicationRevisionStatus.FROZEN_PENDING));
        when(transactions.settle(any(), any())).thenReturn(journal(PublicationRevisionStatus.FROZEN_PENDING));

        PublicationFreezeOrchestrator.Result result =
                orchestrator(true, new UnavailablePracticalFreezePort()).freeze(CHALLENGE, OPERATION, EDITOR, ORGANIZATION);

        assertThat(result.status()).isEqualTo(PublicationRevisionStatus.FROZEN_PENDING);
        assertThat(result.publicationId()).isNull();
        assertThat(result.diagnostics()).isNotEmpty();
    }

    @Test
    @DisplayName("a peer that throws is reported as unavailable, not propagated")
    void throwingPeerBecomesUnavailable() {
        PracticalFreezePort peer = request -> {
            throw new IllegalStateException("boom");
        };
        when(transactions.begin(CHALLENGE, OPERATION)).thenReturn(journal(PublicationRevisionStatus.FROZEN_PENDING));
        when(transactions.settle(any(), any())).thenReturn(journal(PublicationRevisionStatus.FROZEN_PENDING));

        PublicationFreezeOrchestrator.Result result = orchestrator(true, peer).freeze(CHALLENGE, OPERATION, EDITOR, ORGANIZATION);

        assertThat(result.status()).isEqualTo(PublicationRevisionStatus.FROZEN_PENDING);
    }

    @Test
    @DisplayName("an incomplete FROZEN answer is not confirmable")
    void incompleteAnswerIsNotConfirmable() {
        PracticalIdentity partial = new PracticalIdentity("a".repeat(40), null, UUID.randomUUID(), "c", "d");

        assertThat(new FreezeAnswer(FreezeAnswer.Outcome.FROZEN, "pub", "rev", partial, List.of()).confirmable())
                .isFalse();
        assertThat(new FreezeAnswer(FreezeAnswer.Outcome.FROZEN, "pub", "rev", null, List.of()).confirmable())
                .isFalse();
        assertThat(frozen().confirmable()).isTrue();
    }

    @Test
    @DisplayName("only a canonical UUID publication_id is confirmable, because Tema 05 validates the echo as a UUID")
    void publicationIdMustBeTheUuidTema05ValidatesOnAttempts() {
        PracticalIdentity identity = frozen().identity();

        assertThat(new FreezeAnswer(FreezeAnswer.Outcome.FROZEN, "pub-1", "rev", identity, List.of()).confirmable())
                .isFalse();
        assertThat(new FreezeAnswer(FreezeAnswer.Outcome.FROZEN, "1-1-1-1-1", "rev", identity, List.of())
                .confirmable()).isFalse();
        assertThat(new FreezeAnswer(FreezeAnswer.Outcome.FROZEN, PUBLICATION.toUpperCase(), "rev", identity,
                List.of()).confirmable()).isTrue();
    }

    @Test
    @DisplayName("a second operation that joined the live row for the same digest asks the peer with that row's operation")
    void joinedRowIsSentWithItsOwnOperation() {
        UUID second = UUID.fromString("bbbbbbbb-0000-0000-0000-000000000002");
        List<UUID> sent = new ArrayList<>();
        PracticalFreezePort peer = request -> {
            sent.add(request.operationId());
            return frozen();
        };
        when(transactions.begin(CHALLENGE, second)).thenReturn(journal(PublicationRevisionStatus.FROZEN_PENDING));
        when(transactions.settle(any(), any())).thenReturn(journal(PublicationRevisionStatus.FROZEN_PENDING));

        orchestrator(true, peer).freeze(CHALLENGE, second, EDITOR, ORGANIZATION);

        assertThat(sent).containsExactly(OPERATION);
    }

    @Test
    @DisplayName("a legacy draft already settled for this digest is replayed without calling the peer")
    void legacyDraftReplayDoesNotCallPeer() {
        PracticalFreezePort peer = mock(PracticalFreezePort.class);
        when(transactions.begin(CHALLENGE, OPERATION)).thenReturn(journal(PublicationRevisionStatus.LEGACY_DRAFT));

        PublicationFreezeOrchestrator.Result result = orchestrator(true, peer).freeze(CHALLENGE, OPERATION, EDITOR, ORGANIZATION);

        assertThat(result.status()).isEqualTo(PublicationRevisionStatus.LEGACY_DRAFT);
        assertThat(result.publicationId()).isNull();
        verifyNoInteractions(peer);
    }
}
