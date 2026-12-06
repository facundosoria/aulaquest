package ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.prereceive;

import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.application.TeacherGitUpstreamPort;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.application.TeacherGitUpstreamRepository;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.application.TeacherGitUpstreamRequest;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.application.TeacherGitUpstreamResponse;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.web.TeacherGitHttpStatus;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.web.TeacherGitService;

import java.io.ByteArrayOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Asks the upstream for the objects at the tips of the branches it has now, so a thin pack (one whose deltas refer to
 * objects the provider already holds) can be completed. It goes through the same port as every other upstream call, so
 * the canonical host, the server-side credential and the timeouts are the ones the proxy already uses, and nothing is
 * derived from the request of the client. The request asks for the tip commits only ({@code deepen 1}): a thin pack is
 * built against the trees of the tips, and a template is small.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.CloseResource", "PMD.PreserveStackTrace",
        "PMD.AvoidInstantiatingObjectsInLoops"})
final class UpstreamBaseFetcher {

    /** Content type of an upload-pack request. */
    private static final String REQUEST_TYPE = "application/x-git-upload-pack-request";

    /** Content type of an upload-pack answer. */
    private static final String RESULT_TYPE = "application/x-git-upload-pack-result";

    /** Digits of the length of a pkt-line. */
    private static final int LENGTH_DIGITS = 4;

    /** Radix of the length of a pkt-line. */
    private static final int HEX = 16;

    /** Largest pkt-line payload, per the protocol. */
    private static final int MAX_PACKET = 65520;

    /** Capabilities asked of the server. */
    private static final String CAPABILITIES = " shallow no-progress ofs-delta agent=teacher-proxy";

    /** The upstream transport. */
    private final TeacherGitUpstreamPort upstream;

    /**
     * Creates the fetcher.
     * @param upstreamPort the upstream transport
     */
    UpstreamBaseFetcher(TeacherGitUpstreamPort upstreamPort) {
        this.upstream = upstreamPort;
    }

    /**
     * Fetches the objects of some commits.
     * @param repository the canonical upstream repository
     * @param shas the commits to fetch, usually the tips of main and tests
     * @param maxBytes most bytes of pack read
     * @param opened told about the raw answer body as soon as the upstream answers, so a caller that gives up (the
     *        validation deadline) can close it from another thread and unblock a read that is stalled
     * @return a stream positioned at the first byte of the pack, to be closed; null when there is nothing to fetch
     * @throws IOException when the upstream refuses, answers something unexpected or is unreachable
     */
    InputStream fetch(TeacherGitUpstreamRepository repository, Collection<String> shas, long maxBytes,
            Consumer<InputStream> opened) throws IOException {
        Set<String> wanted = new LinkedHashSet<>(shas);
        if (wanted.isEmpty()) {
            return null;
        }
        byte[] request = request(wanted);
        TeacherGitUpstreamResponse response = upstream.exchange(new TeacherGitUpstreamRequest(
                TeacherGitService.UPLOAD_PACK.httpMethod(), repository.gitUrl()
                        + TeacherGitService.UPLOAD_PACK.smartSuffix(),
                Map.of("Content-Type", REQUEST_TYPE, "Accept", RESULT_TYPE),
                new java.io.ByteArrayInputStream(request), request.length, repository.authorization()));
        if (response.status() >= TeacherGitHttpStatus.FIRST_NON_SUCCESS) {
            response.body().close();
            throw new IOException("the upstream refused to serve the current tips");
        }
        InputStream body = response.body();
        opened.accept(body);
        try {
            skipNegotiation(body);
        } catch (IOException | RuntimeException failure) {
            body.close();
            throw failure;
        }
        return new Bounded(body, maxBytes);
    }

    private static byte[] request(Set<String> wanted) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        boolean first = true;
        for (String sha : wanted) {
            packet(out, "want " + sha + (first ? CAPABILITIES : "") + "\n");
            first = false;
        }
        packet(out, "deepen 1\n");
        out.writeBytes("0000".getBytes(StandardCharsets.US_ASCII));
        packet(out, "done\n");
        return out.toByteArray();
    }

    private static void packet(ByteArrayOutputStream out, String text) {
        byte[] payload = text.getBytes(StandardCharsets.US_ASCII);
        out.writeBytes(String.format("%04x", payload.length + LENGTH_DIGITS).getBytes(StandardCharsets.US_ASCII));
        out.writeBytes(payload);
    }

    // La respuesta es: líneas "shallow ..." y un flush (por el deepen), luego "NAK" y recién ahí el pack crudo.
    private static void skipNegotiation(InputStream body) throws IOException {
        while (true) {
            byte[] length = body.readNBytes(LENGTH_DIGITS);
            if (length.length < LENGTH_DIGITS) {
                throw new IOException("the upstream answer ended before the pack");
            }
            int size = parseLength(length);
            if (size == 0) {
                continue;
            }
            if (size < LENGTH_DIGITS || size > MAX_PACKET) {
                throw new IOException("the upstream answer is not a Git answer");
            }
            String line = new String(body.readNBytes(size - LENGTH_DIGITS), StandardCharsets.US_ASCII);
            if (line.startsWith("ERR ")) {
                throw new IOException("the upstream refused to serve the current tips");
            }
            if (line.startsWith("NAK") || line.startsWith("ACK")) {
                return;
            }
        }
    }

    private static int parseLength(byte[] digits) throws IOException {
        try {
            return Integer.parseInt(new String(digits, StandardCharsets.US_ASCII), HEX);
        } catch (NumberFormatException notHex) {
            throw new IOException("the upstream answer is not a Git answer");
        }
    }

    /** Refuses to read more than a bound. */
    private static final class Bounded extends FilterInputStream {

        /** Bytes still allowed. */
        private long remaining;

        Bounded(InputStream source, long maxBytes) {
            super(source);
            this.remaining = maxBytes;
        }

        @Override
        public int read() throws IOException {
            int value = super.read();
            if (value >= 0) {
                spend(1);
            }
            return value;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            int read = super.read(buffer, offset, length);
            if (read > 0) {
                spend(read);
            }
            return read;
        }

        private void spend(int bytes) throws IOException {
            remaining -= bytes;
            if (remaining < 0) {
                throw new IOException("the upstream answer is larger than the bound");
            }
        }
    }
}
