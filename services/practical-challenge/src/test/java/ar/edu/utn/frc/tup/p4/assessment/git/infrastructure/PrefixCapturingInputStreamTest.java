package ar.edu.utn.frc.tup.p4.assessment.git.infrastructure;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;

import static org.assertj.core.api.Assertions.assertThat;

/** Captures a bounded prefix while relaying the whole stream (GIT-022). */
class PrefixCapturingInputStreamTest {

    private static final byte[] PAYLOAD = {0, 1, 2, 3, 4, 5, 6, 7, 8, 9};

    @Test
    void capturesOnlyThePrefixUpToTheLimitFromSingleByteReads() throws Exception {
        PrefixCapturingInputStream stream = new PrefixCapturingInputStream(new ByteArrayInputStream(PAYLOAD), 4);

        while (stream.read() >= 0) {
            // drain the whole stream
        }

        assertThat(stream.captured()).containsExactly(0, 1, 2, 3);
        assertThat(stream.observedBytes()).isEqualTo(PAYLOAD.length);
    }

    @Test
    void capturesABoundedPrefixFromChunkReads() throws Exception {
        PrefixCapturingInputStream stream = new PrefixCapturingInputStream(new ByteArrayInputStream(PAYLOAD), 4);
        byte[] buffer = new byte[PAYLOAD.length];

        int read = stream.read(buffer, 0, buffer.length);

        assertThat(read).isEqualTo(PAYLOAD.length);
        assertThat(stream.observedBytes()).isEqualTo(PAYLOAD.length);
        assertThat(stream.captured()).containsExactly(0, 1, 2, 3);
        assertThat(buffer).containsExactly(PAYLOAD);
    }

    @Test
    void stopsCapturingOnceTheLimitIsReachedAcrossReads() throws Exception {
        PrefixCapturingInputStream stream = new PrefixCapturingInputStream(new ByteArrayInputStream(PAYLOAD), 3);

        stream.read(new byte[3], 0, 3);
        stream.read(new byte[7], 0, 7);

        assertThat(stream.captured()).containsExactly(0, 1, 2);
        assertThat(stream.observedBytes()).isEqualTo(PAYLOAD.length);
    }

    @Test
    void capturesNothingWhenTheLimitIsZero() throws Exception {
        PrefixCapturingInputStream stream = new PrefixCapturingInputStream(new ByteArrayInputStream(PAYLOAD), 0);

        byte[] buffer = new byte[PAYLOAD.length];
        stream.read(buffer, 0, buffer.length);

        assertThat(stream.captured()).isEmpty();
        assertThat(stream.observedBytes()).isEqualTo(PAYLOAD.length);
    }
}
