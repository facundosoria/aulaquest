package ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.github;

import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderTransientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The report-status v1 of a single ref update decides whether a compare-and-swap push is a success, a lost
 * race (conflict) or an unknown outcome the caller must retry. Anything that is not exactly the expected
 * shape must be treated as unknown, never as success.
 */
class GitRefCasReportParserTest {

    private static final String REF = "refs/heads/main";

    private static byte[] pkt(String line) {
        byte[] payload = (line + "\n").getBytes(StandardCharsets.UTF_8);
        return pktBytes(payload);
    }

    private static byte[] pktBytes(byte[] payload) {
        byte[] header = String.format("%04x", payload.length + 4).getBytes(StandardCharsets.US_ASCII);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(header);
        out.writeBytes(payload);
        return out.toByteArray();
    }

    private static byte[] flush() {
        return "0000".getBytes(StandardCharsets.US_ASCII);
    }

    private static byte[] join(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] part : parts) {
            out.writeBytes(part);
        }
        return out.toByteArray();
    }

    @Test
    void acceptsUnpackOkAndRefOk() {
        byte[] report = join(pkt("unpack ok"), pkt("ok " + REF), flush());

        assertThatCode(() -> GitRefCasReportParser.parse(report, REF)).doesNotThrowAnyException();
    }

    @Test
    void acceptsTheSecondFlushPacketGitHubAppends() {
        byte[] report = join(pkt("unpack ok"), pkt("ok " + REF), flush(), flush());

        assertThatCode(() -> GitRefCasReportParser.parse(report, REF)).doesNotThrowAnyException();
    }

    @Test
    void rejectsAnythingButFlushPacketsAfterTheReport() {
        byte[] report = join(pkt("unpack ok"), pkt("ok " + REF), flush(), pkt("trailing"));

        assertThatThrownBy(() -> GitRefCasReportParser.parse(report, REF))
                .isInstanceOf(ProviderTransientException.class);
    }

    @Test
    void rejectedRefUpdateIsAConflictNotATransientFailure() {
        byte[] report = join(pkt("unpack ok"), pkt("ng " + REF + " failed to update ref"), flush());

        assertThatThrownBy(() -> GitRefCasReportParser.parse(report, REF))
                .isInstanceOf(RepositoryConflictException.class);
    }

    @Test
    void refOkWithoutUnpackOkIsUnknown() {
        byte[] report = join(pkt("unpack index-pack abnormal exit"), pkt("ok " + REF), flush());

        assertThatThrownBy(() -> GitRefCasReportParser.parse(report, REF))
                .isInstanceOf(ProviderTransientException.class);
    }

    @Test
    void statusForADifferentRefIsUnknown() {
        byte[] report = join(pkt("unpack ok"), pkt("ok refs/heads/other"), flush());

        assertThatThrownBy(() -> GitRefCasReportParser.parse(report, REF))
                .isInstanceOf(ProviderTransientException.class);
    }

    @Test
    void refNamePrefixOfAnotherRefDoesNotMatch() {
        byte[] report = join(pkt("unpack ok"), pkt("ng " + REF + "-extra rejected"), flush());

        assertThatThrownBy(() -> GitRefCasReportParser.parse(report, REF))
                .isInstanceOf(ProviderTransientException.class);
    }

    @Test
    void wrongNumberOfLinesIsUnknown() {
        byte[] onlyUnpack = join(pkt("unpack ok"), flush());
        byte[] twoRefs = join(pkt("unpack ok"), pkt("ok " + REF), pkt("ok refs/heads/b"), flush());

        assertThatThrownBy(() -> GitRefCasReportParser.parse(onlyUnpack, REF))
                .isInstanceOf(ProviderTransientException.class);
        assertThatThrownBy(() -> GitRefCasReportParser.parse(twoRefs, REF))
                .isInstanceOf(ProviderTransientException.class);
    }

    @Test
    void reportThatDoesNotStartWithUnpackIsUnknown() {
        byte[] report = join(pkt("ok " + REF), pkt("ok " + REF), flush());

        assertThatThrownBy(() -> GitRefCasReportParser.parse(report, REF))
                .isInstanceOf(ProviderTransientException.class);
    }

    @Test
    void missingFlushPacketIsUnknown() {
        byte[] report = join(pkt("unpack ok"), pkt("ok " + REF));

        assertThatThrownBy(() -> GitRefCasReportParser.parse(report, REF))
                .isInstanceOf(ProviderTransientException.class);
    }

    @Test
    void emptyAndTruncatedResponsesAreUnknown() {
        assertThatThrownBy(() -> GitRefCasReportParser.parse(new byte[0], REF))
                .isInstanceOf(ProviderTransientException.class);
        assertThatThrownBy(() -> GitRefCasReportParser.parse("00".getBytes(StandardCharsets.US_ASCII), REF))
                .isInstanceOf(ProviderTransientException.class);
    }

    @Test
    void nonHexLengthPrefixIsUnknown() {
        byte[] report = "zzzzunpack ok\n0000".getBytes(StandardCharsets.US_ASCII);

        assertThatThrownBy(() -> GitRefCasReportParser.parse(report, REF))
                .isInstanceOf(ProviderTransientException.class);
    }

    @Test
    void packetDeclaringMoreBytesThanTheResponseHasIsUnknown() {
        byte[] report = "0fffunpack ok\n0000".getBytes(StandardCharsets.US_ASCII);

        assertThatThrownBy(() -> GitRefCasReportParser.parse(report, REF))
                .isInstanceOf(ProviderTransientException.class);
    }

    @Test
    void packetWithoutTrailingNewlineIsUnknown() {
        byte[] noNewline = pktBytes("unpack ok".getBytes(StandardCharsets.UTF_8));
        byte[] report = join(noNewline, pkt("ok " + REF), flush());

        assertThatThrownBy(() -> GitRefCasReportParser.parse(report, REF))
                .isInstanceOf(ProviderTransientException.class);
    }

    @Test
    void packetLengthShorterThanItsHeaderIsUnknown() {
        byte[] report = "0003x\n0000".getBytes(StandardCharsets.US_ASCII);

        assertThatThrownBy(() -> GitRefCasReportParser.parse(report, REF))
                .isInstanceOf(ProviderTransientException.class);
    }

    @Test
    void invalidUtf8InAReportLineIsATransientFailure() {
        byte[] badLine = pktBytes(new byte[] {'o', 'k', ' ', (byte) 0xC3, (byte) 0x28, '\n'});
        byte[] report = join(pkt("unpack ok"), badLine, flush());

        assertThatThrownBy(() -> GitRefCasReportParser.parse(report, REF))
                .isInstanceOf(ProviderTransientException.class)
                .hasMessageContaining("UTF-8");
    }

    @Test
    void uppercaseHexLengthIsAccepted() {
        // "unpack ok\n" is 10 bytes + 4 header = 14 = 0x0E, written with an uppercase hex digit.
        byte[] unpack = "000Eunpack ok\n".getBytes(StandardCharsets.US_ASCII);
        byte[] report = join(unpack, pkt("ok " + REF), flush());

        assertThatCode(() -> GitRefCasReportParser.parse(report, REF)).doesNotThrowAnyException();
    }
}
