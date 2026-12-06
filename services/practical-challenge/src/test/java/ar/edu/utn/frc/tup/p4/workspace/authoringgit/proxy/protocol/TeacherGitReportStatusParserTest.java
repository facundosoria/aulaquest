package ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.protocol;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Strict receive-pack report-status parsing. */
class TeacherGitReportStatusParserTest {

    private static final String MAIN = "refs/heads/main";

    private static final String OTHER = "refs/heads/other";

    private final TeacherGitReportStatusParser parser = new TeacherGitReportStatusParser();

    @Test
    void readsADirectCompleteReport() {
        TeacherGitReportStatus status = parser.parse(packets("unpack ok\n", "ok " + MAIN + "\n",
                "ng " + OTHER + " non-fast-forward\n"));

        assertThat(status.complete()).isTrue();
        assertThat(status.unpackOk()).isTrue();
        assertThat(status.acceptedRefs()).containsExactly(MAIN);
        assertThat(status.rejectedRefs()).containsExactly(OTHER);
        assertThat(status.provesReported(List.of(MAIN, OTHER))).isTrue();
    }

    @Test
    void readsASidebandWrappedReport() {
        byte[] nested = packets("unpack ok\n", "ok " + MAIN + "\n");
        TeacherGitReportStatus status = parser.parse(sideband(nested));

        assertThat(status.complete()).isTrue();
        assertThat(status.unpackOk()).isTrue();
        assertThat(status.acceptedRefs()).containsExactly(MAIN);
    }

    @Test
    void treatsUnpackFailureAsDefinitiveZeroAccepted() {
        TeacherGitReportStatus status = parser.parse(packets("unpack error missing blob\n", "ok " + MAIN + "\n"));

        assertThat(status.definitivelyRejected()).isTrue();
        assertThat(status.provesReported(List.of(MAIN))).isFalse();
        assertThat(status.provesAllRejected(List.of(MAIN))).isFalse();
    }

    @Test
    void readsAnAllRejectedReport() {
        TeacherGitReportStatus status = parser.parse(packets("unpack ok\n", "ng " + MAIN + " denied\n"));

        assertThat(status.provesAllRejected(List.of(MAIN))).isTrue();
        assertThat(status.acceptedRefs()).isEmpty();
    }

    @Test
    void preservesValidUnicodeWhitespaceInAcceptedAndRejectedBranchNames() {
        String accepted = "refs/heads/topic\u2003";
        String rejected = "refs/heads/topic\u2003/other";
        TeacherGitReportStatus status = parser.parse(packets("unpack ok\n",
                "ok " + accepted + "\n", "ng " + rejected + " denied\n"));

        assertThat(status.provesReported(List.of(accepted, rejected))).isTrue();
        assertThat(status.acceptedRefs()).containsExactly(accepted);
        assertThat(status.rejectedRefs()).containsExactly(rejected);
    }

    @Test
    void doesNotAcceptAMissingStatus() {
        assertThat(parser.parse(new byte[0]).provesReported(List.of(MAIN))).isFalse();
    }

    @Test
    void marksTruncatedFramingAsUnknown() {
        TeacherGitReportStatus status = parser.parse(concat(packet("unpack ok\n"), packet("ok " + MAIN + "\n")));

        assertThat(status.complete()).isFalse();
        assertThat(status.provesReported(List.of(MAIN))).isFalse();
    }

    @Test
    void marksAStatusForAnUnknownRefAsUnknown() {
        TeacherGitReportStatus status = parser.parse(packets("unpack ok\n", "ok refs/heads/foreign\n"));

        assertThat(status.provesReported(List.of(MAIN))).isFalse();
    }

    @Test
    void readsAFatalSidebandMessageAsUnknownNotZeroApplied() {
        byte[] fatal = new byte[fatalText().length + 1];
        fatal[0] = 3;
        System.arraycopy(fatalText(), 0, fatal, 1, fatalText().length);

        TeacherGitReportStatus status = parser.parse(concat(packet(fatal), "0000".getBytes(StandardCharsets.US_ASCII)));

        assertThat(status.fatalMessage()).contains("denied");
        assertThat(status.definitivelyRejected()).isFalse();
        assertThat(status.provesReported(List.of(MAIN))).isFalse();
    }

    @Test
    void rejectsTrailingBytesAfterTheFlush() {
        TeacherGitReportStatus status = parser.parse(concat(packets("unpack ok\n", "ok " + MAIN + "\n"),
                "junk".getBytes(StandardCharsets.UTF_8)));

        assertThat(status.complete()).isFalse();
        assertThat(status.provesReported(List.of(MAIN))).isFalse();
    }

    @Test
    void rejectsMixedDirectAndSidebandFraming() {
        byte[] direct = packet("unpack ok\n");
        byte[] sideband = packet(new byte[]{1, 'o', 'k'});
        TeacherGitReportStatus status = parser.parse(concat(direct, sideband,
                "0000".getBytes(StandardCharsets.US_ASCII)));

        assertThat(status.provesReported(List.of(MAIN))).isFalse();
    }

    @Test
    void rejectsAnOkLineWithTrailingGarbage() {
        TeacherGitReportStatus status = parser.parse(packets("unpack ok\n", "ok " + MAIN + " garbage\n"));

        assertThat(status.provesReported(List.of(MAIN))).isFalse();
    }

    @Test
    void rejectsANgLineWithoutAReason() {
        TeacherGitReportStatus status = parser.parse(packets("unpack ok\n", "ng " + MAIN + "\n"));

        assertThat(status.provesReported(List.of(MAIN))).isFalse();
    }

    @Test
    void rejectsAnOptionBeforeAnyStatusLine() {
        TeacherGitReportStatus status = parser.parse(packets("unpack ok\n", "option forced-update\n"));

        assertThat(status.provesReported(List.of(MAIN))).isFalse();
    }

    @Test
    void readsPacketBoundariesWithoutLineFeeds() {
        TeacherGitReportStatus status = parser.parse(concat(packet("unpack ok"),
                packet("ok " + MAIN), "0000".getBytes(StandardCharsets.US_ASCII)));

        assertThat(status.provesReported(List.of(MAIN))).isTrue();
    }

    @Test
    void readsAnErrorPacketAsAKnownRejection() {
        TeacherGitReportStatus status = parser.parse(packet("ERR access denied\n"));

        assertThat(status.errorPacket()).isTrue();
        assertThat(status.definitivelyRejected()).isFalse();
    }

    private static byte[] fatalText() {
        return "fatal: denied\n".getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] packets(String... lines) {
        ByteArrayOutputStream result = new ByteArrayOutputStream();
        for (String line : lines) {
            result.writeBytes(packet(line));
        }
        result.writeBytes("0000".getBytes(StandardCharsets.US_ASCII));
        return result.toByteArray();
    }

    private static byte[] sideband(byte[] nested) {
        byte[] payload = new byte[nested.length + 1];
        payload[0] = 1;
        System.arraycopy(nested, 0, payload, 1, nested.length);
        return concat(packet(payload), "0000".getBytes(StandardCharsets.US_ASCII));
    }

    private static byte[] concat(byte[]... parts) {
        ByteArrayOutputStream result = new ByteArrayOutputStream();
        for (byte[] part : parts) {
            result.writeBytes(part);
        }
        return result.toByteArray();
    }

    private static byte[] packet(String text) {
        return packet(text.getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] packet(byte[] payload) {
        String header = String.format("%04x", payload.length + 4);
        byte[] packet = new byte[header.length() + payload.length];
        System.arraycopy(header.getBytes(StandardCharsets.US_ASCII), 0, packet, 0, header.length());
        System.arraycopy(payload, 0, packet, header.length(), payload.length);
        return packet;
    }
}
