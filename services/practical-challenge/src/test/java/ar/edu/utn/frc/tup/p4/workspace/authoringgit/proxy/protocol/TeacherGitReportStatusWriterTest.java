package ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.protocol;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Git-compatible synthetic refusals. */
class TeacherGitReportStatusWriterTest {

    private final TeacherGitReportStatusParser parser = new TeacherGitReportStatusParser();

    @Test
    void writesADirectAllRejectedReport() {
        byte[] body = TeacherGitReportStatusWriter.rejection(List.of("refs/heads/main"), "stale", false);

        TeacherGitReportStatus status = parser.parse(body);

        assertThat(status.provesAllRejected(List.of("refs/heads/main"))).isTrue();
        assertThat(new String(body, StandardCharsets.UTF_8)).contains("ng refs/heads/main");
    }

    @Test
    void writesASidebandAllRejectedReport() {
        byte[] body = TeacherGitReportStatusWriter.rejection(List.of("refs/heads/main"), "stale", true);

        TeacherGitReportStatus status = parser.parse(body);

        assertThat(status.provesAllRejected(List.of("refs/heads/main"))).isTrue();
    }

    @Test
    void aRefusalWithMessagesPutsThemOnChannelTwoBeforeTheReport() {
        byte[] body = TeacherGitReportStatusWriter.rejection(List.of("refs/heads/main"), "template validation failed",
                List.of("Template validation failed (1 error)", "  INV-005 main node_modules: x"), true);

        String text = new String(body, StandardCharsets.UTF_8);
        assertThat(body[4]).as("first packet is a message").isEqualTo((byte) 2);
        assertThat(text).contains("Template validation failed (1 error)").contains("INV-005 main node_modules")
                .contains("ng refs/heads/main");
        assertThat(text.indexOf("INV-005")).isLessThan(text.indexOf("ng refs/heads/main"));
        assertThat(parser.parse(body).provesAllRejected(List.of("refs/heads/main"))).isTrue();
    }

    @Test
    void aRefusalWithMessagesForAClientWithoutSidebandKeepsOnlyTheSummary() {
        byte[] body = TeacherGitReportStatusWriter.rejection(List.of("refs/heads/main"), "template validation failed",
                List.of("a line the client cannot show"), false);

        assertThat(new String(body, StandardCharsets.UTF_8)).contains("template validation failed")
                .doesNotContain("a line the client cannot show");
        assertThat(parser.parse(body).provesAllRejected(List.of("refs/heads/main"))).isTrue();
    }

    @Test
    void noticesAreEmptyWithoutSidebandAndNeverBreakALine() {
        assertThat(TeacherGitReportStatusWriter.notice(List.of("x"), false)).isEmpty();
        byte[] notice = TeacherGitReportStatusWriter.notice(List.of("first\nsecond"), true);

        assertThat(new String(notice, StandardCharsets.UTF_8)).contains("first second\n").doesNotContain("first\nsecond");
        assertThat(TeacherGitReportStatusWriter.concat(new byte[0], new byte[] {1})).containsExactly(1);
    }

    @Test
    void writesAnErrorPacketForUnparseableRequests() {
        byte[] body = TeacherGitReportStatusWriter.error("bad pkt-line");

        assertThat(parser.parse(body).errorPacket()).isTrue();
        assertThat(new String(body, StandardCharsets.UTF_8)).doesNotContain("{");
    }

    @Test
    void writesASidebandFatalForANegotiatedSidebandClient() {
        byte[] body = TeacherGitReportStatusWriter.fatal("unknown", true);

        assertThat(body[4]).isEqualTo((byte) 3);
        assertThat(new String(body, StandardCharsets.UTF_8)).contains("unknown");
    }

    @Test
    void stripsImpossibleNewlinesFromTheReason() {
        byte[] body = TeacherGitReportStatusWriter.rejection(List.of("refs/heads/main"), "a\nb", false);

        assertThat(parser.parse(body).provesAllRejected(List.of("refs/heads/main"))).isTrue();
        assertThat(new String(body, StandardCharsets.UTF_8)).contains("a b").doesNotContain("a\nb");
    }
}
