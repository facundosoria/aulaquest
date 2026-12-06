package ar.edu.utn.frc.tup.p4.validation.impl;

import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.PayloadViolation;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/** HU48 #4825 (FIX-5): los ids que manda el profesor nombran sin ambiguedad a cada opcion. */
class OptionIdsValidatorTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    @Test
    @DisplayName("HU48 FIX-5: sin ids no hay nada que validar, los asigna el servicio")
    void absentIdsAreValid() {
        assertThat(OptionIdsValidator.validate(ItemType.MULTIPLE_CHOICE,
                MAPPER.readTree("{\"options\":[\"a\",\"b\"]}"))).isEmpty();
    }

    @Test
    @DisplayName("HU48 FIX-5: un id por opcion, sin repetir, es valido")
    void oneDistinctIdPerOptionIsValid() {
        assertThat(OptionIdsValidator.validate(ItemType.MULTIPLE_CHOICE,
                MAPPER.readTree("{\"options\":[\"Java\",\"Go\"],\"option_ids\":[\"java\",\"go\"]}"))).isEmpty();
    }

    @ParameterizedTest(name = "HU48 FIX-5: {0} da {1}")
    @CsvSource(delimiter = '|', value = {
        "[\"a\"]                 | item.payload.option_ids.size_mismatch",
        "[\"a\",\"a\"]           | item.payload.option_ids.duplicated",
        "[\"a\",\" \"]           | item.payload.option_ids.blank",
        "[\"a\",2]               | item.payload.option_ids.must_be_text",
        "\"ab\"                  | item.payload.option_ids.must_be_text",
        "[\"a\",{\"id\":\"b\"}]  | item.payload.option_ids.must_be_text"
    })
    void invalidIdsAreRejected(final String ids, final String key) {
        assertThat(OptionIdsValidator.validate(ItemType.MULTIPLE_CHOICE,
                MAPPER.readTree("{\"options\":[\"Java\",\"Go\"],\"option_ids\":" + ids + "}")))
                .containsExactly(new PayloadViolation("payload.option_ids", key));
    }

    @Test
    @DisplayName("HU48 FIX-5: un id de mas de 40 caracteres se rechaza")
    void tooLongIdsAreRejected() {
        final String longId = "x".repeat(OptionIdsValidator.MAX_ID_LENGTH + 1);

        assertThat(OptionIdsValidator.validate(ItemType.ORDERING,
                MAPPER.readTree("{\"items\":[\"uno\",\"dos\"],\"item_ids\":[\"a\",\"" + longId + "\"]}")))
                .containsExactly(new PayloadViolation("payload.item_ids", "item.payload.option_ids.too_long"));
    }

    @Test
    @DisplayName("HU48 FIX-5: emparejar valida cada lado por separado y nombra el campo exacto")
    void matchingValidatesEachSide() {
        assertThat(OptionIdsValidator.validate(ItemType.MATCHING, MAPPER.readTree(
                "{\"left\":[\"Java\"],\"right\":[\"JVM\",\"nativo\"],\"left_ids\":[\"j\"],\"right_ids\":[\"x\",\"x\"]}")))
                .containsExactly(new PayloadViolation("payload.right_ids", "item.payload.option_ids.duplicated"));
    }

    @Test
    @DisplayName("HU48 FIX-5: sin payload no hay lista ni ids, y no se rompe")
    void aMissingPayloadIsNotAnError() {
        assertThat(OptionIdsValidator.validate(ItemType.MULTIPLE_CHOICE, null)).isEmpty();
    }

    @Test
    @DisplayName("HU48 FIX-5: los tipos sin opciones con identidad no se miran")
    void otherTypesAreIgnored() {
        assertThat(OptionIdsValidator.validate(ItemType.TRUE_FALSE,
                MAPPER.readTree("{\"option_ids\":[\"a\",\"a\"]}"))).isEmpty();
    }
}

