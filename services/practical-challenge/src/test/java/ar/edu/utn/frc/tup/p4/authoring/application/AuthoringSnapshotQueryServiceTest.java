package ar.edu.utn.frc.tup.p4.authoring.application;

import ar.edu.utn.frc.tup.p4.authoring.application.WorkspaceSnapshotService.SnapshotFile;
import ar.edu.utn.frc.tup.p4.authoring.domain.AuthoringOperationEntity;
import ar.edu.utn.frc.tup.p4.authoring.domain.AuthoringOperationStatus;
import ar.edu.utn.frc.tup.p4.authoring.domain.AuthoringProposalEntity;
import ar.edu.utn.frc.tup.p4.authoring.domain.AuthoringProposalStatus;
import ar.edu.utn.frc.tup.p4.authoring.domain.exception.AuthoringException;
import ar.edu.utn.frc.tup.p4.authoring.repository.AuthoringProposalRepository;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.AttemptOwnerMismatchException;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Lifecycle and ownership rules of the snapshot recovery read. The operation
 * owner is checked by the existing operation service before any expiry rule is
 * applied; a frozen snapshot survives its operation only while a linked
 * pending proposal is still reviewable.
 */
class AuthoringSnapshotQueryServiceTest {

    private static final String CHALLENGE = "challenge";

    private static final String OPERATION = "operation";

    private static final String TEACHER = "teacher";

    private static final String BASE = "base-revision";

    private static final String SNAPSHOT_SHA =
            "e653b2e6d1ee58783afa5e4a6a497832fc3d570edcf101289105634e35d1b03d";

    private static final String README_SHA =
            "0d00af7d08ef8045144cd6a3b2abcddd25413b2c1c10c1307bada61afb11a2df";

    private static final String MAIN_SHA =
            "f8b132af13b2e8abb8980c8ea6849991b91dfa190147ee5d1c9a3f3281318bb0";

    private static final String EMPTY_SHA =
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855";

    private static final String MAIN_CONTENT = "class Main {\r\n  String label = \"\u00e1\";\r\n}\r\n";

    private static final Instant NOW = Instant.parse("2026-10-26T12:00:00Z");

    private static final String MANIFEST = "[{\"path\":\"README.md\",\"content\":\"Draft only\\n\","
            + "\"sha256\":\"" + README_SHA + "\"},"
            + "{\"path\":\"src/main/java/ar/edu/utn/Main.java\",\"content\":"
            + "\"class Main {\\r\\n  String label = \\\"\u00e1\\\";\\r\\n}\\r\\n\","
            + "\"sha256\":\"" + MAIN_SHA + "\"},"
            + "{\"path\":\"tests/src/test/java/ar/edu/utn/hidden/MainHiddenTest.java\",\"content\":\"\","
            + "\"sha256\":\"" + EMPTY_SHA + "\"}]";

    private final AuthoringOperationService operations = mock(AuthoringOperationService.class);

    private final AuthoringProposalRepository proposals = mock(AuthoringProposalRepository.class);

    private final AuthoringSnapshotQueryService service = new AuthoringSnapshotQueryService(operations,
            proposals, Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void returnsTheExactStoredManifestOfANonexpiredOperation() {
        givenOperation(AuthoringOperationStatus.PENDING_DISPATCH, NOW.plusSeconds(600));

        AuthoringSnapshotQueryService.SnapshotView view = service.get(CHALLENGE, OPERATION, TEACHER);

        assertThat(view.operationId()).isEqualTo(OPERATION);
        assertThat(view.challengeId()).isEqualTo(CHALLENGE);
        assertThat(view.baseRevision()).isEqualTo(BASE);
        assertThat(view.snapshotSha256()).isEqualTo(SNAPSHOT_SHA);
        assertThat(AuthoringWireJson.sha256(MANIFEST)).isEqualTo(SNAPSHOT_SHA);
        assertThat(view.files()).extracting(SnapshotFile::path)
                .containsExactly("README.md", "src/main/java/ar/edu/utn/Main.java",
                        "tests/src/test/java/ar/edu/utn/hidden/MainHiddenTest.java");
        assertThat(view.files()).extracting(SnapshotFile::content)
                .containsExactly("Draft only\n", MAIN_CONTENT, "");
        assertThat(view.files()).extracting(SnapshotFile::sha256)
                .containsExactly(README_SHA, MAIN_SHA, EMPTY_SHA);
        verify(proposals, never()).findByOperationId(OPERATION);
    }

    @Test
    void returnsTheFrozenSnapshotOfAReadyOperationWhileItsPendingProposalIsLive() {
        givenOperation(AuthoringOperationStatus.READY, NOW.minusSeconds(60));
        when(proposals.findByOperationId(OPERATION)).thenReturn(Optional.of(
                proposal(AuthoringProposalStatus.PENDING_REVIEW, NOW.plusSeconds(86_400))));

        AuthoringSnapshotQueryService.SnapshotView view = service.get(CHALLENGE, OPERATION, TEACHER);

        assertThat(view.files()).extracting(SnapshotFile::path)
                .containsExactly("README.md", "src/main/java/ar/edu/utn/Main.java",
                        "tests/src/test/java/ar/edu/utn/hidden/MainHiddenTest.java");
    }

    @Test
    void rejectsAnExpiredOperationWithNoPendingProposal() {
        givenOperation(AuthoringOperationStatus.PENDING_DISPATCH, NOW.minusSeconds(60));
        when(proposals.findByOperationId(OPERATION)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.get(CHALLENGE, OPERATION, TEACHER))
                .isInstanceOfSatisfying(AuthoringException.class, failure -> {
                    assertThat(failure.getStatus().value()).isEqualTo(410);
                    assertThat(failure.getCode())
                            .isEqualTo(PracticalErrorCode.PRACTICAL_AUTHORING_OPERATION_EXPIRED);
                });
    }

    @Test
    void rejectsAnExpiredOperationWhosePendingProposalExpired() {
        givenOperation(AuthoringOperationStatus.READY, NOW.minusSeconds(60));
        when(proposals.findByOperationId(OPERATION)).thenReturn(Optional.of(
                proposal(AuthoringProposalStatus.PENDING_REVIEW, NOW.minusSeconds(1))));

        assertThatThrownBy(() -> service.get(CHALLENGE, OPERATION, TEACHER))
                .isInstanceOfSatisfying(AuthoringException.class, failure -> {
                    assertThat(failure.getStatus().value()).isEqualTo(410);
                    assertThat(failure.getCode())
                            .isEqualTo(PracticalErrorCode.PRACTICAL_AUTHORING_OPERATION_EXPIRED);
                });
    }

    @Test
    void rejectsAnExpiredNonReadyOperationEvenWithALivePendingProposal() {
        givenOperation(AuthoringOperationStatus.EXPIRED, NOW.minusSeconds(60));
        when(proposals.findByOperationId(OPERATION)).thenReturn(Optional.of(
                proposal(AuthoringProposalStatus.PENDING_REVIEW, NOW.plusSeconds(86_400))));

        assertThatThrownBy(() -> service.get(CHALLENGE, OPERATION, TEACHER))
                .isInstanceOfSatisfying(AuthoringException.class, failure -> {
                    assertThat(failure.getStatus().value()).isEqualTo(410);
                    assertThat(failure.getCode())
                            .isEqualTo(PracticalErrorCode.PRACTICAL_AUTHORING_OPERATION_EXPIRED);
                });
    }

    @Test
    void rejectsAnExpiredOperationWhoseProposalWasAlreadyDecided() {
        givenOperation(AuthoringOperationStatus.READY, NOW.minusSeconds(60));
        when(proposals.findByOperationId(OPERATION)).thenReturn(Optional.of(
                proposal(AuthoringProposalStatus.ACCEPTED, NOW.plusSeconds(86_400))));

        assertThatThrownBy(() -> service.get(CHALLENGE, OPERATION, TEACHER))
                .isInstanceOfSatisfying(AuthoringException.class, failure ->
                        assertThat(failure.getStatus().value()).isEqualTo(410));
    }

    @Test
    void propagatesTheOwnershipFailureBeforeAnyLifecycleCheck() {
        when(operations.get(CHALLENGE, OPERATION, TEACHER))
                .thenThrow(new AttemptOwnerMismatchException("not the owner"));

        assertThatThrownBy(() -> service.get(CHALLENGE, OPERATION, TEACHER))
                .isInstanceOf(AttemptOwnerMismatchException.class);
        verify(proposals, never()).findByOperationId(OPERATION);
    }

    private void givenOperation(AuthoringOperationStatus status, Instant expiresAt) {
        when(operations.get(CHALLENGE, OPERATION, TEACHER))
                .thenReturn(new AuthoringOperationView(operation(status, expiresAt), null, false));
    }

    private static AuthoringOperationEntity operation(AuthoringOperationStatus status, Instant expiresAt) {
        return AuthoringOperationEntity.builder()
                .id(OPERATION)
                .challengeId(CHALLENGE)
                .teacherId(TEACHER)
                .courseCohortId("cohort")
                .idempotencyKey("key")
                .payloadSha256("payload")
                .baseRevision(BASE)
                .snapshotSha256(SNAPSHOT_SHA)
                .instruction("instruction")
                .snapshot(MANIFEST)
                .status(status)
                .dispatchAttempts(1)
                .nextDispatchAt(NOW)
                .expiresAt(expiresAt)
                .requestId("request")
                .traceparent("00-00000000000000000000000000000001-0000000000000001-01")
                .createdAt(NOW)
                .updatedAt(NOW)
                .build();
    }

    private static AuthoringProposalEntity proposal(AuthoringProposalStatus status, Instant expiresAt) {
        return AuthoringProposalEntity.builder()
                .id("proposal")
                .operationId(OPERATION)
                .challengeId(CHALLENGE)
                .teacherId(TEACHER)
                .baseRevision(BASE)
                .snapshotSha256(SNAPSHOT_SHA)
                .changeSet("{}")
                .contentSha256("content")
                .status(status)
                .createdAt(NOW)
                .updatedAt(NOW)
                .expiresAt(expiresAt)
                .build();
    }
}
