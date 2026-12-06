package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.models.ReadableContent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/** HU107-CA1 · HU40 y HU74: el subtipo de cada hueco de un CLOZE viaja al alumno, sin la clave. */
class ClozeBlankSubtypesTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private static ReadableContent.Question question(final String type, final String criterion) {
        return new ReadableContent.Question(1L, "enunciado", type, new BigDecimal("10.00"),
                MAPPER.readTree("{}"), criterion == null ? null : MAPPER.readTree(criterion));
    }

    @Test
    @DisplayName("HU107-CA1 · HU40: el tipo de cada hueco de la clave se copia al payload del CLOZE")
    void theTypeOfEachBlankIsCopiedToTheClozePayload() {
        final JsonNode payload = MAPPER.readTree("{\"blanks\":[{\"id\":1},{\"id\":2}]}");
        final ReadableContent.Question cloze = question("CLOZE",
                "{\"blanks\":[{\"type\":\"NUMBER\",\"answer\":42},{\"type\":\"TEXT\",\"answer\":\"x\"}]}");

        final JsonNode result = ClozeBlankSubtypes.withSubtypes(cloze, payload);

        assertThat(result).isSameAs(payload);
        assertThat(result.at("/blanks/0/type").asText()).isEqualTo("NUMBER");
        assertThat(result.at("/blanks/1/type").asText()).isEqualTo("TEXT");
        assertThat(result.toString()).doesNotContain("answer").doesNotContain("42");
    }

    @Test
    @DisplayName("HU107-CA1 · HU40: sin tipo textual en la clave, o con mas huecos que claves, el hueco queda como estaba")
    void blanksWithoutATextualSubtypeOrKeyAreLeftAlone() {
        final JsonNode payload = MAPPER.readTree("{\"blanks\":[{\"id\":1},{\"id\":2},{\"id\":3}]}");
        final ReadableContent.Question cloze = question("CLOZE", "{\"blanks\":[{\"type\":7},{\"type\":\"TEXT\"}]}");

        ClozeBlankSubtypes.withSubtypes(cloze, payload);

        assertThat(payload.at("/blanks/0").has("type")).isFalse();
        assertThat(payload.at("/blanks/1/type").asText()).isEqualTo("TEXT");
        assertThat(payload.at("/blanks/2").has("type")).isFalse();
    }

    @Test
    @DisplayName("HU107-CA1 · HU40: una pregunta que no es CLOZE no se toca")
    void aNonClozeQuestionIsNotTouched() {
        final JsonNode payload = MAPPER.readTree("{\"blanks\":[{\"id\":1}]}");

        final JsonNode result = ClozeBlankSubtypes.withSubtypes(
                question("MULTIPLE_CHOICE", "{\"blanks\":[{\"type\":\"TEXT\"}]}"), payload);

        assertThat(result).isSameAs(payload);
        assertThat(result.toString()).isEqualTo("{\"blanks\":[{\"id\":1}]}");
    }

    @Test
    @DisplayName("HU107-CA1 · HU40: si el payload no es objeto, o faltan los huecos de payload o de clave, no cambia")
    void aPayloadThatIsNotAnObjectOrWithoutBlanksOnEitherSideDoesNotChange() {
        final JsonNode notObject = MAPPER.readTree("[1]");
        assertThat(ClozeBlankSubtypes.withSubtypes(question("CLOZE", "{\"blanks\":[{\"type\":\"TEXT\"}]}"), notObject))
                .isSameAs(notObject);

        final JsonNode noBlanks = MAPPER.readTree("{\"text\":\"a\"}");
        ClozeBlankSubtypes.withSubtypes(question("CLOZE", "{\"blanks\":[{\"type\":\"TEXT\"}]}"), noBlanks);
        assertThat(noBlanks.toString()).isEqualTo("{\"text\":\"a\"}");

        final JsonNode noKeyBlanks = MAPPER.readTree("{\"blanks\":[{\"id\":1}]}");
        ClozeBlankSubtypes.withSubtypes(question("CLOZE", "{\"other\":1}"), noKeyBlanks);
        assertThat(noKeyBlanks.toString()).isEqualTo("{\"blanks\":[{\"id\":1}]}");

        final JsonNode noCriterion = MAPPER.readTree("{\"blanks\":[{\"id\":1}]}");
        ClozeBlankSubtypes.withSubtypes(question("CLOZE", null), noCriterion);
        assertThat(noCriterion.toString()).isEqualTo("{\"blanks\":[{\"id\":1}]}");
    }
}
