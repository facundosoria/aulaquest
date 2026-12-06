package ar.edu.utn.frc.tup.p4.dtos.validation;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class SafeRelativePathValidatorTest {

    private final SafeRelativePathValidator validator = new SafeRelativePathValidator();

    @ParameterizedTest
    @ValueSource(strings = {"Solution.java", "template/Main.java", "template/sub/Helper.java"})
    void acceptsSafeRelativePaths(String path) {
        assertThat(validator.isValid(path, null)).isTrue();
    }

    @Test
    void acceptsNull() {
        assertThat(validator.isValid(null, null)).isTrue();
    }

    @Test
    void acceptsBlank() {
        assertThat(validator.isValid("", null)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "/etc/passwd",
            "\\evil.txt",
            "C:\\evil.txt",
            "c:/evil.txt",
            "template/../../etc/passwd",
            "a\\..\\b",
            "..",
            "../secret"
    })
    void rejectsUnsafePaths(String path) {
        assertThat(validator.isValid(path, null)).isFalse();
    }
}
