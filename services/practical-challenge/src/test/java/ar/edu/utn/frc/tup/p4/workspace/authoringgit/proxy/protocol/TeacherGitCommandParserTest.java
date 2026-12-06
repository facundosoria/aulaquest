package ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.protocol;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Strict teacher push command parsing and ref policy. */
class TeacherGitCommandParserTest {

    private static final String OLD = "1111111111111111111111111111111111111111";

    private static final String NEW = "2222222222222222222222222222222222222222";

    private final TeacherGitCommandParser parser = new TeacherGitCommandParser();

    @Test
    void acceptsCreateUpdateDeleteForceAndMultiRef() {
        byte[] body = concat(
                packet(OLD + " " + NEW + " refs/heads/main\u0000report-status side-band-64k delete-refs\n"),
                packet(TeacherGitRefPolicy.ZERO_SHA + " " + NEW + " refs/heads/feature/x\n"),
                packet(NEW + " " + TeacherGitRefPolicy.ZERO_SHA + " refs/heads/gone\n"),
                FLUSH,
                "PACKpack".getBytes(StandardCharsets.US_ASCII));

        TeacherGitCommandSection section = parser.parse(body, 10);

        assertThat(section.commands()).hasSize(3);
        assertThat(section.commands().get(0).kind()).isEqualTo(TeacherGitRefKind.UPDATE);
        assertThat(section.commands().get(1).kind()).isEqualTo(TeacherGitRefKind.CREATE);
        assertThat(section.commands().get(2).kind()).isEqualTo(TeacherGitRefKind.DELETE);
        assertThat(section.capabilities()).contains("report-status", "side-band-64k");
        assertThat(section.packPresent()).isTrue();
    }

    @Test
    void acceptsUtf8AndNestedBranchNames() {
        byte[] body = concat(
                packet(OLD + " " + NEW + " refs/heads/tema/ñandú-ü\u0000report-status\n"),
                FLUSH);

        TeacherGitCommandSection section = parser.parse(body, 10);

        assertThat(section.commands().get(0).refName()).isEqualTo("refs/heads/tema/ñandú-ü");
    }

    @Test
    void acceptsTheRealGitFirstLineWithoutALineFeedAndWithALeadingCapabilitySpace() {
        byte[] body = concat(
                packet(OLD + " " + NEW + " refs/heads/main\u0000 report-status-v2 side-band-64k quiet\n"),
                FLUSH);

        TeacherGitCommandSection section = parser.parse(body, 10);

        assertThat(section.commands()).hasSize(1);
        assertThat(section.capabilities()).contains("report-status-v2", "side-band-64k", "quiet");
    }

    @Test
    void rejectsMissingFlush() {
        assertThatThrownBy(() -> parser.parse(packet(OLD + " " + NEW + " refs/heads/main\n"), 10))
                .isInstanceOf(TeacherGitProtocolException.class)
                .hasMessageContaining("incomplete");
    }

    @Test
    void rejectsTruncatedPacket() {
        byte[] full = packet(OLD + " " + NEW + " refs/heads/main\n");
        byte[] cut = java.util.Arrays.copyOf(full, full.length - 2);

        assertThatThrownBy(() -> parser.parse(cut, 10))
                .isInstanceOf(TeacherGitProtocolException.class);
    }

    @Test
    void rejectsDuplicateRefs() {
        byte[] body = concat(
                packet(OLD + " " + NEW + " refs/heads/main\u0000report-status\n"),
                packet(OLD + " " + NEW + " refs/heads/main\n"),
                FLUSH);

        assertThatThrownBy(() -> parser.parse(body, 10))
                .isInstanceOf(TeacherGitProtocolException.class)
                .hasMessageContaining("repeats");
    }

    @Test
    void rejectsNonBranchNamespaces() {
        for (String ref : List.of("refs/tags/v1", "refs/notes/x", "HEAD", "refs/heads/")) {
            byte[] body = concat(packet(OLD + " " + NEW + " " + ref + "\u0000report-status\n"), FLUSH);
            assertThatThrownBy(() -> parser.parse(body, 10))
                    .as(ref)
                    .isInstanceOf(TeacherGitRefPolicyException.class);
        }
    }

    @Test
    void keepsAFramingFailureDistinctFromARefPolicyRefusal() {
        assertThatThrownBy(() -> parser.parse(packet(OLD + " " + NEW + " refs/heads/main\n"), 10))
                .isInstanceOf(TeacherGitProtocolException.class)
                .isNotInstanceOf(TeacherGitRefPolicyException.class);
    }

    @Test
    void requiresReportStatus() {
        byte[] body = concat(packet(OLD + " " + NEW + " refs/heads/main\n"), FLUSH);

        assertThatThrownBy(() -> parser.parse(body, 10))
                .isInstanceOf(TeacherGitProtocolException.class)
                .hasMessageContaining("report-status");
    }

    @Test
    void rejectsSignedPush() {
        byte[] body = concat(
                packet(OLD + " " + NEW + " refs/heads/main\u0000report-status push-cert=nonce\n"),
                FLUSH);

        assertThatThrownBy(() -> parser.parse(body, 10))
                .isInstanceOf(TeacherGitProtocolException.class)
                .hasMessageContaining("Signed");
    }

    @Test
    void rejectsMoreThanTheConfiguredBound() {
        byte[] body = concat(
                packet(OLD + " " + NEW + " refs/heads/a\u0000report-status\n"),
                packet(OLD + " " + NEW + " refs/heads/b\n"),
                FLUSH);

        assertThatThrownBy(() -> parser.parse(body, 1))
                .isInstanceOf(TeacherGitProtocolException.class)
                .hasMessageContaining("too many");
    }

    @Test
    void rejectsCapabilitiesOnLaterLines() {
        byte[] body = concat(
                packet(OLD + " " + NEW + " refs/heads/a\u0000report-status\n"),
                packet(OLD + " " + NEW + " refs/heads/b\u0000side-band-64k\n"),
                FLUSH);

        assertThatThrownBy(() -> parser.parse(body, 10))
                .isInstanceOf(TeacherGitProtocolException.class)
                .hasMessageContaining("first");
    }

    @Test
    void rejectsNoOpAndEmptyCommands() {
        byte[] noOp = concat(packet(OLD + " " + OLD + " refs/heads/a\u0000report-status\n"), FLUSH);
        byte[] empty = FLUSH;

        assertThatThrownBy(() -> parser.parse(noOp, 10)).isInstanceOf(TeacherGitProtocolException.class);
        assertThatThrownBy(() -> parser.parse(empty, 10)).isInstanceOf(TeacherGitProtocolException.class);
    }

    @Test
    void rejectsMixedShaWidths() {
        String sha256 = "a".repeat(64);
        byte[] body = concat(packet(OLD + " " + sha256 + " refs/heads/a\u0000report-status\n"), FLUSH);

        assertThatThrownBy(() -> parser.parse(body, 10)).isInstanceOf(TeacherGitProtocolException.class);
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
