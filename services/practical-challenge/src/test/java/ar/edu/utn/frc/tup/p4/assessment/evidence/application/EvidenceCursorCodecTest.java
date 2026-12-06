package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import tools.jackson.databind.json.JsonMapper;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Round-trip and robustness of the opaque timeline cursor (CON-502). */
class EvidenceCursorCodecTest {

    private static final Instant SERVER_TS = Instant.parse("2026-10-05T12:00:00Z");
    private static final UUID EVENT_ID = UUID.fromString("11111111-2222-3333-4444-555555555555");

    private final EvidenceCursorCodec codec = new EvidenceCursorCodec(JsonMapper.builder().build());

    @Test
    void roundTripsAPosition() {
        CursorPosition position = new CursorPosition(SERVER_TS, 42L, "CLIENT", EVENT_ID);

        CursorPosition decoded = codec.decode(codec.encode(position));

        assertThat(decoded).isEqualTo(position);
    }

    @Test
    void doesNotExposeTheRawSequence() {
        CursorPosition position = new CursorPosition(SERVER_TS, 987654321L, "CLIENT", EVENT_ID);

        String encoded = codec.encode(position);

        assertThat(encoded).doesNotContain("987654321");
    }

    @Test
    void treatsAMalformedCursorAsAbsent() {
        assertThat(codec.decode("not-a-cursor")).isNull();
        assertThat(codec.decode(null)).isNull();
        assertThat(codec.decode("")).isNull();
    }

    @Test
    void treatsAnUnknownFormatVersionAsAbsent() {
        String future = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(
                ("{\"v\":99,\"ts\":\"2026-10-05T12:00:00Z\",\"seq\":1,\"stream\":\"CLIENT\","
                        + "\"eventId\":\"" + EVENT_ID + "\"}").getBytes());

        assertThat(codec.decode(future)).isNull();
    }
}
