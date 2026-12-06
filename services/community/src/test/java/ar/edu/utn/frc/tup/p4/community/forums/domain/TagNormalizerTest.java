package ar.edu.utn.frc.tup.p4.community.forums.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

/** Tests the normalization contract shared by tag creation and autocomplete. */
class TagNormalizerTest {

    @ParameterizedTest
    @CsvSource({
        "Spring, spring",
        "' spring ', spring",
        "Programación Java, programacion-java",
        "'  bases   de   datos  ', bases-de-datos",
        "PROGRAMACIÓN, programacion",
        "'C++', 'c++'",
        "'C#', 'c#'",
        "spring-boot, spring-boot"
    })
    void normalizesEquivalentNames(final String input, final String expected) {
        assertThat(TagNormalizer.normalize(input)).isEqualTo(expected);
    }

    @Test
    void collapsesUnicodeWhitespace() {
        assertThat(TagNormalizer.normalize("\u00a0Bases\t de\nDatos\u2003")).isEqualTo("bases-de-datos");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "\t\n", "\u00a0\u2003", "\u0301"})
    void rejectsNamesWithoutVisibleContent(final String input) {
        assertThatIllegalArgumentException().isThrownBy(() -> TagNormalizer.normalize(input));
    }

    @Test
    @ResourceLock("java.util.Locale.default")
    void usesLocaleIndependentCaseFolding() {
        final Locale previous = Locale.getDefault();
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"));
            assertThat(TagNormalizer.normalize("INTEGRACION")).isEqualTo("integracion");
        } finally {
            Locale.setDefault(previous);
        }
    }

    @Test
    void preservesAnAlreadyNormalizedName() {
        assertThat(TagNormalizer.normalize("programacion-java")).isEqualTo("programacion-java");
    }
}
