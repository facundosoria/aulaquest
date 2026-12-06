package ar.edu.utn.frc.tup.p4.assessment.git.application;

import ar.edu.utn.frc.tup.p4.assessment.git.domain.AssessmentRepositoryPort;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitEvidencePort;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitProxyException;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitProxyFailure;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitService;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitSmartRequest;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitUpstreamPort;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitUpstreamRepository;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitUpstreamRequest;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitUpstreamResponse;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.RefUpdate;
import ar.edu.utn.frc.tup.p4.assessment.git.infrastructure.AssessmentGitProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.application.DeadlineUploadClaimService;
import ar.edu.utn.frc.tup.p4.assessment.session.application.DeadlineUploadClaimService.DeadlineUploadClaim;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Orchestration of the streaming relay (GIT-001, GIT-022). */
class GitProxyServiceTest {

    private static final UUID SESSION = UUID.randomUUID();

    private static final String ATTEMPT = "attempt-1";

    private static final String OLD_SHA = "1111111111111111111111111111111111111111";

    private static final String NEW_SHA = "2222222222222222222222222222222222222222";

    private static final long MAX_PACK_BYTES = 4096L;

    private static final Instant NOW = Instant.parse("2026-10-05T12:00:00Z");

    private static final DeadlineUploadClaim UPLOAD = new DeadlineUploadClaim(UUID.randomUUID(), NEW_SHA,
            NOW.plusSeconds(60));

    private final GitEvidencePort evidence = mock(GitEvidencePort.class);

    private final DeadlineUploadClaimService uploads = mock(DeadlineUploadClaimService.class);

    private final AssessmentGitProperties properties = new AssessmentGitProperties("https://git.example",
            Duration.ofSeconds(60), MAX_PACK_BYTES, 1024, Duration.ofSeconds(2), Duration.ofSeconds(120));

    private AssessmentRepositoryPort repositories;

    private GitUpstreamPort upstream;

    @BeforeEach
    void setUp() {
        repositories = attemptId -> Optional.of(new GitUpstreamRepository(
                "https://git.example/owner/repo.git", "Bearer server-side-credential"));
        upstream = request -> new GitUpstreamResponse(200, "application/x-git", new ByteArrayInputStream(new byte[0]),
                new byte[0]);
        when(evidence.isDurable(any())).thenReturn(true);
    }

    private GitProxyService service() {
        return new GitProxyService(repositories, upstream, evidence, properties, uploads,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private GitForwardCommand command(GitService endpoint, InputStream body, long length, String clientTrigger) {
        return new GitForwardCommand(SESSION, ATTEMPT, new GitSmartRequest(SESSION, endpoint), body, length,
                "application/x-git-receive-pack-request", "*/*", "version=2", clientTrigger, null);
    }

    private static GitForwardCommand deadlineReceive(byte[] body) {
        return new GitForwardCommand(SESSION, ATTEMPT, new GitSmartRequest(SESSION, GitService.RECEIVE_PACK),
                new ByteArrayInputStream(body), body.length, "application/x-git-receive-pack-request",
                "*/*", null, "DEADLINE", UPLOAD);
    }

    private static byte[] pktLine(String payload) {
        byte[] bytes = payload.getBytes(StandardCharsets.UTF_8);
        String header = String.format("%04x", bytes.length + 4);
        byte[] result = new byte[header.length() + bytes.length];
        System.arraycopy(header.getBytes(StandardCharsets.US_ASCII), 0, result, 0, header.length());
        System.arraycopy(bytes, 0, result, header.length(), bytes.length);
        return result;
    }

    private static byte[] reportStatus(String ref) {
        return reportStatusLines("ok " + ref + "\n");
    }

    private static byte[] reportStatusLines(String... lines) {
        List<byte[]> packets = new java.util.ArrayList<>();
        packets.add(pktLine("unpack ok\n"));
        for (String line : lines) {
            packets.add(pktLine(line));
        }
        int packetBytes = packets.stream().mapToInt(packet -> packet.length).sum();
        byte[] result = new byte[packetBytes + 4];
        int offset = 0;
        for (byte[] packet : packets) {
            System.arraycopy(packet, 0, result, offset, packet.length);
            offset += packet.length;
        }
        System.arraycopy("0000".getBytes(StandardCharsets.US_ASCII), 0, result,
                packetBytes, 4);
        return result;
    }

    private static byte[] bytes(byte[]... values) {
        int length = java.util.Arrays.stream(values).mapToInt(value -> value.length).sum();
        byte[] result = new byte[length];
        int offset = 0;
        for (byte[] value : values) {
            System.arraycopy(value, 0, result, offset, value.length);
            offset += value.length;
        }
        return result;
    }

    private static GitProxyFailure failureOf(org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
        GitProxyException thrown = org.assertj.core.api.Assertions.catchThrowableOfType(call, GitProxyException.class);
        return thrown.failure();
    }

    @Test
    void refusesADeclaredBodyAboveTheLimitBeforeReachingUpstream() {
        assertThat(failureOf(() -> service().forward(command(GitService.RECEIVE_PACK, null, 5000L, null))))
                .isEqualTo(GitProxyFailure.PACK_TOO_LARGE);
    }

    @Test
    void refusesBeforeReachingUpstreamWhenEvidenceIsNotDurable() {
        when(evidence.isDurable(any())).thenReturn(false);
        AtomicBoolean upstreamCalled = new AtomicBoolean();
        upstream = request -> {
            upstreamCalled.set(true);
            return new GitUpstreamResponse(200, "application/x-git", new ByteArrayInputStream(new byte[0]),
                    new byte[0]);
        };

        assertThat(failureOf(() -> service().forward(command(GitService.RECEIVE_PACK, null, -1, null))))
                .isEqualTo(GitProxyFailure.EVIDENCE_BACKEND_UNAVAILABLE);
        assertThat(upstreamCalled).isFalse();
    }

    @Test
    void failsClosedWhenTheAttemptHasNoRepository() {
        repositories = attemptId -> Optional.empty();

        assertThat(failureOf(() -> service().forward(command(GitService.RECEIVE_PACK, null, -1, null))))
                .isEqualTo(GitProxyFailure.NOT_CONFIGURED);
    }

    @Test
    void discardsAnUpstreamErrorAndNeverLeaksIt() {
        CloseTrackingInputStream upstreamBody = new CloseTrackingInputStream("upstream says no".getBytes());
        upstream = request -> new GitUpstreamResponse(401, "text/plain", upstreamBody, new byte[0]);

        assertThat(failureOf(() -> service().forward(command(GitService.INFO_REFS_UPLOAD, null, -1, null))))
                .isEqualTo(GitProxyFailure.UPSTREAM_ERROR);
        assertThat(upstreamBody.closed).isTrue();
    }

    @Test
    void confirmsTheReservationAfterUpstreamAcceptsItsExactRef() throws IOException {
        byte[] body = bytes(pktLine(OLD_SHA + " " + NEW_SHA + " refs/heads/main\n"),
                "0000".getBytes(StandardCharsets.US_ASCII));
        when(uploads.findAuthorizedUpload(ATTEMPT, SESSION, UPLOAD.uploadId(), NOW))
                .thenReturn(Optional.of(UPLOAD));
        upstream = request -> new GitUpstreamResponse(200, "application/x-git",
                new ByteArrayInputStream(reportStatus("refs/heads/main")), body);

        service().forward(deadlineReceive(body)).body().close();

        verify(uploads).confirmAccepted(ATTEMPT, SESSION, UPLOAD.uploadId());
        verify(evidence).recordPushAccepted(eq(SESSION), anyList(), eq("SUBMIT"), anyLong());
    }

    @Test
    void doesNotForwardAnotherShaOrAnExpiredReservation() {
        upstream = request -> {
            throw new AssertionError("A disallowed ref update must not reach the upstream repository");
        };
        when(uploads.findAuthorizedUpload(ATTEMPT, SESSION, UPLOAD.uploadId(), NOW))
                .thenReturn(Optional.of(UPLOAD));
        byte[] wrongCommit = bytes(pktLine(OLD_SHA + " " + OLD_SHA + " refs/heads/main\n"),
                "0000".getBytes(StandardCharsets.US_ASCII));

        assertThat(failureOf(() -> service().forward(deadlineReceive(wrongCommit))))
                .isEqualTo(GitProxyFailure.ACCESS_DENIED);

        when(uploads.findAuthorizedUpload(ATTEMPT, SESSION, UPLOAD.uploadId(), NOW)).thenReturn(Optional.empty());
        byte[] correctCommit = bytes(pktLine(OLD_SHA + " " + NEW_SHA + " refs/heads/main\n"),
                "0000".getBytes(StandardCharsets.US_ASCII));
        assertThat(failureOf(() -> service().forward(deadlineReceive(correctCommit))))
                .isEqualTo(GitProxyFailure.ACCESS_DENIED);
    }

    @Test
    void recordsAnAcceptedPush() throws IOException {
        byte[] prefix = bytes(pktLine(OLD_SHA + " " + NEW_SHA + " refs/heads/main\n"),
                "0000".getBytes(StandardCharsets.US_ASCII));
        upstream = request -> new GitUpstreamResponse(200, "application/x-git",
                new ByteArrayInputStream(reportStatus("refs/heads/main")), prefix);
        GitForwardCommand command = command(GitService.RECEIVE_PACK, new ByteArrayInputStream(prefix),
                1024L, "AUTO_PERIODIC");

        GitForwardResult result = service().forward(command);

        assertThat(result.status()).isEqualTo(200);
        result.body().close();
        verify(evidence).recordPushAccepted(eq(SESSION), anyList(), eq("AUTO_PERIODIC"), anyLong());
        verify(evidence, never()).recordFetch(any());
    }

    @Test
    void recordsOnlyRefsAcceptedByReportStatusAndMeasuresThePackBody() {
        String rejectedRef = "refs/heads/rejected";
        byte[] commands = bytes(
                pktLine(OLD_SHA + " " + NEW_SHA + " refs/heads/main\n"),
                pktLine(OLD_SHA + " " + NEW_SHA + " " + rejectedRef + "\n"),
                "0000".getBytes(StandardCharsets.US_ASCII));
        byte[] pack = new byte[] {'P', 'A', 'C', 'K', 1, 2, 3};
        byte[] request = bytes(commands, pack);
        upstream = ignored -> new GitUpstreamResponse(200, "application/x-git",
                new ByteArrayInputStream(reportStatusLines("ok refs/heads/main\n",
                        "ng " + rejectedRef + " protected\n")), request, request.length);

        service().forward(command(GitService.RECEIVE_PACK, new ByteArrayInputStream(request),
                request.length, "UNKNOWN"));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<RefUpdate>> updates = ArgumentCaptor.forClass(List.class);
        verify(evidence).recordPushAccepted(eq(SESSION), updates.capture(), eq(null), eq((long) pack.length));
        assertThat(updates.getValue()).extracting(RefUpdate::refName).containsExactly("refs/heads/main");
    }

    @Test
    void failsIndeterminateWhenHttpSuccessHasNoReportStatus() {
        byte[] prefix = bytes(pktLine(OLD_SHA + " " + NEW_SHA + " refs/heads/main\n"),
                "0000".getBytes(StandardCharsets.US_ASCII));
        upstream = ignored -> new GitUpstreamResponse(200, "application/x-git",
                new ByteArrayInputStream(new byte[0]), prefix);

        assertThat(failureOf(() -> service().forward(command(GitService.RECEIVE_PACK,
                new ByteArrayInputStream(prefix), prefix.length, null))))
                .isEqualTo(GitProxyFailure.EVIDENCE_INDETERMINATE);
        verify(evidence).recordPushIndeterminate(eq(SESSION), anyList(), eq("REPORT_STATUS_INCOMPLETE"));
        verify(evidence, never()).recordPushAccepted(any(), anyList(), any(), anyLong());
    }

    @Test
    void relaysTheProbeGitSendsBeforeALargePushWithoutRecordingIt() throws IOException {
        // Git posts a bare flush before streaming a pack larger than http.postBuffer; it updates no ref.
        byte[] probe = "0000".getBytes(StandardCharsets.US_ASCII);
        byte[] answer = new byte[0];
        upstream = ignored -> new GitUpstreamResponse(200, "application/x-git-receive-pack-result",
                new ByteArrayInputStream(answer), probe, probe.length);

        GitForwardResult result = service().forward(command(GitService.RECEIVE_PACK,
                new ByteArrayInputStream(probe), probe.length, null));

        assertThat(result.status()).isEqualTo(200);
        assertThat(result.body().readAllBytes()).isEqualTo(answer);
        verify(evidence, never()).recordPushIndeterminate(any(), anyList(), any());
        verify(evidence, never()).recordPushAccepted(any(), anyList(), any(), anyLong());
    }

    @Test
    void failsIndeterminateWhenTheCapturedCommandSectionHasNoFlush() {
        byte[] prefix = pktLine(OLD_SHA + " " + NEW_SHA + " refs/heads/main\n");
        upstream = ignored -> new GitUpstreamResponse(200, "application/x-git",
                new ByteArrayInputStream(reportStatus("refs/heads/main")), prefix);

        assertThat(failureOf(() -> service().forward(command(GitService.RECEIVE_PACK,
                new ByteArrayInputStream(prefix), prefix.length, null))))
                .isEqualTo(GitProxyFailure.EVIDENCE_INDETERMINATE);
        verify(evidence).recordPushIndeterminate(eq(SESSION), anyList(), eq("REF_UPDATES_INCOMPLETE"));
        verify(evidence, never()).recordPushAccepted(any(), anyList(), any(), anyLong());
    }

    @Test
    void failsIndeterminateWhenReportStatusIsTruncatedAfterAnAcceptedRef() {
        byte[] prefix = bytes(pktLine(OLD_SHA + " " + NEW_SHA + " refs/heads/main\n"),
                "0000".getBytes(StandardCharsets.US_ASCII));
        byte[] truncatedStatus = bytes(pktLine("unpack ok\n"), pktLine("ok refs/heads/main\n"));
        upstream = ignored -> new GitUpstreamResponse(200, "application/x-git",
                new ByteArrayInputStream(truncatedStatus), prefix);

        assertThat(failureOf(() -> service().forward(command(GitService.RECEIVE_PACK,
                new ByteArrayInputStream(prefix), prefix.length, null))))
                .isEqualTo(GitProxyFailure.EVIDENCE_INDETERMINATE);
        verify(evidence).recordPushIndeterminate(eq(SESSION), anyList(), eq("REPORT_STATUS_INCOMPLETE"));
        verify(evidence, never()).recordPushAccepted(any(), anyList(), any(), anyLong());
    }

    @Test
    void journalsAnIndeterminateReceiptWhenReportStatusExceedsTheObservationLimit() {
        byte[] prefix = bytes(pktLine(OLD_SHA + " " + NEW_SHA + " refs/heads/main\n"),
                "0000".getBytes(StandardCharsets.US_ASCII));
        upstream = ignored -> new GitUpstreamResponse(200, "application/x-git",
                new ByteArrayInputStream(new byte[properties.observationBytes() + 1]), prefix);

        assertThat(failureOf(() -> service().forward(command(GitService.RECEIVE_PACK,
                new ByteArrayInputStream(prefix), prefix.length, null))))
                .isEqualTo(GitProxyFailure.EVIDENCE_INDETERMINATE);
        verify(evidence).recordPushIndeterminate(eq(SESSION), anyList(), eq("REPORT_STATUS_UNREADABLE"));
    }

    @Test
    void recordsAFetchForARefAdvertisement() {
        service().forward(command(GitService.INFO_REFS_UPLOAD, null, -1, null));

        verify(evidence).recordFetch(SESSION);
        verify(evidence, never()).recordPushAccepted(any(), anyList(), any(), anyLong());
    }

    @Test
    void aFailingEvidenceWriteReturnsAnExplicitIndeterminateAcceptance() {
        byte[] prefix = bytes(pktLine(OLD_SHA + " " + NEW_SHA + " refs/heads/main\n"),
                "0000".getBytes(StandardCharsets.US_ASCII));
        upstream = request -> new GitUpstreamResponse(200, "application/x-git",
                new ByteArrayInputStream(reportStatus("refs/heads/main")), prefix);
        doThrow(new IllegalStateException("sink down")).when(evidence)
                .recordPushAccepted(any(), anyList(), any(), anyLong());

        assertThat(failureOf(() -> service().forward(command(GitService.RECEIVE_PACK,
                new ByteArrayInputStream(prefix), 1024L, null)))).isEqualTo(GitProxyFailure.EVIDENCE_INDETERMINATE);
    }

    @Test
    void buildsTheUpstreamUrlFromTheMatchedEndpointAndKeepsTheCredentialServerSide() {
        AtomicReference<GitUpstreamRequest> captured = new AtomicReference<>();
        upstream = request -> {
            captured.set(request);
            return new GitUpstreamResponse(200, "application/x-git", new ByteArrayInputStream(new byte[0]),
                    new byte[0]);
        };

        service().forward(command(GitService.INFO_REFS_RECEIVE, null, -1, null));

        assertThat(captured.get().url())
                .isEqualTo("https://git.example/owner/repo.git/info/refs?service=git-receive-pack");
        assertThat(captured.get().authorization()).isEqualTo("Bearer server-side-credential");
        assertThat(captured.get().toString()).doesNotContain("server-side-credential").doesNotContain("git.example");
    }

    @Test
    void propagatesAnUpstreamTransportFailure() {
        upstream = request -> {
            throw new GitProxyException(GitProxyFailure.UPSTREAM_ERROR, "boom");
        };

        assertThatThrownBy(() -> service().forward(command(GitService.UPLOAD_PACK, null, -1, null)))
                .isInstanceOf(GitProxyException.class);
    }

    @Test
    void relaysASourceToASinkWithoutBufferingTheWholeBody() throws IOException {
        byte[] source = new byte[20000];
        for (int index = 0; index < source.length; index++) {
            source[index] = (byte) (index % 251);
        }
        ByteArrayOutputStream sink = new ByteArrayOutputStream();

        GitProxyService.relay(new ByteArrayInputStream(source), sink);

        assertThat(sink.toByteArray()).isEqualTo(source);
    }

    @Test
    void leavesTheAcceptedListEmptyWhenUpstreamReportsAnUnpackFailure() {
        byte[] prefix = bytes(pktLine(OLD_SHA + " " + NEW_SHA + " refs/heads/main\n"),
                "0000".getBytes(StandardCharsets.US_ASCII));
        byte[] status = bytes(pktLine("unpack error\n"), pktLine("ok refs/heads/main\n"),
                "0000".getBytes(StandardCharsets.US_ASCII));
        upstream = request -> new GitUpstreamResponse(200, "application/x-git",
                new ByteArrayInputStream(status), prefix);

        GitForwardResult result = service().forward(command(GitService.RECEIVE_PACK,
                new ByteArrayInputStream(prefix), prefix.length, null));

        assertThat(result.status()).isEqualTo(200);
        verify(evidence, never()).recordPushAccepted(any(), anyList(), any(), anyLong());
    }

    @Test
    void failsIndeterminateWhenTheReceiveStatusBodyCannotBeRead() {
        byte[] prefix = bytes(pktLine(OLD_SHA + " " + NEW_SHA + " refs/heads/main\n"),
                "0000".getBytes(StandardCharsets.US_ASCII));
        upstream = request -> new GitUpstreamResponse(200, "application/x-git",
                new FailingReadInputStream(), prefix);

        assertThat(failureOf(() -> service().forward(command(GitService.RECEIVE_PACK,
                new ByteArrayInputStream(prefix), prefix.length, null))))
                .isEqualTo(GitProxyFailure.EVIDENCE_INDETERMINATE);
        verify(evidence).recordPushIndeterminate(eq(SESSION), anyList(), eq("REPORT_STATUS_UNREADABLE"));
    }

    @Test
    void keepsTheUnreadableStatusCauseSuppressedWhenTheReceiptCannotBeStored() {
        byte[] prefix = bytes(pktLine(OLD_SHA + " " + NEW_SHA + " refs/heads/main\n"),
                "0000".getBytes(StandardCharsets.US_ASCII));
        upstream = request -> new GitUpstreamResponse(200, "application/x-git",
                new FailingReadInputStream(), prefix);
        doThrow(new IllegalStateException("receipt sink down")).when(evidence)
                .recordPushIndeterminate(any(), anyList(), any());

        GitProxyException thrown = org.assertj.core.api.Assertions.catchThrowableOfType(
                () -> service().forward(command(GitService.RECEIVE_PACK, new ByteArrayInputStream(prefix),
                        prefix.length, null)), GitProxyException.class);

        assertThat(thrown.failure()).isEqualTo(GitProxyFailure.EVIDENCE_INDETERMINATE);
        assertThat(thrown.getCause()).isInstanceOf(IllegalStateException.class);
        assertThat(thrown.getCause().getSuppressed()).hasSize(1);
    }

    @Test
    void failsIndeterminateWhenTheFetchReceiptCannotBeStored() {
        doThrow(new IllegalStateException("sink down")).when(evidence).recordFetch(SESSION);

        assertThat(failureOf(() -> service().forward(command(GitService.INFO_REFS_UPLOAD, null, -1, null))))
                .isEqualTo(GitProxyFailure.EVIDENCE_INDETERMINATE);
    }

    @Test
    void discardsAnUpstreamErrorEvenWhenClosingTheBodyFails() {
        FailingCloseInputStream body = new FailingCloseInputStream();
        upstream = request -> new GitUpstreamResponse(500, "text/plain", body, new byte[0]);

        assertThat(failureOf(() -> service().forward(command(GitService.INFO_REFS_UPLOAD, null, -1, null))))
                .isEqualTo(GitProxyFailure.UPSTREAM_ERROR);
        assertThat(body.closed).isTrue();
    }

    /** A stream that reports whether it was closed. */
    private static final class CloseTrackingInputStream extends ByteArrayInputStream {

        private boolean closed;

        private CloseTrackingInputStream(byte[] buffer) {
            super(buffer);
        }

        @Override
        public void close() throws IOException {
            closed = true;
            super.close();
        }
    }

    /** A stream whose every read fails. */
    private static final class FailingReadInputStream extends InputStream {

        @Override
        public int read() throws IOException {
            throw new IOException("the upstream body is broken");
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            throw new IOException("the upstream body is broken");
        }
    }

    /** A stream that reports whether it was closed and always fails to close. */
    private static final class FailingCloseInputStream extends ByteArrayInputStream {

        private boolean closed;

        private FailingCloseInputStream() {
            super(new byte[0]);
        }

        @Override
        public void close() throws IOException {
            closed = true;
            throw new IOException("the body could not be closed");
        }
    }
}
