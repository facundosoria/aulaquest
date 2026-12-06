package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterResponseDto;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("unit")
@DisplayName("Unit tests for ParameterExportRows")
class ParameterExportRowsTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static ParameterResponseDto parameter(String key, Object value) {
        return ParameterResponseDto.builder().key(key).value(value).build();
    }

    private static List<String> onlyRow(ParameterResponseDto parameter) {
        List<List<String>> rows = ParameterExportRows.of(List.of(parameter), MAPPER);
        assertEquals(1, rows.size());
        return rows.get(0);
    }

    @Test
    @DisplayName("of lists the parameters by the number in the key, as the screen does")
    void of_mixedKeys_followTheOrderOfTheScreen() {
        // GIVEN
        List<ParameterResponseDto> parameters = List.of(
                parameter("PAR-10", 1), parameter("SYS-05", 1), parameter("PAR-02", 1),
                parameter("PAR-5", 1), parameter("custom", 1));

        // WHEN
        List<String> keys = ParameterExportRows.of(parameters, MAPPER).stream().map(row -> row.get(0)).toList();

        // THEN
        // No digits first, then 2, then the two 5s by key, then 10.
        assertEquals(List.of("custom", "PAR-02", "PAR-5", "SYS-05", "PAR-10"), keys);
    }

    @Test
    @DisplayName("of sorts keys whose number does not fit in a long")
    void of_hugeKeyNumber_doesNotOverflow() {
        // GIVEN
        List<ParameterResponseDto> parameters = List.of(
                parameter("PAR-99999999999999999999999", 1), parameter("PAR-1", 1));

        // WHEN
        List<String> keys = ParameterExportRows.of(parameters, MAPPER).stream().map(row -> row.get(0)).toList();

        // THEN
        assertEquals(List.of("PAR-1", "PAR-99999999999999999999999"), keys);
    }

    @Test
    @DisplayName("of tolerates a parameter without key and keeps it first")
    void of_nullKey_sortsFirstWithAnEmptyCell() {
        // GIVEN
        List<ParameterResponseDto> parameters = List.of(parameter("PAR-01", 1), parameter(null, 1));

        // WHEN
        List<List<String>> rows = ParameterExportRows.of(parameters, MAPPER);

        // THEN
        assertEquals("", rows.get(0).get(0));
        assertEquals("PAR-01", rows.get(1).get(0));
    }

    @Test
    @DisplayName("of returns no rows for an empty catalog")
    void of_noParameters_returnsNoRows() {
        // GIVEN / WHEN / THEN
        assertTrue(ParameterExportRows.of(List.of(), MAPPER).isEmpty());
    }

    @Test
    @DisplayName("Every row has one cell per header")
    void of_fullParameter_fillsEveryColumn() {
        // GIVEN
        ParameterResponseDto full = ParameterResponseDto.builder()
                .key("PAR-12").name("Vidas iniciales").description("Vidas al inscribirse").value(3).version(2)
                .status("CONFIRMED").consumers(List.of("T03", "T08"))
                .updatedAt(LocalDateTime.of(2026, 10, 8, 9, 5)).build();

        // WHEN
        List<String> row = onlyRow(full);

        // THEN
        assertEquals(ParameterExportRows.HEADERS.size(), row.size());
        assertEquals(List.of("PAR-12", "Vidas iniciales", "Vidas al inscribirse", "3", "2", "Activo", "T03, T08",
                "08/10/2026 09:05"), row);
    }

    @Test
    @DisplayName("A parameter with only its key fills the other cells with empty text, never null")
    void of_onlyKey_leavesEmptyCells() {
        // GIVEN / WHEN
        List<String> row = onlyRow(parameter("PAR-01", null));

        // THEN
        assertEquals(List.of("PAR-01", "", "", "", "", "Activo", "", ""), row);
    }

    @ParameterizedTest(name = "status {0} -> {1}")
    @CsvSource({"DEPRECATED,Inactivo", "CONFIRMED,Activo", "CANDIDATE,Activo", "SUSPENDED,Activo"})
    @DisplayName("Only a deprecated parameter is inactive, as the status filter of the screen")
    void of_status_isActiveUnlessDeprecated(String status, String expected) {
        // GIVEN
        ParameterResponseDto parameter = ParameterResponseDto.builder().key("PAR-01").status(status).build();

        // WHEN
        List<String> row = onlyRow(parameter);

        // THEN
        assertEquals(expected, row.get(5));
    }

    @Test
    @DisplayName("A plain text value stays as it is, without quotes")
    void of_textValue_isNotQuoted() {
        // GIVEN / WHEN
        List<String> row = onlyRow(parameter("PAR-26", "utn.edu.ar"));

        // THEN
        assertEquals("utn.edu.ar", row.get(3));
    }

    @Test
    @DisplayName("A number, a boolean, a list and an object are written as the JSON the registry stores")
    void of_nonTextValues_areWrittenAsJson() {
        // GIVEN
        Map<String, Object> object = new LinkedHashMap<>();
        object.put("initial_lives", 3);
        object.put("max_lives", 3);

        // WHEN / THEN
        assertEquals("300", onlyRow(parameter("PAR-06", 300)).get(3));
        assertEquals("true", onlyRow(parameter("PAR-99", true)).get(3));
        assertEquals("[1,2,3]", onlyRow(parameter("PAR-98", List.of(1, 2, 3))).get(3));
        assertEquals("{\"initial_lives\":3,\"max_lives\":3}", onlyRow(parameter("PAR-12", object)).get(3));
    }

    @Test
    @DisplayName("A value the mapper cannot write falls back to its text instead of failing the download")
    void of_unserializableValue_fallsBackToItsText() {
        // GIVEN
        Object opaque = new Object() {
            @Override
            public String toString() {
                return "raw-value";
            }
        };

        // WHEN
        List<String> row = onlyRow(parameter("PAR-97", opaque));

        // THEN
        assertEquals("raw-value", row.get(3));
    }

    @Test
    @DisplayName("Only the version is a numeric column")
    void numericColumns_areOnlyTheVersion() {
        // GIVEN / WHEN / THEN
        assertEquals("Versión", ParameterExportRows.HEADERS.get(ParameterExportRows.VERSION_COLUMN));
        assertEquals(Set.of(ParameterExportRows.VERSION_COLUMN), ParameterExportRows.NUMERIC_COLUMNS);
    }
}
