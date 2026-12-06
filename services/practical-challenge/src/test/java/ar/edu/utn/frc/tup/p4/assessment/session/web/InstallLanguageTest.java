package ar.edu.utn.frc.tup.p4.assessment.session.web;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class InstallLanguageTest {

    @ParameterizedTest
    @ValueSource(strings = {"en", "EN", " En "})
    void englishIsRecognisedInAnyCaseAndTrimmed(String raw) {
        assertThat(InstallLanguage.of(raw)).isEqualTo(InstallLanguage.EN);
    }

    @ParameterizedTest
    @ValueSource(strings = {"es", "ES", " es "})
    void spanishIsRecognisedInAnyCaseAndTrimmed(String raw) {
        assertThat(InstallLanguage.of(raw)).isEqualTo(InstallLanguage.ES);
    }

    @ParameterizedTest
    @ValueSource(strings = {"pt", "PT", " Pt "})
    void portugueseIsRecognisedInAnyCaseAndTrimmed(String raw) {
        assertThat(InstallLanguage.of(raw)).isEqualTo(InstallLanguage.PT);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"  ", "xx", "fr", "es-AR", "ES'; id", "0"})
    void anythingElseFallsBackToEnglish(String raw) {
        assertThat(InstallLanguage.of(raw)).isEqualTo(InstallLanguage.EN);
    }

    @Test
    void theWireValueIsTheUpperCaseName() {
        assertThat(InstallLanguage.ES.name()).isEqualTo("ES");
        assertThat(InstallLanguage.PT.name()).isEqualTo("PT");
    }
}
