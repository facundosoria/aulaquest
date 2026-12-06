package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.models.ReadableContent;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/** INT-05 / HU15 CI-53: la proyeccion compartida por intentos y vistas previas no expone claves adicionales. */
class VisiblePayloadTest {
    private final JsonMapper mapper = JsonMapper.builder().build();

    @ParameterizedTest
    @EnumSource(ItemType.class)
    @DisplayName("INT-05 / CI-53: cada tipo conserva sus campos publicos y descarta propiedades adicionales")
    void everyTypeProjectsItsPublicFields(final ItemType type) {
        final String expected = switch (type) {
            case MULTIPLE_CHOICE -> "{\"options\":[\"a\",\"b\"],\"multiple_answers\":false}";
            case MATCHING, RANDOM_MATCHING -> "{\"left\":[\"a\"],\"right\":[\"b\"]}";
            case ORDERING -> "{\"items\":[\"a\"]}";
            case SHORT_ANSWER -> "{\"letter\":\"a\",\"mode\":\"STARTS_WITH\"}";
            case OPEN_ANSWER -> "{\"instructions\":\"Explicar\"}";
            case MISSING_WORD -> "{\"text\":\"__\",\"interaction\":\"SELECT\",\"gaps\":[{\"options\":[\"a\",\"b\"]}]}";
            case CLOZE -> "{\"text\":\"__\",\"blanks\":[]}";
            case DRAG_AND_DROP_MARKERS -> "{\"markers\":[\"a\"],\"zones\":[{\"id\":\"z\",\"shape\":\"point\",\"x\":1,\"y\":2}]}";
            case DRAG_AND_DROP_IMAGE -> "{\"image_url\":\"https://example.org/a.png\",\"markers\":[\"a\"],\"zones\":[]}";
            case CALCULATED, CALCULATED_SIMPLE, CALCULATED_MULTIPLE_CHOICE ->
                    "{\"variables\":[{\"name\":\"x\",\"min\":1,\"max\":2,\"type\":\"INTEGER\"}]}";
            default -> "{}";
        };
        final JsonNode source = mapper.readTree(expected);
        ((ObjectNode) source).put("correct_value", true).put("secret", "secreto");
        final ReadableContent.Question question = new ReadableContent.Question(1L, "Pregunta", type.name(),
                BigDecimal.TEN, source, null);
        assertThat(VisiblePayload.of(question, "alumno")).isEqualTo(mapper.readTree(expected));
        assertThat(VisiblePayload.preview(question, "test-private-seed")).isEqualTo(mapper.readTree(expected));
    }

    @Test
    @DisplayName("INT-05 / CI-53: verdadero/falso no publica ningun campo del payload en intento ni vista previa")
    void trueFalseExposesNoArbitraryFields() {
        final ReadableContent.Question question = question("TRUE_FALSE", """
                {"correct_value":true,"value":true,"nested":{"expected_answer":true},"hint":"secreto"}
                """, "{\"correct_value\":true}");
        assertThat(VisiblePayload.of(question, "alumno")).isEqualTo(mapper.createObjectNode());
        assertThat(VisiblePayload.preview(question, "test-private-seed")).isEqualTo(mapper.createObjectNode());
        assertThat(question.payload().has("correct_value")).isTrue();
    }

    @Test
    @DisplayName("INT-05 / CI-53: los huecos proyectan solo sus campos publicos y el subtipo, sin claves anidadas")
    void nestedClozeProjectsOnlyThePublicSubtypePayload() {
        final ReadableContent.Question question = question("CLOZE", """
                {"text":"Uno {0}","expected_answer":"secreto","blanks":[
                  {"secret":"secreto","payload":{"options":["a","b"],"correct_index":0,"nested":{"value":true}}}]}
                """, """
                {"blanks":[{"type":"MULTIPLE_CHOICE","criterion":{"correct_index":0},"points":1}]}
                """);
        for (final JsonNode payload : new JsonNode[]{VisiblePayload.of(question, "alumno"), VisiblePayload.preview(question, "test-private-seed")}) {
            assertThat(payload.path("text").asText()).isEqualTo("Uno {0}");
            assertThat(payload.at("/blanks/0/type").asText()).isEqualTo("MULTIPLE_CHOICE");
            assertThat(payload.at("/blanks/0/payload/options").size()).isEqualTo(2);
            assertThat(payload.at("/blanks/0/payload/multiple_answers").isBoolean()).isTrue();
            assertThat(payload.toString()).doesNotContain("secreto", "correct_index", "nested", "points");
        }
    }

    @Test
    @DisplayName("TIP-01 y TIP-02: mezclar cada hueco con una semilla privada estable")
    void nestedOrderingUsesPrivateStableSeeds() {
        final ReadableContent.Question question = question("CLOZE", """
                {"text":"___ ___", "blanks":[{"payload":{"items":["a","b","c","d","e","f","g","h"]}},
                {"payload":{"right":["a","b","c","d","e","f","g","h"],"left":["1","2"]}}]}
                """, """
                {"blanks":[{"type":"ORDERING","criterion":{}},{"type":"MATCHING","criterion":{}}]}
                """);
        final String ids = "student:1:alumno:content:version";
        final String seed = new ShuffleSeed("private-one").derive(ids);
        final JsonNode first = VisiblePayload.of(question, seed);
        assertThat(first).isEqualTo(VisiblePayload.of(question, new ShuffleSeed("private-one").derive(ids)));
        assertThat(first).isNotEqualTo(VisiblePayload.of(question, new ShuffleSeed("private-two").derive(ids)));
        assertThat(first.at("/blanks/0/payload/items")).isNotEqualTo(question.payload().at("/blanks/0/payload/items"));
        assertThat(first.at("/blanks/1/payload/right")).isNotEqualTo(question.payload().at("/blanks/1/payload/right"));
        assertThat(first.at("/blanks/1/payload/left")).isEqualTo(question.payload().at("/blanks/1/payload/left"));
    }

    private ReadableContent.Question question(final String type, final String payload, final String criterion) {
        return new ReadableContent.Question(1L, "Pregunta", type, new BigDecimal("100.00"),
                mapper.readTree(payload), mapper.readTree(criterion));
    }

    @Test
    @DisplayName("INT-05 / CI-53: las zonas y puntos conservan geometria sin copiar claves adicionales")
    void geometryDropsAdditionalNestedFields() {
        final ReadableContent.Question question = question("DRAG_AND_DROP_IMAGE", """
                {"image_url":"https://example.org/a.png","markers":["a"],"zones":[
                  {"id":"z","shape":"polygon","secret":"secreto","points":[
                    {"x":1,"y":2,"expected_answer":"secreto"}]}]}
                """, "{}");
        final JsonNode visible = VisiblePayload.preview(question, "test-private-seed");
        assertThat(visible.at("/zones/0/points/0")).isEqualTo(mapper.readTree("{\"x\":1,\"y\":2}"));
        assertThat(visible.toString()).doesNotContain("secreto", "secret", "expected_answer");
    }
}
