package ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.github;

import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderTransientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SmartHttpRefCasClientReportTest {
    private static final String REF = "refs/heads/main";
    private HttpServer server;
    private volatile byte[] report;
    private volatile boolean stall;
    private volatile int status;
    private final CountDownLatch release = new CountDownLatch(1);
    private java.util.concurrent.ExecutorService handlers;

    @BeforeEach
    void start() throws Exception {
        status = 200;
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        handlers = Executors.newVirtualThreadPerTaskExecutor();
        server.setExecutor(handlers);
        server.createContext("/org/repo.git/git-receive-pack", exchange -> {
            try (exchange) {
                exchange.getRequestBody().readAllBytes();
                exchange.getResponseHeaders().set("Content-Type", "application/x-git-receive-pack-result");
                exchange.sendResponseHeaders(status, stall ? 0 : report.length);
                if (stall) {
                    exchange.getResponseBody().write('0');
                    exchange.getResponseBody().flush();
                    try {
                        release.await(5, TimeUnit.SECONDS);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                    }
                } else {
                    exchange.getResponseBody().write(report);
                }
            }
        });
        server.start();
    }

    @AfterEach
    void stop() {
        release.countDown();
        server.stop(0);
        handlers.shutdownNow();
    }

    @Test
    void acceptsOnlyACompleteReportForTheRequestedRef() {
        report = response("unpack ok\n", "ok " + REF + "\n");
        assertThatCode(() -> update(REF)).doesNotThrowAnyException();
    }

    @Test
    void acceptsTheReportGitHubSendsWithASecondFlushPacket() {
        // Captured from github.com git-receive-pack: the report is followed by two flush packets.
        byte[] single = response("unpack ok\n", "ok " + REF + "\n");
        report = java.util.Arrays.copyOf(single, single.length + 4);
        java.util.Arrays.fill(report, single.length, report.length, (byte) '0');
        assertThatCode(() -> update(REF)).doesNotThrowAnyException();
    }

    @Test
    void onlyWholeFlushPacketsMayFollowTheReport() {
        byte[] complete = response("unpack ok\n", "ok " + REF + "\n");
        report = java.util.Arrays.copyOf(complete, complete.length + 2);
        java.util.Arrays.fill(report, complete.length, report.length, (byte) '0');
        assertUnknown();
        report = java.util.Arrays.copyOf(complete, complete.length + 8);
        java.util.Arrays.fill(report, complete.length, report.length, (byte) '0');
        report[complete.length + 7] = '1';
        assertUnknown();
    }

    @Test
    void malformedLengthIsAnUnknownOutcome() {
        report = response("unpack ok\n", "ok " + REF + "\n");
        report[0] = '+';
        assertUnknown();
    }

    @Test
    void invalidUtf8CannotBeReplacedIntoTheExpectedRef() {
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        line.writeBytes("ok refs/heads/".getBytes(StandardCharsets.UTF_8));
        line.write(0xc0);
        line.write('\n');
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.writeBytes(pkt("unpack ok\n".getBytes(StandardCharsets.UTF_8)));
        body.writeBytes(pkt(line.toByteArray()));
        body.writeBytes("0000".getBytes(StandardCharsets.US_ASCII));
        report = body.toByteArray();
        assertThatThrownBy(() -> update("refs/heads/\ufffd")).isInstanceOf(ProviderTransientException.class);
    }

    @Test
    void missingFlushAndTrailingDataAreUnknownOutcomes() {
        byte[] complete = response("unpack ok\n", "ok " + REF + "\n");
        report = java.util.Arrays.copyOf(complete, complete.length - 4);
        assertUnknown();
        report = java.util.Arrays.copyOf(complete, complete.length + 1);
        assertUnknown();
    }

    @Test
    void wrongRefAndDuplicateStatusesAreUnknownOutcomes() {
        report = response("unpack ok\n", "ok refs/heads/other\n");
        assertUnknown();
        report = response("unpack ok\n", "ok " + REF + "\n", "ok " + REF + "\n");
        assertUnknown();
    }

    @Test
    void rejectionIsDefinitiveOnlyAfterTheWholeReportIsValidated() {
        report = response("unpack ok\n", "ng " + REF + " stale\n");
        assertThatThrownBy(() -> update(REF)).isInstanceOf(RepositoryConflictException.class);
        report = java.util.Arrays.copyOf(report, report.length - 4);
        assertUnknown();
    }

    @Test
    void oversizedAndNonSuccessResponsesStayUnknown() {
        report = new byte[65_537];
        assertUnknown();
        report = response("unpack ok\n", "ok " + REF + "\n");
        status = 503;
        assertUnknown();
    }

    @Test
    @org.junit.jupiter.api.Timeout(5)
    void stalledBodyCannotOutliveItsDeadline() {
        stall = true;
        assertUnknown();
    }

    private void assertUnknown() {
        assertThatThrownBy(() -> update(REF)).isInstanceOf(ProviderTransientException.class);
    }

    private void update(String ref) {
        new SmartHttpRefCasClient(Duration.ofSeconds(1)).update(
                "http://127.0.0.1:" + server.getAddress().getPort(), "org/repo", "test-only-token", ref,
                "a".repeat(40), "b".repeat(40));
    }

    private static byte[] response(String... lines) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (String line : lines) {
            out.writeBytes(pkt(line.getBytes(StandardCharsets.UTF_8)));
        }
        out.writeBytes("0000".getBytes(StandardCharsets.US_ASCII));
        return out.toByteArray();
    }

    private static byte[] pkt(byte[] line) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(String.format("%04x", line.length + 4).getBytes(StandardCharsets.US_ASCII));
        out.writeBytes(line);
        return out.toByteArray();
    }
}
