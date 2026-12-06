package ar.edu.utn.frc.tup.p4.assessment.git.domain;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/** Per-ref accepted status is read from the receive-pack body, never inferred from HTTP 200. */
class GitReceivePackStatusParserTest {

    private final GitReceivePackStatusParser parser = new GitReceivePackStatusParser();

    @Test
    void keepsOnlyRefsReportedAsAccepted() {
        byte[] response = packets("unpack ok\n", "ok refs/heads/main\n",
                "ng refs/heads/other non-fast-forward\n");

        GitReceivePackStatusParser.ReportStatus status = parser.parse(response);

        assertThat(status.reported()).isTrue();
        assertThat(status.complete()).isTrue();
        assertThat(status.unpackOk()).isTrue();
        assertThat(status.acceptedRefs()).containsExactly("refs/heads/main");
        assertThat(status.reportedRefs()).containsExactlyInAnyOrder("refs/heads/main", "refs/heads/other");
    }

    @Test
    void neverAcceptsARefWhenUnpackFailed() {
        GitReceivePackStatusParser.ReportStatus status = parser.parse(
                packets("unpack error Missing blob\n", "ok refs/heads/main\n"));

        assertThat(status.reported()).isTrue();
        assertThat(status.unpackOk()).isFalse();
    }

    @Test
    void readsAReportWrappedInSidebandChannelOne() {
        byte[] nested = packets("unpack ok\n", "ok refs/heads/main\n");
        byte[] sideband = new byte[nested.length + 1];
        sideband[0] = 1;
        System.arraycopy(nested, 0, sideband, 1, nested.length);

        GitReceivePackStatusParser.ReportStatus status = parser.parse(
                join(packet(sideband), "0000".getBytes(StandardCharsets.US_ASCII)));

        assertThat(status.unpackOk()).isTrue();
        assertThat(status.acceptedRefs()).containsExactly("refs/heads/main");
    }

    @Test
    void reportsMissingStatusInsteadOfInventingAcceptance() {
        assertThat(parser.parse(new byte[0]).reported()).isFalse();
    }

    @Test
    void marksATruncatedStatusAsIncompleteEvenAfterAnOkLine() {
        byte[] truncated = join(packet("unpack ok\n".getBytes(StandardCharsets.UTF_8)),
                packet("ok refs/heads/main\n".getBytes(StandardCharsets.UTF_8)));

        GitReceivePackStatusParser.ReportStatus status = parser.parse(truncated);

        assertThat(status.reported()).isTrue();
        assertThat(status.complete()).isFalse();
        assertThat(status.acceptedRefs()).containsExactly("refs/heads/main");
    }

    private static byte[] packets(String... lines) {
        ByteArrayOutputStream result = new ByteArrayOutputStream();
        for (String line : lines) {
            result.writeBytes(packet(line.getBytes(StandardCharsets.UTF_8)));
        }
        result.writeBytes("0000".getBytes(StandardCharsets.US_ASCII));
        return result.toByteArray();
    }

    private static byte[] packet(byte[] payload) {
        byte[] header = String.format("%04x", payload.length + 4).getBytes(StandardCharsets.US_ASCII);
        byte[] packet = new byte[header.length + payload.length];
        System.arraycopy(header, 0, packet, 0, header.length);
        System.arraycopy(payload, 0, packet, header.length, payload.length);
        return packet;
    }

    private static byte[] join(byte[]... values) {
        ByteArrayOutputStream result = new ByteArrayOutputStream();
        for (byte[] value : values) {
            result.writeBytes(value);
        }
        return result.toByteArray();
    }
}
