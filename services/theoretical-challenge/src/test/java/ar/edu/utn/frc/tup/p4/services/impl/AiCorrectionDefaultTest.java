package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.item.ItemOriginDto;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemRequestDto;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.models.ItemOriginSource;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** HU123: la marca ai_correction que se guarda en una version nueva, rama por rama. */
class AiCorrectionDefaultTest {

    private static final Instant NOW = Instant.parse("2026-10-26T12:00:00Z");

    private static ItemRequestDto request(final ItemType type, final Boolean aiCorrection, final ItemOriginDto origin) {
        return ItemRequestDto.builder()
                .statement("Explique el polimorfismo")
                .type(type)
                .aiCorrection(aiCorrection)
                .origin(origin)
                .build();
    }

    private static ItemOriginDto origin(final ItemOriginSource source) {
        return new ItemOriginDto(UUID.randomUUID(), 1, null, source);
    }

    private static ItemVersionEntity previous(final boolean aiCorrection) {
        return new ItemEntity(TestOrganizations.PRIMARY, "42", NOW)
                .addVersion("Explique el polimorfismo", ItemType.OPEN_ANSWER, "{}", "{}", NOW, aiCorrection);
    }

    @Test
    @DisplayName("HU123: en el alta sin la marca, una abierta del generador nace prendida, venga o no el source")
    void onCreateDefaultsToOnForTheGenerator() {
        assertThat(AiCorrectionDefault.onCreate(request(ItemType.OPEN_ANSWER, null, origin(null)))).isTrue();
        assertThat(AiCorrectionDefault.onCreate(
                request(ItemType.OPEN_ANSWER, null, origin(ItemOriginSource.GENERATOR)))).isTrue();
    }

    @Test
    @DisplayName("HU123: en el alta sin la marca, una abierta de archivo o escrita a mano nace apagada")
    void onCreateDefaultsToOffForFilesAndHandWritten() {
        assertThat(AiCorrectionDefault.onCreate(
                request(ItemType.OPEN_ANSWER, null, origin(ItemOriginSource.FILE)))).isFalse();
        assertThat(AiCorrectionDefault.onCreate(request(ItemType.OPEN_ANSWER, null, null))).isFalse();
    }

    @Test
    @DisplayName("HU123: en el alta, el valor explicito se respeta en los dos sentidos")
    void onCreateKeepsTheExplicitValue() {
        assertThat(AiCorrectionDefault.onCreate(request(ItemType.OPEN_ANSWER, false, origin(null)))).isFalse();
        assertThat(AiCorrectionDefault.onCreate(request(ItemType.OPEN_ANSWER, true, null))).isTrue();
    }

    @Test
    @DisplayName("HU123: un tipo que no es abierta queda apagado en el alta y en la edicion, aunque pida la marca")
    void otherTypesAreAlwaysOff() {
        assertThat(AiCorrectionDefault.onCreate(request(ItemType.MULTIPLE_CHOICE, true, origin(null)))).isFalse();
        assertThat(AiCorrectionDefault.onEdit(request(ItemType.MULTIPLE_CHOICE, true, null), previous(true)))
                .isFalse();
    }

    @Test
    @DisplayName("HU123: en la edicion sin la marca se conserva la de la version anterior")
    void onEditKeepsThePreviousValueWhenAbsent() {
        assertThat(AiCorrectionDefault.onEdit(request(ItemType.OPEN_ANSWER, null, null), previous(true))).isTrue();
        assertThat(AiCorrectionDefault.onEdit(request(ItemType.OPEN_ANSWER, null, null), previous(false))).isFalse();
    }

    @Test
    @DisplayName("HU123: en la edicion, el valor explicito pisa al de la version anterior")
    void onEditKeepsTheExplicitValue() {
        assertThat(AiCorrectionDefault.onEdit(request(ItemType.OPEN_ANSWER, false, null), previous(true))).isFalse();
        assertThat(AiCorrectionDefault.onEdit(request(ItemType.OPEN_ANSWER, true, null), previous(false))).isTrue();
    }

    @Test
    @DisplayName("HU123: una edicion sin version anterior y sin la marca queda apagada")
    void onEditWithoutPreviousVersionIsOff() {
        assertThat(AiCorrectionDefault.onEdit(request(ItemType.OPEN_ANSWER, null, null), null)).isFalse();
    }
}
