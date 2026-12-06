package ar.edu.utn.frc.tup.p4.services.courseCohort;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GitInstallationStateCodecTest {

    private final GitInstallationStateCodec codec = new GitInstallationStateCodec();

    @Test
    void newStateIsUrlSafeAndHasFullEntropyLength() {
        String state = codec.newState();

        assertThat(state).hasSize(GitInstallationStateCodec.STATE_LENGTH);
        assertThat(state).matches("[A-Za-z0-9_-]+");
        assertThat(codec.isWellFormed(state)).isTrue();
    }

    @Test
    void newStateDoesNotRepeat() {
        Set<String> states = new HashSet<>();
        for (int index = 0; index < 1_000; index++) {
            states.add(codec.newState());
        }

        assertThat(states).hasSize(1_000);
    }

    @Test
    void hashIsStableLowercaseSha256AndDoesNotExposeTheState() {
        String state = codec.newState();

        String first = codec.hash(state);
        String second = codec.hash(state);

        assertThat(first).isEqualTo(second);
        assertThat(first).hasSize(GitInstallationStateCodec.HASH_LENGTH);
        assertThat(first).matches("[0-9a-f]{64}");
        assertThat(first).isNotEqualTo(state);
        assertThat(first).doesNotContain(state);
    }

    @Test
    void differentStatesHashDifferently() {
        assertThat(codec.hash(codec.newState())).isNotEqualTo(codec.hash(codec.newState()));
    }

    @Test
    void malformedStatesAreRejected() {
        assertThat(codec.isWellFormed(null)).isFalse();
        assertThat(codec.isWellFormed("")).isFalse();
        assertThat(codec.isWellFormed("short")).isFalse();
        assertThat(codec.isWellFormed("a".repeat(GitInstallationStateCodec.STATE_LENGTH - 1) + "!"))
                .isFalse();
    }

    @Test
    void hashingNullIsRejected() {
        assertThatThrownBy(() -> codec.hash(null))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
