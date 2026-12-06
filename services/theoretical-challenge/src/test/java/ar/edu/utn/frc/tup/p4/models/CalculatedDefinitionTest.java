package ar.edu.utn.frc.tup.p4.models;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Edge cases de {@link CalculatedDefinition#of}: entradas nulas, la formula y las
 * variables validas, y el descarte de una variable mal formada.
 */
class CalculatedDefinitionTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private static JsonNode json(final String text) {
        return MAPPER.readTree(text);
    }

    @Test
    @DisplayName("of con payload y criterion nulos da formula vacia y sin variables")
    void of_nullInputs_isEmpty() {
        final CalculatedDefinition definition = CalculatedDefinition.of(null, null);

        assertThat(definition.formula()).isEmpty();
        assertThat(definition.variables()).isEmpty();
    }

    @Test
    @DisplayName("of lee la formula (recortada) y las variables validas")
    void of_readsFormulaAndVariables() {
        final CalculatedDefinition definition = CalculatedDefinition.of(
                json("{\"variables\":[{\"name\":\"x\",\"min\":1,\"max\":10}]}"),
                json("{\"formula\":\" x + 1 \"}"));

        assertThat(definition.formula()).isEqualTo("x + 1");
        assertThat(definition.variables()).singleElement()
                .extracting(CalculatedVariable::name).isEqualTo("x");
    }

    @Test
    @DisplayName("of descarta una variable a la que le falta min, max o name")
    void of_skipsMalformedVariable() {
        final CalculatedDefinition definition = CalculatedDefinition.of(
                json("{\"variables\":[{\"name\":\"x\",\"min\":1},{\"name\":\"y\",\"min\":0,\"max\":5}]}"),
                json("{\"formula\":\"y\"}"));

        assertThat(definition.variables()).singleElement()
                .extracting(CalculatedVariable::name).isEqualTo("y");
    }
}
