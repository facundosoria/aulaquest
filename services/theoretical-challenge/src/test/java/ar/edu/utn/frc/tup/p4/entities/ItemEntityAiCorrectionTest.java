package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** HU123: las copias de una pregunta llevan la marca ai_correction de la version que copian. */
class ItemEntityAiCorrectionTest {

    private static final Instant NOW = Instant.parse("2026-10-26T12:00:00Z");

    private static ItemVersionEntity openVersion(final boolean aiCorrection) {
        return new ItemEntity(TestOrganizations.PRIMARY, "42", NOW)
                .addVersion("Explique el polimorfismo", ItemType.OPEN_ANSWER, "{}", "{}", NOW, aiCorrection);
    }

    @ParameterizedTest(name = "ai_correction = {0}")
    @ValueSource(booleans = {true, false})
    @DisplayName("HU123: la copia de HU50 al componer conserva la marca de la version compuesta")
    void theCopyOnComposeKeepsTheFlag(final boolean aiCorrection) {
        final ItemEntity copy = ItemEntity.copyOf(openVersion(aiCorrection), "42", NOW);

        assertThat(copy.getLatestVersion().isAiCorrection()).isEqualTo(aiCorrection);
    }

    @ParameterizedTest(name = "ai_correction = {0}")
    @ValueSource(booleans = {true, false})
    @DisplayName("HU123: la copia del mercado (HU89) conserva la marca de la version publicada")
    void theMarketplaceCopyKeepsTheFlag(final boolean aiCorrection) {
        final ItemEntity copy = ItemEntity.fromMarketplace(openVersion(aiCorrection), TestOrganizations.PRIMARY, "77",
                UUID.randomUUID(), NOW);

        assertThat(copy.getLatestVersion().isAiCorrection()).isEqualTo(aiCorrection);
    }

    @Test
    @DisplayName("HU123: el addVersion sin la marca deja la version apagada")
    void theShortAddVersionIsOff() {
        final ItemVersionEntity version = new ItemEntity(TestOrganizations.PRIMARY, "42", NOW)
                .addVersion("Explique el polimorfismo", ItemType.OPEN_ANSWER, "{}", "{}", NOW);

        assertThat(version.isAiCorrection()).isFalse();
    }
}
