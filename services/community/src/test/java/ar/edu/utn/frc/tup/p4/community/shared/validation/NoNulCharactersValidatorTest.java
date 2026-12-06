package ar.edu.utn.frc.tup.p4.community.shared.validation;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class NoNulCharactersValidatorTest {

    private NoNulCharactersValidator validator;

    @BeforeEach
    void setUp() {
        validator = new NoNulCharactersValidator();
    }

    @Test
    @DisplayName("isValid returns true when value is null")
    void isValid_nullValue_returnsTrue() {
        assertThat(validator.isValid(null, null)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "\t\t", "\n\r"})
    @DisplayName("isValid returns true for empty and whitespace strings")
    void isValid_emptyAndWhitespaceString_returnsTrue(final String text) {
        assertThat(validator.isValid(text, null)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"Texto normal", "¡Hola, mundo!", "Línea 1\nLínea 2", "Café y programación 🚀"})
    @DisplayName("isValid returns true for regular text with accents, newlines, and emojis")
    void isValid_regularTextWithAccentsAndNewlines_returnsTrue(final String text) {
        assertThat(validator.isValid(text, null)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"\u0000abc", "abc\u0000def", "abc\u0000"})
    @DisplayName("isValid returns false when text contains NUL at start, middle or end")
    void isValid_stringContainingNulAtStartMiddleOrEnd_returnsFalse(final String text) {
        assertThat(validator.isValid(text, null)).isFalse();
    }

    @Test
    @DisplayName("isValid returns false when text contains multiple NUL characters")
    void isValid_stringWithMultipleNulBytes_returnsFalse() {
        assertThat(validator.isValid("a\u0000b\u0000c", null)).isFalse();
    }
}
