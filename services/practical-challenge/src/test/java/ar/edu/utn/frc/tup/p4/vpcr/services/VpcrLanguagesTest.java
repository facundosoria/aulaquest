package ar.edu.utn.frc.tup.p4.vpcr.services;

import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;

class VpcrLanguagesTest {

    @Test
    void normalizesEveryAcceptedNameAndRejectsUnknownValues() {
        for (ProgrammingLanguage language : List.of(ProgrammingLanguage.JAVA, ProgrammingLanguage.JAVASCRIPT,
                ProgrammingLanguage.TYPESCRIPT, ProgrammingLanguage.CSHARP, ProgrammingLanguage.SQL)) {
            String lowercase = language.name().toLowerCase(Locale.ROOT);
            assertThat(VpcrLanguages.normalize(language.name())).isEqualTo(language.name());
            assertThat(VpcrLanguages.normalize(lowercase)).isEqualTo(language.name());
            assertThat(VpcrLanguages.normalize("  " + lowercase + "  ")).isEqualTo(language.name());
            assertThat(VpcrLanguages.accepts("  " + lowercase + "  ")).isTrue();
        }

        assertThat(VpcrLanguages.normalize(null)).isNull();
        assertThat(VpcrLanguages.normalize("")).isEmpty();
        assertThat(VpcrLanguages.normalize(" python ")).isEqualTo("PYTHON");
        assertThat(VpcrLanguages.accepts("python")).isFalse();
    }

    @Test
    void matchesExtensionsIgnoringCaseAndLanguage() {
        assertThat(VpcrLanguages.hasSupportedExtension(ProgrammingLanguage.JAVASCRIPT, "src/A.JSX")).isTrue();
        assertThat(VpcrLanguages.hasSupportedExtension(ProgrammingLanguage.TYPESCRIPT, "src/A.tsx")).isTrue();
        assertThat(VpcrLanguages.hasSupportedExtension(ProgrammingLanguage.CSHARP, "src/A.cs")).isTrue();
        assertThat(VpcrLanguages.hasSupportedExtension(ProgrammingLanguage.SQL, "src/A.sql")).isTrue();
        assertThat(VpcrLanguages.hasSupportedExtension(ProgrammingLanguage.JAVA, "src/A.py")).isFalse();
        assertThat(VpcrLanguages.hasSupportedExtension(null, "src/A.java")).isFalse();
        assertThat(VpcrLanguages.hasSupportedExtension(ProgrammingLanguage.JAVA, null)).isFalse();
    }
}
