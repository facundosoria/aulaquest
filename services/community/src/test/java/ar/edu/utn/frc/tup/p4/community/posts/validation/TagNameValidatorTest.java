package ar.edu.utn.frc.tup.p4.community.posts.validation;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class TagNameValidatorTest {

    private TagNameValidator validator;

    @BeforeEach
    void setUp() {
        validator = new TagNameValidator();
    }

    @Test
    @DisplayName("isValid returns false when value is null")
    void isValid_nullValue_returnsFalse() {
        assertThat(validator.isValid(null, null)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"\u0000java", "ja\u0000va", "java\u0000"})
    @DisplayName("isValid returns false when value contains NUL byte")
    void isValid_nulByte_returnsFalse(final String value) {
        assertThat(validator.isValid(value, null)).isFalse();
    }

    @Test
    @DisplayName("isValid returns false when raw value exceeds 50 code points")
    void isValid_exceeding50CodePoints_returnsFalse() {
        final String longTag = "a".repeat(51);
        assertThat(validator.isValid(longTag, null)).isFalse();
    }

    @Test
    @DisplayName("isValid returns true when raw value is exactly 50 code points with unicode characters")
    void isValid_exactly50CodePointsWithEmojis_returnsTrue() {
        // 49 letters + 1 emoji = 50 code points
        final String tag50 = "a".repeat(49) + "🚀";
        assertThat(validator.isValid(tag50, null)).isTrue();
    }

    @Test
    @DisplayName("isValid returns false when raw value is within 50 code points but expands beyond 50 after normalization")
    void isValid_rawUnder50CodePoints_expandingBeyond50AfterNormalization_returnsFalse() {
        // Hangul syllable '\uAC00' (가) is 1 code point, but decomposes into 2 jamo letters under NFD normalization
        // 30 syllables = 30 code points raw (<= 50), but normalizes to 60 code points (> 50)
        final String expandingTag = "\uAC00".repeat(30);
        assertThat(validator.isValid(expandingTag, null)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "\t", "\n", "\u0300\u0301"})
    @DisplayName("isValid returns false when TagNormalizer throws IllegalArgumentException on blank or only-accent input")
    void isValid_whenTagNormalizerThrowsIllegalArgument_returnsFalse(final String value) {
        assertThat(validator.isValid(value, null)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"spring-boot", "java-21", "docker", "c-sharp", "react-native"})
    @DisplayName("isValid returns true for valid alphanumeric and hyphenated tags")
    void isValid_validAlphaNumericTag_returnsTrue(final String value) {
        assertThat(validator.isValid(value, null)).isTrue();
    }
}
