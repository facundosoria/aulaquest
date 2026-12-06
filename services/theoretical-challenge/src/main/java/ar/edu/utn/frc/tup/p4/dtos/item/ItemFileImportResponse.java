package ar.edu.utn.frc.tup.p4.dtos.item;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;
import java.util.Map;

/**
 * HU93 (spike) - El resumen de una importacion de preguntas desde un archivo.
 *
 * <p>Los contadores tienen los mismos nombres que el resumen de la carga de alumnos por CSV del front
 * ({@code processed_count}, {@code added_count}, {@code duplicate_count}, {@code rejected_count}), para
 * que la pantalla de importacion siga el mismo patron. Ademas dice cuales filas crearon una pregunta y
 * cuales ya estaban (escenario 1), y los errores de cada fila con la forma de {@code errors[]} del
 * contrato comun de errores (issue #93).</p>
 *
 * @param processedCount cuantas filas se leyeron, sin contar las vacias
 * @param addedCount     cuantas crearon una pregunta
 * @param duplicateCount cuantas ya estaban en el banco
 * @param rejectedCount  cuantas filas no se importaron
 * @param added          las filas que crearon una pregunta
 * @param duplicates     las filas cuya pregunta ya estaba, con la pregunta existente
 * @param errors         un error por problema de fila
 */
@Schema(description = "HU93: resumen de la importacion de preguntas desde un archivo")
public record ItemFileImportResponse(
        @Schema(description = "Filas leidas, sin contar las vacias", example = "10")
        @JsonProperty("processed_count") int processedCount,
        @Schema(description = "Filas que crearon una pregunta en el banco", example = "7")
        @JsonProperty("added_count") int addedCount,
        @Schema(description = "Filas cuya pregunta ya estaba en el banco, importada antes", example = "2")
        @JsonProperty("duplicate_count") int duplicateCount,
        @Schema(description = "Filas que no se importaron por un problema", example = "1")
        @JsonProperty("rejected_count") long rejectedCount,
        @Schema(description = "Las filas que crearon una pregunta")
        List<ImportedRow> added,
        @Schema(description = "Las filas cuya pregunta ya estaba, con el id de la existente")
        List<ImportedRow> duplicates,
        @Schema(description = "Los problemas de las filas que no se importaron")
        List<RowError> errors) {

    /**
     * Una fila que termino en una pregunta del banco.
     *
     * @param rowNumber el numero de fila en el archivo; el encabezado es la 1
     * @param itemId    la pregunta creada o la que ya estaba
     */
    @Schema(description = "Una fila que termino en una pregunta del banco")
    public record ImportedRow(
            @Schema(description = "Numero de fila en el archivo; el encabezado es la 1", example = "2")
            @JsonProperty("row_number") long rowNumber,
            @Schema(description = "La pregunta creada, o la que ya estaba", example = "42")
            @JsonProperty("item_id") Long itemId) {
    }

    /**
     * Un problema de una fila, con la forma de un elemento de {@code errors[]} del contrato de errores.
     *
     * @param rowNumber el numero de fila en el archivo
     * @param field     la columna con el problema, como en el encabezado
     * @param code      el codigo compartido ({@code VALIDATION_REQUIRED}, ...)
     * @param params    {@code rule} con el codigo punteado de la regla
     * @param questionName HU109: el nombre de la pregunta en Moodle, o {@code null} en una planilla
     */
    @Schema(description = "Un problema de una fila del archivo")
    public record RowError(
            @Schema(description = "Numero de fila en el archivo; en Moodle XML o GIFT, la posicion de la pregunta",
                    example = "5")
            @JsonProperty("row_number") long rowNumber,
            @Schema(description = "Columna con el problema, como en el encabezado; en Moodle XML o GIFT, el campo "
                    + "del alta", example = "correct_option")
            String field,
            @Schema(description = "Codigo de validacion compartido", example = "VALIDATION_INVALID_VALUE")
            String code,
            @Schema(description = "'rule' con el codigo punteado de la regla",
                    example = "{\"rule\": \"item.criterion.multiple_choice.correct_index_out_of_range\"}")
            Map<String, Object> params,
            @Schema(description = "HU109: el nombre de la pregunta en Moodle (XML o GIFT), para encontrarla en el "
                    + "archivo; null en una planilla, donde la fila alcanza", example = "Pila LIFO", nullable = true)
            @JsonProperty("question_name") String questionName) {
    }
}
