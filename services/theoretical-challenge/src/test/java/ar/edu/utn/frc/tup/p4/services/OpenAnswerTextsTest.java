package ar.edu.utn.frc.tup.p4.services;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.MissingNode;
import tools.jackson.databind.node.NullNode;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** HU107-CA1 · HU36 y HU91: como se leen los textos de una respuesta abierta guardados como JSON. */
class OpenAnswerTextsTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    @Test
    @DisplayName("HU107-CA1 · HU36: las respuestas se indexan por version y gana la primera repetida")
    void responsesAreIndexedByVersionAndTheFirstWins() {
        final Map<Long, JsonNode> responses = OpenAnswerTexts.responsesByVersion(MAPPER,
                "[{\"item_version_id\":5,\"response\":{\"answer\":\"uno\"}},"
                        + "{\"item_version_id\":5,\"response\":{\"answer\":\"dos\"}},"
                        + "{\"item_version_id\":\"x\",\"response\":{\"answer\":\"ajena\"}},"
                        + "{\"response\":{\"answer\":\"sin version\"}}]");

        assertThat(responses).containsOnlyKeys(5L);
        assertThat(responses.get(5L).path("answer").stringValue()).isEqualTo("uno");
    }

    @Test
    @DisplayName("HU107-CA1 · HU36: si el snapshot no es una lista, no hay respuestas")
    void aSnapshotThatIsNotAListHasNoResponses() {
        assertThat(OpenAnswerTexts.responsesByVersion(MAPPER, "{\"item_version_id\":1}")).isEmpty();
        assertThat(OpenAnswerTexts.responsesByVersion(MAPPER, null)).isEmpty();
        assertThat(OpenAnswerTexts.responsesByVersion(MAPPER, "no es json {")).isEmpty();
    }

    @Test
    @DisplayName("HU107-CA1 · HU91: el texto del alumno sale de {answer}, o del texto suelto, o se devuelve tal cual")
    void theStudentTextIsReadFromAnswerOrReturnedAsIs() {
        assertThat(OpenAnswerTexts.answerText(MAPPER.readTree("{\"answer\":\"hola\"}"))).isEqualTo("hola");
        assertThat(OpenAnswerTexts.answerText(MAPPER.readTree("\"suelto\""))).isEqualTo("suelto");
        assertThat(OpenAnswerTexts.answerText(MAPPER.readTree("{\"answer\":7}"))).isEqualTo("{\"answer\":7}");
        assertThat(OpenAnswerTexts.answerText(null)).isNull();
        assertThat(OpenAnswerTexts.answerText(NullNode.getInstance())).isNull();
    }

    @Test
    @DisplayName("HU107-CA1 · HU91: un texto de la pregunta ausente es null; otra forma se devuelve tal cual")
    void aQuestionTextIsNullWhenAbsentAndAsIsWhenNotText() {
        assertThat(OpenAnswerTexts.text(null)).isNull();
        assertThat(OpenAnswerTexts.text(MissingNode.getInstance())).isNull();
        assertThat(OpenAnswerTexts.text(NullNode.getInstance())).isNull();
        assertThat(OpenAnswerTexts.text(MAPPER.readTree("\"consigna\""))).isEqualTo("consigna");
        assertThat(OpenAnswerTexts.text(MAPPER.readTree("[1,2]"))).isEqualTo("[1,2]");
    }

    @Test
    @DisplayName("HU107-CA1 · HU36: leer un JSON nulo o roto da un nodo ausente, sin fallar")
    void readingNullOrBrokenJsonGivesAMissingNode() {
        assertThat(OpenAnswerTexts.read(MAPPER, null).isMissingNode()).isTrue();
        assertThat(OpenAnswerTexts.read(MAPPER, "{roto").isMissingNode()).isTrue();
        assertThat(OpenAnswerTexts.read(MAPPER, "{\"a\":1}").path("a").asInt()).isEqualTo(1);
    }

    @Test
    @DisplayName("Consigna opcional: la consigna del payload gana; sin ella, en blanco o no texto, vale el enunciado")
    void theInstructionsFallBackToTheStatement() {
        assertThat(OpenAnswerTexts.instructionsOrStatement(MAPPER.readTree("{\"instructions\":\"Explica\"}"), "Enunciado"))
                .isEqualTo("Explica");
        assertThat(OpenAnswerTexts.instructionsOrStatement(MAPPER.readTree("{}"), "Enunciado")).isEqualTo("Enunciado");
        assertThat(OpenAnswerTexts.instructionsOrStatement(MAPPER.readTree("{\"instructions\":\"  \"}"), "Enunciado"))
                .isEqualTo("Enunciado");
        assertThat(OpenAnswerTexts.instructionsOrStatement(MissingNode.getInstance(), "Enunciado")).isEqualTo("Enunciado");
    }
}
