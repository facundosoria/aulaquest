package com.utn.tpi.roadmap.services.chest;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

/** Mazo del cofre: el front y las pruebas dependen de estos invariantes. */
class ChestDeckTest {

    @Test
    @DisplayName("tiene 14 símbolos y 28 cartas")
    void hasFourteenPairs() {
        assertThat(ChestDeck.SYMBOLS).hasSize(14).doesNotHaveDuplicates();
        assertThat(ChestDeck.SIZE).isEqualTo(28);
    }

    @Test
    @DisplayName("la vista previa muestra cada pareja junta, siempre en el mismo orden")
    void previewIsStable() {
        List<String> preview = ChestDeck.preview();

        assertThat(preview).hasSize(ChestDeck.SIZE).startsWith("kotlin", "kotlin", "go", "go").endsWith("html", "html");
        assertThat(ChestDeck.preview()).isEqualTo(preview);
    }

    @Test
    @DisplayName("barajar conserva exactamente dos cartas de cada símbolo")
    void shuffleKeepsThePairs() {
        List<String> shuffled = ChestDeck.shuffled(new Random(7));

        assertThat(shuffled).hasSize(ChestDeck.SIZE);
        ChestDeck.SYMBOLS.forEach(symbol -> assertThat(Collections.frequency(shuffled, symbol)).isEqualTo(2));
    }

    @Test
    @DisplayName("el reparto depende del azar y no coincide con la vista previa")
    void shuffleChangesTheOrder() {
        assertThat(ChestDeck.shuffled(new Random(7)))
                .isNotEqualTo(ChestDeck.preview())
                .isNotEqualTo(ChestDeck.shuffled(new Random(8)));
    }
}
