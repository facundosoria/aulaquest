package ar.edu.utn.frc.tup.p4.repositories;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Folding of a name search term")
class NameSearchTest {

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", " ", "   ", "\t\n", " "})
    void blankTerm_should_beNoFilter(String search) {
        assertThat(NameSearch.term(search)).isNull();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "Práctica|practica",
        "PRÁCTICA|practica",
        "practica|practica",
        "ÉXITO ÍNDICE ÓRBITA ÚTIL|exito indice orbita util",
        "pingüino PINGÜINO|pinguino pinguino",
        "Ñandú|ñandu",
        "ÑANDÚ|ñandu",
        "Crème|crème",
        "CRÈME|crème",
        "Façade|façade"
    })
    void term_should_foldCaseAndSpanishAccents_only(String search, String folded) {
        assertThat(NameSearch.term(search)).isEqualTo(folded);
    }

    @Test
    void term_should_stripOuterSpaces_andKeepInnerOnes() {
        assertThat(NameSearch.term("  cofre   de  oro  ")).isEqualTo("cofre   de  oro");
    }

    @Test
    void term_should_composeACombiningAccent_beforeFolding() {
        assertThat(NameSearch.term("Práctica")).isEqualTo("practica");
        assertThat(NameSearch.term("Ñandu")).isEqualTo("ñandu");
    }

    @ParameterizedTest
    @ValueSource(strings = {"\u0000", "\u0000\u0000", " \u0000 ", "\u001B", "\u007F\u0085\u009F"})
    void onlyControlCharacters_should_beNoFilter(String search) {
        assertThat(NameSearch.term(search)).isNull();
    }

    @Test
    void term_should_dropControlCharacters_anywhere() {
        assertThat(NameSearch.term("co\u0000fre")).isEqualTo("cofre");
        assertThat(NameSearch.term("\u0000Práctica\u001B")).isEqualTo("practica");
        assertThat(NameSearch.term("de\u007F oro\u0085")).isEqualTo("de oro");
    }

    @Test
    void term_should_keepWildcardsAndSpecialCharacters_unescaped() {
        assertThat(NameSearch.term("100%_!'\\\"")).isEqualTo("100%_!'\\\"");
    }
}
