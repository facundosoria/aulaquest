package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.item.ItemExportQuestion;
import ar.edu.utn.frc.tup.p4.models.ItemOriginSource;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** HU114 - El JSON exportado vuelve al mismo contenido, con altas nuevas y sin confiar en ids ajenos. */
class JsonItemFileReaderTest {
    @ParameterizedTest
    @ValueSource(strings = {"\"true\"", "1", "{}", "[]"})
    @DisplayName("BAN-04 HU123 - ai_correction requiere un booleano, sin coercion silenciosa")
    void invalidAiCorrectionIsRejected(final String value) {
        final String document = "{\"schema_version\":1,\"items\":[{\"type\":\"OPEN_ANSWER\","
                + "\"statement\":\"Abierta\",\"payload\":{},\"ai_correction\":" + value + "}]}";
        final var entry = reader.read(document.getBytes(StandardCharsets.UTF_8)).getFirst();
        assertThat(entry.request()).isNull();
        assertThat(entry.problems()).extracting(problem -> problem.field()).containsExactly("ai_correction");
    }
    private static final JsonMapper MAPPER = JsonMapper.builder().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).build();
    private final JsonItemFileReader reader = new JsonItemFileReader(MAPPER);

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    @DisplayName("BAN-04 HU123 - la marca ai_correction exportada vuelve igual al reimportar")
    void aiCorrectionRoundTrips(final boolean aiCorrection) {
        final var original = new ItemExportQuestion(91L, 82L, 1, ItemType.OPEN_ANSWER, "Abierta",
                MAPPER.readTree("{}"), null, aiCorrection, List.of());
        final var entry = reader.read(new JsonItemFileExporter(MAPPER).export(List.of(original))).getFirst();

        assertThat(entry.problems()).isEmpty();
        assertThat(entry.request().getAiCorrection()).isEqualTo(aiCorrection);
    }

    @Test
    @DisplayName("BAN-04 HU123 - un archivo anterior sin ai_correction no fija la marca y conserva el default del alta")
    void absentAiCorrectionKeepsTheDefault() {
        final String document = "{\"schema_version\":1,\"items\":[{\"type\":\"OPEN_ANSWER\","
                + "\"statement\":\"Abierta\",\"payload\":{}}]}";
        final var entry = reader.read(document.getBytes(StandardCharsets.UTF_8)).getFirst();

        assertThat(entry.problems()).isEmpty();
        assertThat(entry.request().getAiCorrection()).isNull();
    }

    @ParameterizedTest
    @EnumSource(ItemType.class)
    @DisplayName("HU114 - el lector recupera cada tipo sin convertir payload ni criterio; el alta valida despues")
    void exportedContentIsPreserved(final ItemType type) {
        final var original = new ItemExportQuestion(91L, 82L, 3, type, "  ¿Qué imprime?\n🧉  ",
                MAPPER.readTree("{\"nested\":{\"values\":[1,2]}}"),
                MAPPER.readTree("{\"expected_value\":1.1234567890123456789,\"scoring\":{\"mode\":\"WEIGHTED\"}}"), false,
                List.of());
        final byte[] file = new JsonItemFileExporter(MAPPER).export(List.of(original));
        final var entry = reader.read(file).getFirst();
        assertThat(entry.problems()).isEmpty();
        assertThat(entry.rowNumber()).isEqualTo(1);
        final var request = entry.request();
        assertThat(request.getType()).isEqualTo(type);
        assertThat(request.getStatement()).isEqualTo(original.statement());
        assertThat(request.getPayload()).isEqualTo(original.payload());
        assertThat(request.getCriterion()).isEqualTo(original.criterion());
        assertThat(request.getOrigin().source()).isEqualTo(ItemOriginSource.FILE);
        assertThat(request.getOrigin()).isEqualTo(reader.read(file).getFirst().request().getOrigin());
        assertThat(request.getCategoryIds()).isNull();
        assertThat(reader.extensions()).containsExactly("json");
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "[]", "{}", "{\"schema_version\":2,\"items\":[]}",
            "{\"schema_version\":1.0,\"items\":[]}", "{\"schema_version\":\"1\",\"items\":[]}",
            "{\"schema_version\":4294967297,\"items\":[]}", "{\"schema_version\":1,\"items\":{}}",
            "{\"schema_version\":1,\"items\":[", "{\"schema_version\":1,\"items\":[]} {}",
            "{\"schema_version\":1,\"schema_version\":1,\"items\":[]}"})
    @DisplayName("HU114 - rechaza documentos incompletos, concatenados o con un esquema no admitido")
    void rejectsInvalidDocuments(final String document) {
        assertThatThrownBy(() -> reader.read(document.getBytes(StandardCharsets.UTF_8)))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        error -> assertThat(error.getReason()).contains(FileRejections.MALFORMED));
    }

    @Test
    @DisplayName("HU114 - una entrada invalida no desplaza la posicion ni impide leer las siguientes")
    void reportsEachInvalidEntryAndIgnoresForeignMetadata() {
        final String document = """
                {"schema_version":1,"items":[
                  null,
                  {"type":"NOT_A_TYPE"},
                  {"type":"CONVERSATION"},
                  {"type":"TRUE_FALSE"},
                  {"type":"TRUE_FALSE","payload":{},"statement":42},
                  {"type":"TRUE_FALSE","payload":{},"criterion":[]},
                  {"type":"TRUE_FALSE","payload":{},"statement":"Valida","criterion":{"correct_value":true},
                   "origin":{"source":"LLM"},"category_ids":[999],"recalculation_confirmed":true}
                ]}
                """;
        final var entries = reader.read(document.getBytes(StandardCharsets.UTF_8));
        assertThat(entries).hasSize(7);
        assertThat(entries.subList(0, 6)).allSatisfy(entry -> assertThat(entry.problems()).isNotEmpty());
        final var valid = entries.getLast();
        assertThat(valid.rowNumber()).isEqualTo(7);
        assertThat(valid.request().getOrigin().source()).isEqualTo(ItemOriginSource.FILE);
        assertThat(valid.request().getCategoryIds()).isNull();
        assertThat(valid.request().getRecalculationConfirmed()).isNull();
    }

    @Test
    @DisplayName("HU114 - admite BOM y criterio nulo de respuesta abierta; solo UTF-8")
    void readsOpenAnswersAndRejectsNonUtf8() {
        final String document = "\uFEFF{\"schema_version\":1,\"items\":[{\"type\":\"OPEN_ANSWER\","
                + "\"statement\":\"Explicá\",\"payload\":{\"instructions\":\"Desarrollar\"},\"criterion\":null}]}";
        assertThat(reader.read(document.getBytes(StandardCharsets.UTF_8)).getFirst().request().getCriterion()).isNull();
        assertThatThrownBy(() -> reader.read(document.getBytes(StandardCharsets.ISO_8859_1)))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        error -> assertThat(error.getReason()).contains(FileRejections.ENCODING));
        assertThat(reader.read("{\"schema_version\":1,\"items\":[]}".getBytes(StandardCharsets.UTF_8))).isEmpty();
        assertThatThrownBy(() -> reader.read(" \n ".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        error -> assertThat(error.getReason()).contains(FileRejections.EMPTY));
    }
}
