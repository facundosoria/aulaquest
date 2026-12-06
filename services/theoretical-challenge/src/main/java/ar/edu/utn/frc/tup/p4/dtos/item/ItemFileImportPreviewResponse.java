package ar.edu.utn.frc.tup.p4.dtos.item;

import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.services.ItemFileImportService.CategoryStatus;
import ar.edu.utn.frc.tup.p4.services.ItemFileImportService.PreviewStatus;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import tools.jackson.databind.JsonNode;

import java.util.List;

/**
 * La previsualizacion de una importacion: cada pregunta del archivo como quedaria en el banco, antes de crear nada.
 *
 * <p>El profesor elige cuales importar y las manda por {@code row_number} a {@code POST /items/imports?rows=}. Los
 * errores tienen la misma forma que en la importacion ({@link ItemFileImportResponse.RowError}).</p>
 *
 * @param processedCount cuantas preguntas tiene el archivo, sin contar las filas vacias
 * @param validCount     cuantas se pueden importar
 * @param duplicateCount cuantas ya estan en el banco o se repiten en el archivo
 * @param invalidCount   cuantas tienen problemas
 * @param rows           cada pregunta, en el orden del archivo
 */
@Schema(description = "Previsualizacion de la importacion: cada pregunta del archivo, sin crear nada")
public record ItemFileImportPreviewResponse(
        @Schema(description = "Preguntas leidas, sin contar las filas vacias", example = "10")
        @JsonProperty("processed_count") int processedCount,
        @Schema(description = "Preguntas que se pueden importar", example = "7")
        @JsonProperty("valid_count") int validCount,
        @Schema(description = "Preguntas que ya estan en el banco o aparecen antes en el archivo", example = "2")
        @JsonProperty("duplicate_count") int duplicateCount,
        @Schema(description = "Preguntas con problemas, que no se pueden importar", example = "1")
        @JsonProperty("invalid_count") int invalidCount,
        @Schema(description = "Cada pregunta del archivo, en orden")
        List<Row> rows) {

    /**
     * Una pregunta del archivo.
     *
     * @param rowNumber         la fila de la planilla o la posicion de la pregunta: lo que se manda en {@code rows}
     * @param questionName      el nombre de la pregunta en Moodle, o {@code null} en una planilla
     * @param status            si se puede importar, si ya esta o si tiene problemas
     * @param type              el tipo, o {@code null} si no se pudo leer
     * @param statement         el enunciado, o {@code null} si la pregunta no se pudo armar
     * @param payload           el contenido visible, o {@code null}
     * @param criterion         la clave de correccion, o {@code null}
     * @param categories        donde iria la pregunta: una categoria por formato, varias en el respaldo JSON
     * @param errors            los problemas, vacio si se puede importar
     * @param warnings          lo que haria fallar una pregunta valida al importar todas: una categoria nueva que ya no
     *                          entra en el curso
     */
    @Schema(description = "Una pregunta del archivo en la previsualizacion")
    public record Row(
            @Schema(description = "Fila de la planilla o posicion de la pregunta; es lo que se manda en 'rows' para "
                    + "importarla", example = "2")
            @JsonProperty("row_number") long rowNumber,
            @Schema(description = "El nombre de la pregunta en Moodle (XML o GIFT); null en una planilla",
                    example = "Pila LIFO", nullable = true)
            @JsonProperty("question_name") String questionName,
            @Schema(description = "VALID: se puede importar; DUPLICATE: ya esta en el banco o aparece antes en el "
                    + "archivo, importarla no crea otra; INVALID: tiene problemas y no se importa")
            PreviewStatus status,
            @Schema(description = "Tipo de la pregunta; null si no se pudo armar", nullable = true)
            ItemType type,
            @Schema(description = "Enunciado; null si no se pudo armar", nullable = true)
            String statement,
            @Schema(implementation = Object.class, description = "Contenido visible, como en el alta", nullable = true)
            JsonNode payload,
            @Schema(implementation = Object.class, description = "Clave de correccion, como en el alta", nullable = true)
            JsonNode criterion,
            @Schema(description = "Donde iria la pregunta: vacio sin categoria, una en planilla y Moodle, varias en el "
                    + "respaldo JSON")
            List<Category> categories,
            @Schema(description = "Los problemas de la pregunta, con la misma forma que en la importacion")
            List<ItemFileImportResponse.RowError> errors,
            @Schema(description = "Avisos de una pregunta VALID que fallaria si se importan todas las validas: su "
                    + "categoria o subcategoria nueva ya no entra en el curso (rule item.category.limit_reached o "
                    + "item.category.subcategory_limit_reached). Eligiendo menos filas con categorias nuevas puede entrar.")
            List<ItemFileImportResponse.RowError> warnings) {
    }

    /**
     * Una categoria de una pregunta.
     *
     * @param category          la categoria elegida en el archivo, o {@code null}
     * @param subcategory       la subcategoria elegida en el archivo, o {@code null}
     * @param categoryStatus    si la categoria ya existe en el banco del curso o se crea al importar
     * @param subcategoryStatus lo mismo para la subcategoria
     */
    @Schema(description = "Una categoria de una pregunta en la previsualizacion")
    public record Category(
            @Schema(description = "Categoria del banco elegida en el archivo", example = "Estructuras", nullable = true)
            String category,
            @Schema(description = "Subcategoria dentro de la categoria", example = "Pilas", nullable = true)
            String subcategory,
            @Schema(description = "EXISTING si la categoria ya esta en el banco del curso, NEW si se crea al importar; "
                    + "null sin categoria o si no se puede crear (nombre demasiado largo)", nullable = true)
            @JsonProperty("category_status") CategoryStatus categoryStatus,
            @Schema(description = "EXISTING si la subcategoria ya esta dentro de la categoria, NEW si se crea al "
                    + "importar; null sin subcategoria o si no se puede crear (sin categoria, nombre demasiado largo)",
                    nullable = true)
            @JsonProperty("subcategory_status") CategoryStatus subcategoryStatus) {
    }
}
