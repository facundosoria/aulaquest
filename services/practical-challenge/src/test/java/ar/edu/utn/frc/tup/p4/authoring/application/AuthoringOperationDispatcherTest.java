package ar.edu.utn.frc.tup.p4.authoring.application;

import ar.edu.utn.frc.tup.p4.authoring.application.WorkspaceSnapshotService.SnapshotFile;
import ar.edu.utn.frc.tup.p4.authoring.domain.AuthoringOperationEntity;
import ar.edu.utn.frc.tup.p4.authoring.domain.AuthoringOperationStatus;
import ar.edu.utn.frc.tup.p4.authoring.domain.ChangeSet;
import ar.edu.utn.frc.tup.p4.authoring.domain.ChangeSetOperation;
import ar.edu.utn.frc.tup.p4.authoring.infrastructure.AuthoringLlmProperties;
import ar.edu.utn.frc.tup.p4.authoring.infrastructure.AuthoringProperties;
import ar.edu.utn.frc.tup.p4.authoring.infrastructure.llm.AuthoringLlmClient;
import ar.edu.utn.frc.tup.p4.authoring.infrastructure.llm.AuthoringLlmTransientException;
import ar.edu.utn.frc.tup.p4.authoring.infrastructure.llm.LlmRequestResponse;
import ar.edu.utn.frc.tup.p4.authoring.infrastructure.llm.LlmStatusResponse;
import ar.edu.utn.frc.tup.p4.authoring.repository.AuthoringOperationRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Fencing and retry behaviour of the durable dispatcher, isolated from HTTP:
 * an unclaimed row never calls the peer, every transition carries the claim
 * token, transient failures are rescheduled and a ready change set is validated
 * before the proposal is published.
 */
class AuthoringOperationDispatcherTest {

    private static final Instant NOW = Instant.parse("2026-10-22T12:00:00Z");

    private static final String DRAFT_README_SHA =
            "0d00af7d08ef8045144cd6a3b2abcddd25413b2c1c10c1307bada61afb11a2df";

    private static final String DRAFT_MAIN_SHA =
            "f8b132af13b2e8abb8980c8ea6849991b91dfa190147ee5d1c9a3f3281318bb0";

    private static final String DRAFT_EMPTY_SHA =
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855";

    private static final String DRAFT_MANIFEST_SHA =
            "e653b2e6d1ee58783afa5e4a6a497832fc3d570edcf101289105634e35d1b03d";

    private static final String DRAFT_MAIN_CONTENT = "class Main {\r\n  String label = \"\u00e1\";\r\n}\r\n";

    private static final String DRAFT_MANIFEST = "[{\"path\":\"README.md\",\"content\":\"Draft only\\n\","
            + "\"sha256\":\"" + DRAFT_README_SHA + "\"},"
            + "{\"path\":\"src/main/java/ar/edu/utn/Main.java\",\"content\":"
            + "\"class Main {\\r\\n  String label = \\\"\u00e1\\\";\\r\\n}\\r\\n\","
            + "\"sha256\":\"" + DRAFT_MAIN_SHA + "\"},"
            + "{\"path\":\"tests/src/test/java/ar/edu/utn/hidden/MainHiddenTest.java\",\"content\":\"\","
            + "\"sha256\":\"" + DRAFT_EMPTY_SHA + "\"}]";

    private AuthoringOperationRepository operations;
    private AuthoringProposalService proposals;
    private AuthoringLlmClient client;
    private AuthoringOperationDispatcher dispatcher;

    @BeforeEach
    void createsTheDispatcher() {
        operations = mock(AuthoringOperationRepository.class);
        proposals = mock(AuthoringProposalService.class);
        client = mock(AuthoringLlmClient.class);
        AuthoringProperties properties = new AuthoringProperties();
        AuthoringLlmProperties llm = new AuthoringLlmProperties();
        llm.setDispatchEnabled(true);
        dispatcher = new AuthoringOperationDispatcher(operations, proposals, client,
                new ChangeSetValidator(properties), Clock.fixed(NOW, ZoneOffset.UTC), llm);
    }

    @Test
    void anOperationClaimedByAnotherWorkerIsNotDispatched() {
        when(operations.claimForDispatch(eq("op"), eq(AuthoringOperationStatus.PENDING_DISPATCH), any(), any(),
                anyString())).thenReturn(0);

        dispatcher.dispatchOperation("op");

        verifyNoInteractions(client);
        verify(operations, never()).findById(anyString());
    }

    @Test
    void acceptanceIsFencedByTheClaimToken() {
        AuthoringOperationEntity operation = operation(AuthoringOperationStatus.PENDING_DISPATCH, 1);
        when(operations.claimForDispatch(eq("op"), eq(AuthoringOperationStatus.PENDING_DISPATCH), any(), any(),
                anyString())).thenReturn(1);
        when(operations.findById("op")).thenReturn(Optional.of(operation));
        when(client.submit(operation)).thenReturn(new LlmRequestResponse("remote-1", null, "PENDING", NOW.toString()));

        dispatcher.dispatchOperation("op");

        ArgumentCaptor<String> claimToken = ArgumentCaptor.forClass(String.class);
        verify(operations).claimForDispatch(eq("op"), eq(AuthoringOperationStatus.PENDING_DISPATCH), any(), any(),
                claimToken.capture());
        assertThat(claimToken.getValue()).isNotBlank();
        verify(operations).markAcceptedFenced(eq("op"), eq(claimToken.getValue()), eq("remote-1"), any(), any());
    }

    @Test
    void dispatchesThePersistedDraftManifestUnchanged() {
        AuthoringOperationEntity operation = draftOperation();
        when(operations.claimForDispatch(eq("op"), eq(AuthoringOperationStatus.PENDING_DISPATCH), any(), any(),
                anyString())).thenReturn(1);
        when(operations.findById("op")).thenReturn(Optional.of(operation));
        when(client.submit(operation)).thenReturn(new LlmRequestResponse("remote-1", null, "PENDING", NOW.toString()));

        dispatcher.dispatchOperation("op");

        ArgumentCaptor<AuthoringOperationEntity> submitted = ArgumentCaptor.forClass(AuthoringOperationEntity.class);
        verify(client).submit(submitted.capture());
        AuthoringOperationEntity persisted = submitted.getValue();
        assertThat(persisted.getSnapshot()).isEqualTo(DRAFT_MANIFEST);
        assertThat(persisted.getSnapshotSha256()).isEqualTo(DRAFT_MANIFEST_SHA);
        assertThat(AuthoringWireJson.sha256(persisted.getSnapshot())).isEqualTo(DRAFT_MANIFEST_SHA);
        List<SnapshotFile> files = AuthoringWireJson.readManifest(persisted.getSnapshot());
        assertThat(files).extracting(SnapshotFile::path)
                .containsExactly("README.md", "src/main/java/ar/edu/utn/Main.java",
                        "tests/src/test/java/ar/edu/utn/hidden/MainHiddenTest.java");
        assertThat(files).extracting(SnapshotFile::content)
                .containsExactly("Draft only\n", DRAFT_MAIN_CONTENT, "");
        assertThat(files).extracting(SnapshotFile::sha256)
                .containsExactly(DRAFT_README_SHA, DRAFT_MAIN_SHA, DRAFT_EMPTY_SHA);
    }

    @Test
    void aTransientFailureIsRescheduledWithTheSameFence() {
        AuthoringOperationEntity operation = operation(AuthoringOperationStatus.PENDING_DISPATCH, 1);
        when(operations.claimForDispatch(eq("op"), eq(AuthoringOperationStatus.PENDING_DISPATCH), any(), any(),
                anyString())).thenReturn(1);
        when(operations.findById("op")).thenReturn(Optional.of(operation));
        when(client.submit(operation)).thenThrow(new AuthoringLlmTransientException("timeout", null));

        dispatcher.dispatchOperation("op");

        ArgumentCaptor<String> claimToken = ArgumentCaptor.forClass(String.class);
        verify(operations).claimForDispatch(eq("op"), eq(AuthoringOperationStatus.PENDING_DISPATCH), any(), any(),
                claimToken.capture());
        assertThat(claimToken.getValue()).isNotBlank();
        verify(operations).scheduleDispatchFenced(eq("op"), eq(claimToken.getValue()), any(), anyString(), any());
        verify(operations, never()).markFailedFenced(anyString(), anyString(), anyString(), any());
    }

    @Test
    void theLastAttemptFailsInsteadOfRescheduling() {
        AuthoringOperationEntity operation = operation(AuthoringOperationStatus.PENDING_DISPATCH, 5);
        when(operations.claimForDispatch(eq("op"), eq(AuthoringOperationStatus.PENDING_DISPATCH), any(), any(),
                anyString())).thenReturn(1);
        when(operations.findById("op")).thenReturn(Optional.of(operation));
        when(client.submit(operation)).thenThrow(new AuthoringLlmTransientException("timeout", null));

        dispatcher.dispatchOperation("op");

        ArgumentCaptor<String> claimToken = ArgumentCaptor.forClass(String.class);
        verify(operations).claimForDispatch(eq("op"), eq(AuthoringOperationStatus.PENDING_DISPATCH), any(), any(),
                claimToken.capture());
        assertThat(claimToken.getValue()).isNotBlank();
        verify(operations).markFailedFenced(eq("op"), eq(claimToken.getValue()),
                eq("authoring_provider_unavailable"), any());
        verify(operations, never()).scheduleDispatchFenced(anyString(), anyString(), any(), anyString(), any());
    }

    @Test
    void aReadyChangeSetIsValidatedBeforeTheProposalIsPublished() {
        AuthoringOperationEntity operation = operation(AuthoringOperationStatus.ACCEPTED, 1);
        ChangeSet changeSet = new ChangeSet(1, "remote-1", "cohort", "challenge", "base", "snapshot", "summary",
                List.of(new ChangeSetOperation(ChangeSetOperation.Operation.MODIFY, "a.txt", "before", "after")));
        when(operations.findById("op")).thenReturn(Optional.of(operation));
        when(operations.claimForPoll(eq("op"), any(), any(), any(), anyString())).thenReturn(1);
        when(client.status(operation)).thenReturn(new LlmStatusResponse("remote-1", "READY", null));
        when(client.changeSet(operation)).thenReturn(AuthoringWireJson.changeSetJson(changeSet));

        dispatcher.pollOperation("op");

        verify(proposals).publish(eq("op"), eq(changeSet), anyString());
    }

    @Test
    void anInvalidReadyChangeSetFailsWithoutPublishing() {
        AuthoringOperationEntity operation = operation(AuthoringOperationStatus.ACCEPTED, 1);
        when(operations.findById("op")).thenReturn(Optional.of(operation));
        when(operations.claimForPoll(eq("op"), any(), any(), any(), anyString())).thenReturn(1);
        when(client.status(operation)).thenReturn(new LlmStatusResponse("remote-1", "READY", null));
        when(client.changeSet(operation)).thenReturn("not json");

        dispatcher.pollOperation("op");

        verify(proposals, never()).publish(anyString(), any(), anyString());
        verify(operations).markFailedIfPolled(eq("op"), anyString(), eq(AuthoringOperationStatus.FAILED),
                eq("invalid_authoring_change_set"), any());
    }

    @ParameterizedTest
    @CsvSource({
            "INVALID_CHANGE_SET, invalid_authoring_change_set",
            "AI_DISABLED, course_authoring_policy_unavailable",
            "BUDGET_EXHAUSTED, course_authoring_policy_unavailable",
            "DEPLOYMENT_UNAVAILABLE, authoring_provider_unavailable",
            "PROVIDER_TIMEOUT, authoring_provider_unavailable",
            "PROVIDER_UNAVAILABLE, authoring_provider_unavailable",
            "PROVIDER_REJECTED, authoring_provider_unavailable",
            "ATTEMPTS_EXHAUSTED, authoring_provider_unavailable",
            "AUTHORING_FAILED, authoring_provider_unavailable",
            "SOMETHING_UNEXPECTED, something_unexpected",
            "Model_Error, model_error",
            "model_error, model_error",
            "'bad code', authoring_provider_unavailable"
    })
    void mapsKnownRemoteFailureCodesAndKeepsSafeUnknownOnes(final String remoteCode, final String expectedCode) {
        AuthoringOperationEntity operation = operation(AuthoringOperationStatus.ACCEPTED, 1);
        when(operations.findById("op")).thenReturn(Optional.of(operation));
        when(operations.claimForPoll(eq("op"), any(), any(), any(), anyString())).thenReturn(1);
        when(client.status(operation)).thenReturn(new LlmStatusResponse("remote-1", "FAILED", remoteCode));

        dispatcher.pollOperation("op");

        verify(operations).markFailedIfPolled(eq("op"), anyString(), eq(AuthoringOperationStatus.FAILED),
                eq(expectedCode), any());
    }

    @Test
    void aFailedEventMapsTheKnownRemoteFailureCode() {
        AuthoringOperationEntity operation = operation(AuthoringOperationStatus.GENERATING, 1);
        when(operations.findByRemoteRequestId("remote-1")).thenReturn(Optional.of(operation));
        when(operations.claimForEvent(eq("op"), any(), any(), any(), anyString())).thenReturn(1);

        boolean settled = dispatcher.onRemoteStatus("remote-1", "cohort", "challenge", "FAILED", "INVALID_CHANGE_SET");

        assertThat(settled).isTrue();
        verify(operations).markFailedIfPolled(eq("op"), anyString(), eq(AuthoringOperationStatus.FAILED),
                eq("invalid_authoring_change_set"), any());
    }

    @Test
    void aReadyEventReadsTheChangeSetOnceWithoutPollingTheStatus() {
        AuthoringOperationEntity operation = operation(AuthoringOperationStatus.ACCEPTED, 1);
        ChangeSet changeSet = new ChangeSet(1, "remote-1", "cohort", "challenge", "base", "snapshot", "summary",
                List.of(new ChangeSetOperation(ChangeSetOperation.Operation.MODIFY, "a.txt", "before", "after")));
        when(operations.findByRemoteRequestId("remote-1")).thenReturn(Optional.of(operation));
        when(operations.claimForEvent(eq("op"), any(), any(), any(), anyString())).thenReturn(1);
        when(client.changeSet(operation)).thenReturn(AuthoringWireJson.changeSetJson(changeSet));

        boolean settled = dispatcher.onRemoteStatus("remote-1", "cohort", "challenge", "READY", null);

        assertThat(settled).isTrue();
        verify(client, never()).status(any());
        verify(proposals).publish(eq("op"), eq(changeSet), anyString());
    }

    @Test
    void aFailedEventFailsTheOperationWithTheSafeCodeAndNeverCallsThePeer() {
        AuthoringOperationEntity operation = operation(AuthoringOperationStatus.GENERATING, 1);
        when(operations.findByRemoteRequestId("remote-1")).thenReturn(Optional.of(operation));
        when(operations.claimForEvent(eq("op"), any(), any(), any(), anyString())).thenReturn(1);

        boolean settled = dispatcher.onRemoteStatus("remote-1", "cohort", "challenge", "FAILED", "model_error");

        assertThat(settled).isTrue();
        verify(operations).markFailedIfPolled(eq("op"), anyString(), eq(AuthoringOperationStatus.FAILED),
                eq("model_error"), any());
        verifyNoInteractions(client);
    }

    @Test
    void anEventForAnUnknownOrSettledOperationIsIgnored() {
        when(operations.findByRemoteRequestId("unknown")).thenReturn(Optional.empty());
        when(operations.findByRemoteRequestId("remote-1"))
                .thenReturn(Optional.of(operation(AuthoringOperationStatus.READY, 1)));

        assertThat(dispatcher.onRemoteStatus("unknown", "cohort", "challenge", "READY", null)).isFalse();
        assertThat(dispatcher.onRemoteStatus("remote-1", "cohort", "challenge", "READY", null)).isFalse();

        verify(operations, never()).claimForEvent(anyString(), any(), any(), any(), anyString());
        verifyNoInteractions(client, proposals);
    }

    @Test
    void anEventWhoseCohortOrChallengeDiffersFromTheOperationIsRejected() {
        when(operations.findByRemoteRequestId("remote-1"))
                .thenReturn(Optional.of(operation(AuthoringOperationStatus.ACCEPTED, 1)));

        org.assertj.core.api.Assertions.assertThatThrownBy(
                () -> dispatcher.onRemoteStatus("remote-1", "other-cohort", "challenge", "READY", null))
                .isInstanceOf(IllegalArgumentException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(
                () -> dispatcher.onRemoteStatus("remote-1", "cohort", "other-challenge", "READY", null))
                .isInstanceOf(IllegalArgumentException.class);

        verify(operations, never()).claimForEvent(anyString(), any(), any(), any(), anyString());
    }

    @Test
    void anEventLosingTheClaimToAnotherWorkerDoesNothing() {
        when(operations.findByRemoteRequestId("remote-1"))
                .thenReturn(Optional.of(operation(AuthoringOperationStatus.ACCEPTED, 1)));
        when(operations.claimForEvent(eq("op"), any(), any(), any(), anyString())).thenReturn(0);

        assertThat(dispatcher.onRemoteStatus("remote-1", "cohort", "challenge", "READY", null)).isFalse();

        verifyNoInteractions(client, proposals);
    }

    @Test
    void anEventAfterTheDeadlineExpiresTheOperationInsteadOfApplyingIt() {
        AuthoringOperationEntity late = org.mockito.Mockito.spy(operation(AuthoringOperationStatus.ACCEPTED, 1));
        org.mockito.Mockito.doReturn(NOW).when(late).getExpiresAt();
        when(operations.findByRemoteRequestId("remote-1")).thenReturn(Optional.of(late));
        when(operations.claimForEvent(eq("op"), any(), any(), any(), anyString())).thenReturn(1);

        assertThat(dispatcher.onRemoteStatus("remote-1", "cohort", "challenge", "READY", null)).isFalse();

        verify(operations).markExpiredIfPolled(eq("op"), anyString(), eq(AuthoringOperationStatus.EXPIRED), any());
        verifyNoInteractions(client, proposals);
    }

    @Test
    void withEventsEnabledTheRescheduledPollUsesTheSlowSafetySweep() {
        AuthoringLlmProperties llm = new AuthoringLlmProperties();
        llm.setEventsEnabled(true);
        assertThat(llm.effectivePollInterval()).isEqualTo(llm.getEventSweepInterval());
        llm.setEventsEnabled(false);
        assertThat(llm.effectivePollInterval()).isEqualTo(llm.getPollInterval());
    }

    private static AuthoringOperationEntity draftOperation() {
        return operation(AuthoringOperationStatus.PENDING_DISPATCH, 1, DRAFT_MANIFEST, DRAFT_MANIFEST_SHA);
    }

    private static AuthoringOperationEntity operation(AuthoringOperationStatus status, int attempts) {
        return operation(status, attempts,
                "[{\"path\":\"a.txt\",\"content\":\"old\",\"sha256\":\"before\"}]", "snapshot");
    }

    private static AuthoringOperationEntity operation(AuthoringOperationStatus status, int attempts,
            String snapshot, String snapshotSha256) {
        return AuthoringOperationEntity.builder()
                .id("op")
                .challengeId("challenge")
                .teacherId("teacher")
                .courseCohortId("cohort")
                .idempotencyKey("key")
                .payloadSha256("payload")
                .baseRevision("base")
                .snapshotSha256(snapshotSha256)
                .instruction("instruction")
                .snapshot(snapshot)
                .status(status)
                .remoteRequestId("remote-1")
                .dispatchAttempts(attempts)
                .nextDispatchAt(NOW)
                .nextPollAt(NOW)
                .expiresAt(NOW.plusSeconds(600))
                .requestId("request")
                .traceparent("00-00000000000000000000000000000001-0000000000000001-01")
                .createdAt(NOW)
                .updatedAt(NOW)
                .build();
    }
}
