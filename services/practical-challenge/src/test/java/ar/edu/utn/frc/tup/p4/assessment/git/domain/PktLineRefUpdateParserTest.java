package ar.edu.utn.frc.tup.p4.assessment.git.domain;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Reading the ref commands of a push for information only (GIT-008). */
class PktLineRefUpdateParserTest {

    private static final String OLD = "1111111111111111111111111111111111111111";

    private static final String NEW = "2222222222222222222222222222222222222222";

    private final PktLineRefUpdateParser parser = new PktLineRefUpdateParser();

    private static byte[] pktLine(String payload) {
        byte[] bytes = payload.getBytes(StandardCharsets.UTF_8);
        String header = String.format("%04x", bytes.length + 4);
        byte[] result = new byte[header.length() + bytes.length];
        System.arraycopy(header.getBytes(StandardCharsets.US_ASCII), 0, result, 0, header.length());
        System.arraycopy(bytes, 0, result, header.length(), bytes.length);
        return result;
    }

    private static byte[] concat(byte[]... parts) {
        int size = 0;
        for (byte[] part : parts) {
            size += part.length;
        }
        byte[] result = new byte[size];
        int offset = 0;
        for (byte[] part : parts) {
            System.arraycopy(part, 0, result, offset, part.length);
            offset += part.length;
        }
        return result;
    }

    @Test
    void readsCreateUpdateAndDelete() {
        byte[] body = concat(
                pktLine(OLD + " " + NEW + " refs/heads/main\u0000report-status\n"),
                pktLine(PktLineRefUpdateParser.ZERO_SHA + " " + NEW + " refs/heads/other\n"),
                pktLine(NEW + " " + PktLineRefUpdateParser.ZERO_SHA + " refs/heads/gone\n"),
                "0000".getBytes(StandardCharsets.US_ASCII));

        List<RefUpdate> updates = parser.parse(body);
        PktLineRefUpdateParser.ParsedRequest parsed = parser.parseRequest(body);

        assertThat(updates).hasSize(3);
        assertThat(parsed.complete()).isTrue();
        assertThat(updates.get(0)).isEqualTo(new RefUpdate("refs/heads/main", OLD, NEW, RefUpdateKind.UPDATE));
        assertThat(updates.get(1).kind()).isEqualTo(RefUpdateKind.CREATE);
        assertThat(updates.get(2).kind()).isEqualTo(RefUpdateKind.DELETE);
    }

    @Test
    void ignoresThePackAfterTheFlush() {
        byte[] pack = "PACK\u0000\u0000\u0000\u0002binary".getBytes(StandardCharsets.UTF_8);
        byte[] body = concat(pktLine(OLD + " " + NEW + " refs/heads/main\n"), "0000".getBytes(StandardCharsets.US_ASCII), pack);

        List<RefUpdate> updates = parser.parse(body);

        assertThat(updates).hasSize(1);
        assertThat(updates.get(0).refName()).isEqualTo("refs/heads/main");
        assertThat(parser.packOffset(body)).isEqualTo(body.length - pack.length);
    }

    @Test
    void doesNotMistakePackTextInsideARefForThePackSignature() {
        byte[] body = concat(pktLine(OLD + " " + NEW + " refs/heads/PACK-release\n"),
                "0000".getBytes(StandardCharsets.US_ASCII));

        assertThat(parser.packOffset(body)).isEqualTo(-1);
    }

    @Test
    void stopsAtMalformedInputWithoutFailing() {
        assertThat(parser.parse(null)).isEmpty();
        assertThat(parser.parse(new byte[0])).isEmpty();
        assertThat(parser.parse("zzzznope".getBytes(StandardCharsets.UTF_8))).isEmpty();
        assertThat(parser.parse(pktLine("not a command\n"))).isEmpty();
        assertThat(parser.parse(pktLine("short short refs/heads/main\n"))).isEmpty();
    }

    @Test
    void stopsWhenThePrefixCutsACommand() {
        byte[] full = pktLine(OLD + " " + NEW + " refs/heads/main\n");
        byte[] cut = java.util.Arrays.copyOf(full, full.length - 3);

        assertThat(parser.parse(cut)).isEmpty();
        assertThat(parser.parseRequest(cut).complete()).isFalse();
    }
}
