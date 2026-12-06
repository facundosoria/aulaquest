package ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.application;

import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.infrastructure.FileTeacherGitStagingStore;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity.TeacherGitActivityOutcome;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity.TeacherGitActivityReason;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.infrastructure.TeacherGitProperties;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.infrastructure.TeacherGitUpstreamResolver;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.web.TeacherGitService;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefMap;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefReader;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateVersion;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteBusyException;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteCompletion;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteCoordinator;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteLease;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWritePlan;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteIntent;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Orchestration order and Git-compatible outcomes of the teacher proxy. */
class TeacherGitProxyServiceTest {

    private static final String CHALLENGE = "challenge-1";
    private static final String REPOSITORY = "https://github.com/org/challenge-challenge-1-template";
    private static final String OLD = "1111111111111111111111111111111111111111";
    private static final String NEW = "2222222222222222222222222222222222222222";
    private static final String MAIN = "refs/heads/main";
    private static final String ZERO = "0000000000000000000000000000000000000000";

    @TempDir
    Path spool;

    private final TeacherGitUpstreamResolver resolver = mock(TeacherGitUpstreamResolver.class);
    private final TeacherGitUpstreamPort upstream = mock(TeacherGitUpstreamPort.class);
    private final TemplateWriteCoordinator coordinator = mock(TemplateWriteCoordinator.class);
    private final TemplateRefReader refReader = mock(TemplateRefReader.class);
    private TeacherGitProxyService service;
    private TemplateWriteLease lease;

    @BeforeEach
    void setUp() {
        TeacherGitProperties properties = new TeacherGitProperties("https://github.com", 1024, 1024, 10, 1024,
                Duration.ofSeconds(1), Duration.ofMillis(100), spool.toString());
        service = new TeacherGitProxyService(properties, resolver, new FileTeacherGitStagingStore(spool, 1024),
                upstream, coordinator, refReader);
        lease = new TemplateWriteLease(UUID.randomUUID(), CHALLENGE, "operation", "token",
                Instant.now().plusSeconds(30));
        when(resolver.resolve(CHALLENGE, REPOSITORY)).thenReturn(
                new TeacherGitUpstreamRepository("https://github.com/org/repo.git", "Basic secret"));
        when(coordinator.acquire(eq(CHALLENGE), any(), any())).thenReturn(lease);
        when(coordinator.plan(eq(lease), any())).thenReturn(mock(TemplateWritePlan.class));
        when(coordinator.renew(lease)).thenReturn(lease);
        when(coordinator.complete(eq(lease), any())).thenReturn(mock(TemplateVersion.class));
    }

    @Test
    void journalsThenReplaysThenCompletesBeforeReturningSuccess() {
        byte[] body = receiveBody();
        when(refReader.readBranchRefs(CHALLENGE)).thenReturn(map(OLD), map(NEW));
        when(upstream.exchange(any())).thenReturn(response(report("unpack ok\n", "ok " + MAIN + "\n")));

        TeacherGitResult result = service.forward(receive(body));

        assertThat(result.status()).isEqualTo(200);
        assertThat(result.outcome()).isEqualTo(TeacherGitActivityOutcome.SUCCEEDED);
        assertThat(result.reason()).isNull();
        assertThat(read(result)).isEqualTo(new String(report("unpack ok\n", "ok " + MAIN + "\n"), StandardCharsets.UTF_8));
        ArgumentCaptor<TemplateWriteCompletion> completion = ArgumentCaptor.forClass(TemplateWriteCompletion.class);
        verify(coordinator).complete(eq(lease), completion.capture());
        assertThat(completion.getValue().actualRefs().refs()).containsEntry(MAIN, NEW);
        assertThat(completion.getValue().mainCertified()).isFalse();
    }

    @Test
    void rejectsAStaleOldShaBeforeAnyUpstreamWrite() {
        when(refReader.readBranchRefs(CHALLENGE)).thenReturn(map(NEW));

        TeacherGitResult result = service.forward(receive(receiveBody()));

        assertThat(read(result)).contains("ng " + MAIN);
        assertThat(result.outcome()).isEqualTo(TeacherGitActivityOutcome.REJECTED);
        assertThat(result.reason()).isEqualTo(TeacherGitActivityReason.CAS_CONFLICT);
        verify(coordinator).fail(lease, "STALE_REF");
        verify(upstream, never()).exchange(any());
        verify(coordinator, never()).complete(any(), any());
    }

    @Test
    void refusesWhenAnotherWriterHoldsTheChallenge() {
        when(coordinator.acquire(eq(CHALLENGE), any(), any()))
                .thenThrow(new TemplateWriteBusyException("busy"));

        TeacherGitResult result = service.forward(receive(receiveBody()));

        assertThat(read(result)).contains("ng " + MAIN);
        assertThat(result.outcome()).isEqualTo(TeacherGitActivityOutcome.REJECTED);
        assertThat(result.reason()).isEqualTo(TeacherGitActivityReason.CAS_CONFLICT);
        verify(upstream, never()).exchange(any());
    }

    @Test
    void doesNotCompleteWhenTheFreshActualMapContradictsTheReport() {
        when(refReader.readBranchRefs(CHALLENGE)).thenReturn(map(OLD), map(OLD));
        when(upstream.exchange(any())).thenReturn(response(report("unpack ok\n", "ok " + MAIN + "\n")));

        TeacherGitResult result = service.forward(receive(receiveBody()));

        assertThat(read(result)).contains("fatal");
        assertThat(result.outcome()).isEqualTo(TeacherGitActivityOutcome.FAILED);
        assertThat(result.reason()).isEqualTo(TeacherGitActivityReason.UNVERIFIED_RESULT);
        verify(coordinator, never()).complete(any(), any());
    }

    @Test
    void leavesAnIncompleteReportPending() {
        when(refReader.readBranchRefs(CHALLENGE)).thenReturn(map(OLD));
        when(upstream.exchange(any())).thenReturn(response(packet("unpack ok\n")));

        TeacherGitResult result = service.forward(receive(receiveBody()));

        assertThat(read(result)).contains("fatal");
        assertThat(result.outcome()).isEqualTo(TeacherGitActivityOutcome.FAILED);
        assertThat(result.reason()).isEqualTo(TeacherGitActivityReason.UNVERIFIED_RESULT);
        verify(coordinator, never()).complete(any(), any());
        verify(coordinator, never()).fail(any(), any());
    }

    @Test
    void finalizesAProvenAllRejectedPushWithoutAFreshRefRead() {
        when(refReader.readBranchRefs(CHALLENGE)).thenReturn(map(OLD))
                .thenThrow(new IllegalStateException("The provider is temporarily unavailable"));
        when(upstream.exchange(any())).thenReturn(response(report("unpack ok\n", "ng " + MAIN + " denied\n")));

        TeacherGitResult result = service.forward(receive(receiveBody()));

        assertThat(read(result)).contains("ng " + MAIN);
        assertThat(result.outcome()).isEqualTo(TeacherGitActivityOutcome.REJECTED);
        assertThat(result.reason()).isEqualTo(TeacherGitActivityReason.UPSTREAM);
        verify(coordinator).fail(lease, "UPSTREAM_REJECTED");
        verify(coordinator, never()).complete(any(), any());
        verify(refReader).readBranchRefs(CHALLENGE);
    }

    @Test
    void finalizesACompleteUnpackFailureEvenWhenARefStatusClaimsSuccess() {
        when(refReader.readBranchRefs(CHALLENGE)).thenReturn(map(OLD));
        when(upstream.exchange(any())).thenReturn(response(report(
                "unpack error missing blob\n", "ok " + MAIN + "\n")));

        TeacherGitResult result = service.forward(receive(receiveBody()));

        assertThat(result.status()).isEqualTo(200);
        assertThat(read(result)).contains("fatal");
        assertThat(result.outcome()).isEqualTo(TeacherGitActivityOutcome.FAILED);
        assertThat(result.reason()).isEqualTo(TeacherGitActivityReason.UPSTREAM);
        verify(coordinator).fail(lease, "UPSTREAM_UNPACK_FAILED");
        verify(coordinator, never()).complete(any(), any());
        verify(refReader).readBranchRefs(CHALLENGE);
    }

    @Test
    void leavesAStalledReportPendingAndCleansUp() {
        when(refReader.readBranchRefs(CHALLENGE)).thenReturn(map(OLD));
        when(upstream.exchange(any())).thenReturn(response(new java.io.InputStream() {
            @Override
            public int read() throws java.io.IOException {
                try {
                    Thread.sleep(500);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
                return -1;
            }
        }));

        TeacherGitResult result = service.forward(receive(receiveBody()));

        assertThat(read(result)).contains("fatal");
        verify(coordinator, never()).complete(any(), any());
        verify(coordinator, never()).fail(any(), any());
    }

    @Test
    void wrapsAnUpstreamErrorPacketForASidebandClient() {
        when(refReader.readBranchRefs(CHALLENGE)).thenReturn(map(OLD));
        when(upstream.exchange(any())).thenReturn(response(packet("ERR access denied\n")));

        TeacherGitResult result = service.forward(receive(receiveBody()));

        String answer = read(result);
        assertThat(answer).doesNotContain("ERR access denied");
        assertThat(answer).contains("fatal");
        assertThat(result.outcome()).isEqualTo(TeacherGitActivityOutcome.FAILED);
        assertThat(result.reason()).isEqualTo(TeacherGitActivityReason.UPSTREAM);
    }

    @Test
    void refusesAnUpstreamRedirectWithoutTouchingTheVersion() {
        when(refReader.readBranchRefs(CHALLENGE)).thenReturn(map(OLD));
        when(upstream.exchange(any())).thenReturn(new TeacherGitUpstreamResponse(302,
                "text/plain", new ByteArrayInputStream(new byte[0])));

        TeacherGitResult result = service.forward(receive(receiveBody()));

        assertThat(read(result)).contains("fatal");
        verify(coordinator, never()).complete(any(), any());
        verify(coordinator, never()).fail(any(), any());
    }

    @Test
    void refusesAnOversizedDeclaredBodyBeforeAcquiring() {
        TeacherGitResult result = service.forward(new TeacherGitCommand(CHALLENGE, REPOSITORY,
                TeacherGitService.RECEIVE_PACK, new ByteArrayInputStream(new byte[2000]), 2000,
                "application/x-git-receive-pack-request", null, null));

        assertThat(result.status()).isEqualTo(413);
        assertThat(result.outcome()).isEqualTo(TeacherGitActivityOutcome.REJECTED);
        assertThat(result.reason()).isEqualTo(TeacherGitActivityReason.INVALID_PROTOCOL);
        verify(coordinator, never()).acquire(any(), any(), any());
    }

    @Test
    void refusesToDeleteTheTestsBranchBeforeTakingTheGuard() {
        byte[] body = concat(packet(OLD + " " + ZERO + " refs/heads/tests\u0000report-status side-band-64k\n"), FLUSH);

        TeacherGitResult result = service.forward(receive(body));

        assertThat(result.status()).isEqualTo(200);
        assertThat(read(result)).contains("ng refs/heads/tests").contains("no se pueden borrar");
        assertThat(result.outcome()).isEqualTo(TeacherGitActivityOutcome.REJECTED);
        assertThat(result.reason()).isEqualTo(TeacherGitActivityReason.REF_POLICY);
        verify(coordinator, never()).acquire(any(), any(), any());
        verify(upstream, never()).exchange(any());
    }

    @Test
    void refusesTheWholePushWhenOneCommandDeletesMain() {
        byte[] body = concat(
                packet(OLD + " " + NEW + " refs/heads/feature/keep\u0000report-status side-band-64k\n"),
                packet(OLD + " " + ZERO + " " + MAIN + "\n"), FLUSH);

        TeacherGitResult result = service.forward(receive(body));

        assertThat(read(result)).contains("ng refs/heads/feature/keep").contains("ng " + MAIN);
        assertThat(result.reason()).isEqualTo(TeacherGitActivityReason.REF_POLICY);
        verify(coordinator, never()).acquire(any(), any(), any());
        verify(upstream, never()).exchange(any());
    }

    @Test
    void stillAllowsDeletingAFeatureBranch() {
        byte[] body = concat(packet(OLD + " " + ZERO + " refs/heads/feature/old\u0000report-status\n"), FLUSH);
        when(refReader.readBranchRefs(CHALLENGE)).thenReturn(
                new TemplateRefMap(Map.of("refs/heads/feature/old", OLD)), new TemplateRefMap(Map.of()));
        when(upstream.exchange(any())).thenReturn(
                response(report("unpack ok\n", "ok refs/heads/feature/old\n")));

        TeacherGitResult result = service.forward(receive(body));

        assertThat(result.outcome()).isEqualTo(TeacherGitActivityOutcome.SUCCEEDED);
        verify(upstream).exchange(any());
    }

    @Test
    void recordsARefPolicyRejectionWithoutChangingTheGitAnswer() {
        byte[] body = concat(packet(OLD + " " + NEW + " refs/tags/v1\u0000report-status\n"), FLUSH);

        TeacherGitResult result = service.forward(receive(body));

        assertThat(result.status()).isEqualTo(400);
        assertThat(result.contentType()).isEqualTo("text/plain; charset=UTF-8");
        assertThat(read(result)).isEqualTo("Only branches under refs/heads are accepted");
        assertThat(result.outcome()).isEqualTo(TeacherGitActivityOutcome.REJECTED);
        assertThat(result.reason()).isEqualTo(TeacherGitActivityReason.REF_POLICY);
        verify(coordinator, never()).acquire(any(), any(), any());
        verify(upstream, never()).exchange(any());
    }

    @Test
    void keepsAMalformedCommandSectionAsInvalidProtocol() {
        byte[] full = packet(OLD + " " + NEW + " refs/heads/main\u0000report-status\n");
        byte[] truncated = java.util.Arrays.copyOf(full, full.length - 2);

        TeacherGitResult result = service.forward(receive(truncated));

        assertThat(result.status()).isEqualTo(400);
        assertThat(result.outcome()).isEqualTo(TeacherGitActivityOutcome.REJECTED);
        assertThat(result.reason()).isEqualTo(TeacherGitActivityReason.INVALID_PROTOCOL);
        verify(coordinator, never()).acquire(any(), any(), any());
        verify(upstream, never()).exchange(any());
    }

    @Test
    void relaysAFetchResponse() {
        when(upstream.exchange(any())).thenReturn(new TeacherGitUpstreamResponse(200,
                "application/x-git-upload-pack-result", new ByteArrayInputStream("pack".getBytes(
                        StandardCharsets.UTF_8))));

        TeacherGitResult result = service.forward(new TeacherGitCommand(CHALLENGE, REPOSITORY,
                TeacherGitService.UPLOAD_PACK, new ByteArrayInputStream(new byte[0]), 0,
                "application/x-git-upload-pack-request", null, null));

        assertThat(result.status()).isEqualTo(200);
        assertThat(result.outcome()).isEqualTo(TeacherGitActivityOutcome.SUCCEEDED);
        assertThat(result.reason()).isNull();
        assertThat(read(result)).isEqualTo("pack");
    }

    private TeacherGitCommand receive(byte[] body) {
        return new TeacherGitCommand(CHALLENGE, REPOSITORY, TeacherGitService.RECEIVE_PACK,
                new ByteArrayInputStream(body), body.length, "application/x-git-receive-pack-request", null, null);
    }

    private static byte[] receiveBody() {
        return concat(packet(OLD + " " + NEW + " " + MAIN + "\u0000report-status side-band-64k\n"), FLUSH);
    }

    private static TemplateRefMap map(String sha) {
        return new TemplateRefMap(Map.of(MAIN, sha));
    }

    private static TeacherGitUpstreamResponse response(byte[] body) {
        return new TeacherGitUpstreamResponse(200, "application/x-git-receive-pack-result",
                new ByteArrayInputStream(body));
    }

    private static TeacherGitUpstreamResponse response(InputStream body) {
        return new TeacherGitUpstreamResponse(200, "application/x-git-receive-pack-result", body);
    }

    private static byte[] report(String... lines) {
        ByteArrayOutputStream result = new ByteArrayOutputStream();
        for (String line : lines) {
            result.writeBytes(packet(line));
        }
        result.writeBytes(FLUSH);
        return result.toByteArray();
    }

    private static String read(TeacherGitResult result) {
        try (InputStream body = result.body()) {
            return new String(body.readAllBytes(), StandardCharsets.UTF_8);
        } catch (java.io.IOException failure) {
            throw new IllegalStateException(failure);
        }
    }

    private static byte[] packet(String payload) {
        byte[] bytes = payload.getBytes(StandardCharsets.UTF_8);
        return concat(String.format("%04x", bytes.length + 4).getBytes(StandardCharsets.US_ASCII), bytes);
    }

    private static byte[] concat(byte[]... parts) {
        ByteArrayOutputStream result = new ByteArrayOutputStream();
        for (byte[] part : parts) {
            result.writeBytes(part);
        }
        return result.toByteArray();
    }

    /** Flush pkt-line. */
    private static final byte[] FLUSH = {'0', '0', '0', '0'};
}
