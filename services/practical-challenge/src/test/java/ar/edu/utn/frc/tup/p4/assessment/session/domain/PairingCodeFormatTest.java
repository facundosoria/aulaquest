package ar.edu.utn.frc.tup.p4.assessment.session.domain;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class PairingCodeFormatTest {

    @Test
    void theAlphabetHasNoLookAlikes() {
        assertThat(PairingCodeFormat.ALPHABET).hasSize(32).doesNotContain("0", "1", "I", "O");
    }

    @Test
    void displaysTheCodeInTwoGroups() {
        assertThat(PairingCodeFormat.display("ABCD2345")).isEqualTo("ABCD-2345");
    }

    @ParameterizedTest
    @ValueSource(strings = {"ABCD-2345", "abcd-2345", "ABCD2345", " abcd 2345 ", "AB-CD-23-45"})
    void normalizesWhatAStudentMayType(String typed) {
        assertThat(PairingCodeFormat.normalize(typed)).contains("ABCD2345");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "ABCD-234", "ABCD-23456", "ABCD-234O", "ABCD-2341", "ABCD-234!", "ÁBCD-2345"})
    void refusesAnythingThatCannotBeACode(String typed) {
        assertThat(PairingCodeFormat.normalize(typed)).isEmpty();
    }

    @Test
    void refusesNull() {
        assertThat(PairingCodeFormat.normalize(null)).isEmpty();
    }
}
