package ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.github;

import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderTransientException;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.Base64;

/**
 * Exact compare-and-swap ref update over Git Smart HTTP receive-pack. The
 * commit object is created beforehand through the REST API; this class sends
 * only the ref command, an empty pack (or no pack for a delete) and reads the
 * bounded report-status. The provider applies the old-sha check atomically, so
 * a branch that moved to any other commit, including an ancestor of the
 * candidate, is rejected without an overwrite.
 */
final class SmartHttpRefCasClient {

    /** Git's zero sha. */
    private static final String ZERO = "0".repeat(40);

    /** Maximum trusted report-status body. */
    private static final int MAX_REPORT_BYTES = 65_536;

    /** HTTP media type of a Smart HTTP receive-pack request. */
    private static final String RECEIVE_PACK_TYPE = "application/x-git-receive-pack-request";

    /** HTTP media type of a Smart HTTP receive-pack result. */
    private static final String RECEIVE_PACK_RESULT = "application/x-git-receive-pack-result";

    /** HTTP success status. */
    private static final int HTTP_OK = 200;

    /** Maximum payload of one pkt-line. */
    private static final int MAX_PKT_PAYLOAD = 65_520;

    /** Read buffer size of the bounded report reader. */
    private static final int READ_CHUNK = 4096;

    /** Pkt-line fixed overhead. */
    private static final int PKT_OVERHEAD = 4;

    /** HTTP client of the Smart HTTP endpoint. */
    private final HttpClient client;

    /** Request and body deadline. */
    private final Duration timeout;

    SmartHttpRefCasClient(Duration requestTimeout) {
        this.timeout = requestTimeout;
        this.client = HttpClient.newBuilder().connectTimeout(requestTimeout)
                .followRedirects(HttpClient.Redirect.NEVER).build();
    }

    void update(String gitBaseUrl, String repository, String token, String refName,
            String expectedOldSha, String newSha) {
        String oldSha = isZero(expectedOldSha) ? ZERO : expectedOldSha;
        String targetSha = isZero(newSha) ? ZERO : newSha;
        byte[] body = requestBody(oldSha, targetSha, refName);
        String url = gitBaseUrl + "/" + repository + ".git/git-receive-pack";
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(timeout)
                .header("Authorization", basic(token))
                .header("Content-Type", RECEIVE_PACK_TYPE)
                .header("Accept", RECEIVE_PACK_RESULT)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body))
                .build();
        try {
            HttpResponse<java.io.InputStream> response = client.send(request,
                    HttpResponse.BodyHandlers.ofInputStream());
            if (response.statusCode() != HTTP_OK) {
                response.body().close();
                throw new ProviderTransientException(
                        "The exact ref update outcome is unknown (HTTP " + response.statusCode() + ")");
            }
            byte[] report;
            try (java.io.InputStream responseBody = response.body()) {
                report = readWithDeadline(responseBody, timeout);
            }
            GitRefCasReportParser.parse(report, refName);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new ProviderTransientException("The exact ref update was interrupted", interrupted);
        } catch (IOException failure) {
            throw new ProviderTransientException("The exact ref update outcome is unknown", failure);
        }
    }

    private static byte[] requestBody(String oldSha, String newSha, String refName) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        String command = oldSha + " " + newSha + " " + refName + "\0report-status\n";
        writePktLine(out, command.getBytes(StandardCharsets.UTF_8));
        writeAscii(out, "0000");
        if (!ZERO.equals(newSha)) {
            byte[] header = {'P', 'A', 'C', 'K', 0, 0, 0, 2, 0, 0, 0, 0};
            out.writeBytes(header);
            out.writeBytes(sha1(header));
        }
        return out.toByteArray();
    }

    private static void writePktLine(ByteArrayOutputStream out, byte[] payload) {
        int length = payload.length + PKT_OVERHEAD;
        if (length > MAX_PKT_PAYLOAD) {
            throw new IllegalArgumentException("The ref command is too long");
        }
        writeAscii(out, String.format("%04x", length));
        out.writeBytes(payload);
    }

    private static void writeAscii(ByteArrayOutputStream out, String value) {
        out.writeBytes(value.getBytes(StandardCharsets.US_ASCII));
    }

    private static byte[] sha1(byte[] value) {
        try {
            return MessageDigest.getInstance("SHA-1").digest(value);
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("SHA-1 is unavailable", unavailable);
        }
    }

    private static String basic(String token) {
        return "Basic " + Base64.getEncoder().encodeToString(
                ("x-access-token:" + token).getBytes(StandardCharsets.UTF_8));
    }

    @SuppressWarnings("PMD.CloseResource") // shutdownNow avoids close() waiting beyond the body deadline.
    private static byte[] readWithDeadline(java.io.InputStream body, Duration deadline) throws IOException {
        java.util.concurrent.ExecutorService executor = java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor();
        java.util.concurrent.Future<byte[]> read = executor.submit(() -> readBounded(body));
        try {
            return read.get(Math.max(1, deadline.toMillis()), java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (java.util.concurrent.TimeoutException timeout) {
            read.cancel(true);
            throw new ProviderTransientException("The exact ref update report exceeded its deadline", timeout);
        } catch (java.util.concurrent.ExecutionException failure) {
            if (failure.getCause() instanceof IOException) {
                throw new IOException("The exact ref update report read failed", failure);
            }
            if (failure.getCause() instanceof RuntimeException) {
                throw new ProviderTransientException("The exact ref update report read failed", failure);
            }
            throw new ProviderTransientException("The exact ref update report could not be read", failure);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new ProviderTransientException("The exact ref update report read was interrupted", interrupted);
        } finally {
            executor.shutdownNow();
        }
    }

    private static byte[] readBounded(java.io.InputStream body) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] chunk = new byte[READ_CHUNK];
        int read = body.read(chunk);
        while (read >= 0) {
            if (out.size() + read > MAX_REPORT_BYTES) {
                throw new ProviderTransientException("The exact ref update report is too large to trust");
            }
            out.write(chunk, 0, read);
            read = body.read(chunk);
        }
        return out.toByteArray();
    }

    private static boolean isZero(String sha) {
        return sha == null || sha.isBlank() || sha.chars().allMatch(character -> character == '0');
    }
}
