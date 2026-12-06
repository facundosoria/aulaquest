package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.item.ItemExportQuestion;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.io.ByteArrayInputStream;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** HU114/HU108 - El Excel exportado se importa con el lector real, conservando contenido y correccion. */
class XlsxItemFileExporterTest {
    private static final JsonMapper MAPPER = JsonMapper.builder().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).build();
    private final XlsxItemFileExporter exporter = new XlsxItemFileExporter();

    @Test
    @DisplayName("HU114 - Excel conserva los cinco tipos y escribe texto, numeros y booleanos sin formulas")
    void roundTripWithExistingReader() throws Exception {
        final List<ItemExportQuestion> questions = List.of(
                question(ItemType.MULTIPLE_CHOICE, "=SUM(A1:A2)\n¿y las tildes? 🧉",
                        "{\"options\":[\"=1+1\",\"+cmd\",\"@texto\",\"-1\",\"ñ\",\"seis\"]}", "{\"correct_index\":5}"),
                question(ItemType.TRUE_FALSE, "Falso", "{}", "{\"correct_value\":false}"),
                question(ItemType.SHORT_ANSWER, "Nombre", "{}", "{\"answers\":[\"Java\",\"JAVA\"]}"),
                question(ItemType.NUMERIC, "Decimal", "{}", "{\"expected_value\":1234.56,\"tolerance\":0.125}"),
                question(ItemType.OPEN_ANSWER, "Explicar", "{\"instructions\":\"Con ejemplos, y comillas \\\"\\\"\"}", "{}"));
        final byte[] file = exporter.export(questions);
        final var restored = new XlsxItemFileReader(200).read(file);
        assertThat(restored).hasSize(questions.size());
        for (int index = 0; index < questions.size(); index++) {
            final var expected = questions.get(index);
            final var entry = restored.get(index);
            assertThat(entry.problems()).isEmpty();
            assertThat(entry.request().getType()).isEqualTo(expected.type());
            assertThat(entry.request().getStatement()).isEqualTo(expected.statement());
            assertThat(entry.request().getPayload()).isEqualTo(expected.payload());
            if (expected.type() != ItemType.OPEN_ANSWER) {
                assertThat(entry.request().getCriterion()).isEqualTo(expected.criterion());
            }
        }
        try (var workbook = new XSSFWorkbook(new ByteArrayInputStream(file))) {
            final var sheet = workbook.getSheetAt(0);
            assertThat(sheet.getSheetName()).isEqualTo("preguntas");
            assertThat(sheet.getRow(0).getLastCellNum()).isEqualTo((short) 21);
            assertThat(sheet.getRow(1).getCell(1).getCellType()).isEqualTo(CellType.STRING);
            assertThat(sheet.getRow(1).getCell(2).getCellType()).isEqualTo(CellType.STRING);
            assertThat(sheet.getRow(2).getCell(9).getCellType()).isEqualTo(CellType.BOOLEAN);
            assertThat(sheet.getRow(4).getCell(11).getCellType()).isEqualTo(CellType.NUMERIC);
            assertThat(sheet.getPaneInformation().isFreezePane()).isTrue();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"1.1234567890123456789", "9007199254740993", "1e400"})
    @DisplayName("HU114 - un numero que Excel redondearia se rechaza con alternativa JSON")
    void rejectsLossOfNumericPrecision(final String number) {
        assertRejected(question(ItemType.NUMERIC, "Precision", "{}", "{\"expected_value\":" + number + "}"));
    }

    @Test
    @DisplayName("HU114 - rechaza tipos, rubricas guardadas, separadores y opciones que la planilla no conserva")
    void rejectsLossyQuestions() {
        assertRejected(question(ItemType.CLOZE, "Huecos", "{}", "{}"));
        assertRejected(question(ItemType.OPEN_ANSWER, "Rubrica", "{\"instructions\":\"Explicar\"}",
                "{\"rubric_ref\":{\"id\":1,\"version\":1}}"));
        assertRejected(question(ItemType.SHORT_ANSWER, "Separador", "{}", "{\"answers\":[\"a|b\"]}"));
        assertRejected(question(ItemType.MULTIPLE_CHOICE, "Siete", "{\"options\":[\"1\",\"2\",\"3\",\"4\",\"5\",\"6\",\"7\"]}",
                "{\"correct_index\":0}"));
        assertRejected(question(ItemType.TRUE_FALSE, " Espacios ", "{}", "{\"correct_value\":true}"));
    }

    @Test
    @DisplayName("HU114 - un banco vacio genera un Excel valido con encabezado")
    void emptyBankIsReadable() {
        assertThat(new XlsxItemFileReader(200).read(exporter.export(List.of()))).isEmpty();
    }

    private void assertRejected(final ItemExportQuestion question) {
        assertThatThrownBy(() -> exporter.export(List.of(question)))
                .isInstanceOfSatisfying(TheoryException.class, error -> {
                    assertThat(error.code()).isEqualTo(TheoryErrorCode.THEORY_ITEM_EXPORT_NOT_REPRESENTABLE);
                    assertThat(error.params()).containsEntry("format", "xlsx").containsEntry("alternative", "json");
                });
    }

    private static ItemExportQuestion question(final ItemType type, final String statement,
                                               final String payload, final String criterion) {
        return new ItemExportQuestion(123L, 456L, 2, type, statement, MAPPER.readTree(payload), MAPPER.readTree(criterion),
                false, List.of());
    }
}
