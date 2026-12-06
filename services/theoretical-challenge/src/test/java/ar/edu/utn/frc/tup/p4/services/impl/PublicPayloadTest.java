package ar.edu.utn.frc.tup.p4.services.impl;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import static org.assertj.core.api.Assertions.assertThat;

/** INT-05 / CI-53 - La proyeccion arma un objeto nuevo solo con los campos publicos del tipo. */
class PublicPayloadTest {

    private final JsonMapper mapper = JsonMapper.builder().build();

    @Test
    @DisplayName("INT-05 - sin payload, o con uno que no es objeto, el alumno recibe un objeto vacio")
    void missingOrNonObjectPayloadIsEmpty() {
        assertThat(PublicPayload.project("MULTIPLE_CHOICE", null, null)).isEmpty();
        assertThat(PublicPayload.project("MULTIPLE_CHOICE", mapper.readTree("[\"a\"]"), null)).isEmpty();
        assertThat(PublicPayload.project("MULTIPLE_CHOICE", mapper.readTree("\"a\""), null)).isEmpty();
    }

    @Test
    @DisplayName("INT-05 - un tipo desconocido no publica nada, aunque el payload tenga campos de otro tipo")
    void unknownTypePublishesNothing() {
        assertThat(PublicPayload.project("NEW_TYPE", mapper.readTree("{\"options\":[\"a\"],\"text\":\"x\"}"), null))
                .isEmpty();
    }

    @Test
    @DisplayName("INT-05 - un campo publico con un objeto adentro no se copia: podria esconder la clave")
    void publicFieldHoldingAnObjectIsDropped() {
        final JsonNode payload = mapper.readTree("""
                {"instructions":{"expected_answer":"secreto"},"letter":"a"}
                """);

        assertThat(PublicPayload.project("OPEN_ANSWER", payload, null)).isEmpty();
        assertThat(PublicPayload.project("SHORT_ANSWER", payload, null))
                .isEqualTo(mapper.readTree("{\"letter\":\"a\"}"));
    }

    @Test
    @DisplayName("INT-05 - en las listas de texto solo pasan los textos; objetos y numeros con claves se descartan")
    void listsKeepOnlyTextElements() {
        final JsonNode payload = mapper.readTree("""
                {"options":["a",{"text":"b","correct":true},3,null,"c"],"option_ids":["x","y"]}
                """);

        assertThat(PublicPayload.project("MULTIPLE_CHOICE", payload, null))
                .isEqualTo(mapper.readTree("{\"options\":[\"a\",\"c\"]}"));
    }

    @Test
    @DisplayName("INT-05 - las variables de un calculado no publican su valor ni su formula")
    void variablesDropValueAndFormula() {
        final JsonNode payload = mapper.readTree("""
                {"variables":[{"name":"x","min":1,"max":9,"type":"INTEGER","value":4,"formula":"x*2"}],
                 "formula":"x*2","answer":8}
                """);

        assertThat(PublicPayload.project("CALCULATED", payload, null)).isEqualTo(mapper.readTree(
                "{\"variables\":[{\"name\":\"x\",\"min\":1,\"max\":9,\"type\":\"INTEGER\"}]}"));
    }

    @Test
    @DisplayName("INT-05 - un hueco de CLOZE sin clave no tiene subtipo conocido y su payload sale vacio")
    void clozeBlankWithoutCriterionIsEmpty() {
        final JsonNode payload = mapper.readTree("""
                {"text":"{0}","blanks":[{"payload":{"options":["a"],"correct_index":0}}]}
                """);

        assertThat(PublicPayload.project("CLOZE", payload, null))
                .isEqualTo(mapper.readTree("{\"text\":\"{0}\",\"blanks\":[{\"payload\":{}}]}"));
    }

    @Test
    @DisplayName("INT-05 - cada hueco de MISSING_WORD se proyecta como una opcion multiple, sin su clave")
    void missingWordGapsAreProjectedAsMultipleChoice() {
        final JsonNode payload = mapper.readTree("""
                {"text":"__","interaction":"SELECT","gaps":[{"options":["a","b"],"correct_index":1}]}
                """);

        assertThat(PublicPayload.project("MISSING_WORD", payload, null).toString()).doesNotContain("correct_index");
    }

    @Test
    @DisplayName("INT-05 - el resultado es una copia: cambiarlo no toca la pregunta guardada")
    void resultIsIndependentFromTheStoredPayload() {
        final JsonNode payload = mapper.readTree("{\"options\":[\"a\"]}");

        final ObjectNode visible = PublicPayload.project("MULTIPLE_CHOICE", payload, null);
        visible.withArray("options").add("b");
        visible.put("extra", true);

        assertThat(payload).isEqualTo(mapper.readTree("{\"options\":[\"a\"]}"));
    }
}
