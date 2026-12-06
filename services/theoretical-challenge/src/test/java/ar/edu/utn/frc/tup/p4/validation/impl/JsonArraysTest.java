package ar.edu.utn.frc.tup.p4.validation.impl;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Edge cases de {@link JsonArrays}: entradas que no son un array y arrays con
 * elementos que no son escalares.
 */
class JsonArraysTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private static JsonNode json(final String text) {
        return MAPPER.readTree(text);
    }

    @Test
    @DisplayName("textValuesOf de algo que no es un array devuelve vacio")
    void textValuesOf_nonArrayIsEmpty() {
        assertThat(JsonArrays.textValuesOf(json("{}"))).isEmpty();
        assertThat(JsonArrays.textValuesOf(json("\"x\""))).isEmpty();
    }

    @Test
    @DisplayName("textValuesOf devuelve el texto de cada elemento, en orden")
    void textValuesOf_returnsEachElementAsText() {
        assertThat(JsonArrays.textValuesOf(json("[\"a\",\"b\"]"))).containsExactly("a", "b");
    }

    @Test
    @DisplayName("isTextArray: true solo para strings, false para objetos, sub-arrays o algo que no es array")
    void isTextArray_trueForStringsFalseOtherwise() {
        assertThat(JsonArrays.isTextArray(json("[\"a\",1,true]"))).isFalse();
        assertThat(JsonArrays.isTextArray(json("[null]"))).isFalse();
        assertThat(JsonArrays.isTextArray(json("[\"a\",\"b\"]"))).isTrue();
        assertThat(JsonArrays.isTextArray(json("[{\"id\":1}]"))).isFalse();
        assertThat(JsonArrays.isTextArray(json("[[1]]"))).isFalse();
        assertThat(JsonArrays.isTextArray(json("{}"))).isFalse();
    }
}
