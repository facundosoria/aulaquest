package ar.edu.utn.frc.tup.p4.community.posts.validation;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for VoteValueValidator constraint logic.
 */
class VoteValueValidatorTest {

    private final VoteValueValidator validator = new VoteValueValidator();

    @Test
    @DisplayName("isValid retorna true para 1 y -1")
    void isValidReturnsTrueForValidValues() {
        assertThat(validator.isValid(1, null)).isTrue();
        assertThat(validator.isValid(-1, null)).isTrue();
    }

    @Test
    @DisplayName("isValid retorna false para null, 0 u otros valores")
    void isValidReturnsFalseForInvalidValues() {
        assertThat(validator.isValid(null, null)).isFalse();
        assertThat(validator.isValid(0, null)).isFalse();
        assertThat(validator.isValid(2, null)).isFalse();
        assertThat(validator.isValid(-2, null)).isFalse();
    }
}
