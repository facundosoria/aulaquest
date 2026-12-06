package ar.edu.utn.frc.tup.p4.assessment.similarity.application;

import ar.edu.utn.frc.tup.p4.assessment.similarity.domain.Fingerprint;
import ar.edu.utn.frc.tup.p4.assessment.similarity.domain.FingerprintSet;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** The stored form of a fingerprint set. */
class FingerprintCodecTest {

    private final FingerprintCodec codec = new FingerprintCodec(JsonMapper.builder().build());

    @Test
    void aSetSurvivesAWriteAndARead() {
        FingerprintSet set = new FingerprintSet(List.of("A.java", "B.java"), List.of(
                new Fingerprint(Long.MIN_VALUE, 0, 1, 5, 0), new Fingerprint(Long.MAX_VALUE, 1, 7, 9, 42)), 321);

        FingerprintSet read = codec.read(codec.write(set), 321);

        assertThat(read).isEqualTo(set);
    }

    @Test
    void anEmptySetIsStillValid() {
        FingerprintSet empty = new FingerprintSet(List.of(), List.of(), 0);

        assertThat(codec.read(codec.write(empty), 0)).isEqualTo(empty);
    }

    @Test
    void aFingerprintWrittenWithoutItsTokenPositionReadsAsTheFirstToken() {
        FingerprintSet read = codec.read("{\"files\":[\"A.java\"],\"prints\":[[7,0,1,2]]}", 10);

        assertThat(read.prints()).containsExactly(new Fingerprint(7, 0, 1, 2, 0));
    }
}
