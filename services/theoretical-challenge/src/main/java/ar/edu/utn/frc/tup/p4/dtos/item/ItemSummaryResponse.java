package ar.edu.utn.frc.tup.p4.dtos.item;

import ar.edu.utn.frc.tup.p4.models.ItemBankRow;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Fila del listado del banco (HU58): la version vigente de un item, sin su
 * {@code payload} ni su {@code criterion}.
 *
 * <p>HU58 (Seguridad) exige que el listado nunca incluya el {@code criterion}. Se
 * usa un DTO propio en vez de reutilizar {@link ItemResponseDto} porque ese sigue
 * llevando el {@code criterion} en {@code GET /items/&#123;id&#125;}, que el profesor
 * necesita para editar. El listado solo muestra lo que ve la pantalla "Mi banco":
 * enunciado, tipo, version y fecha.</p>
 *
 * @param itemId        identificador inmutable del item
 * @param itemVersionId identificador de la version vigente
 * @param versionNumber numero correlativo de la version vigente
 * @param statement     enunciado o consigna
 * @param type          tipo autocorregible de la version vigente
 * @param authorId      identificador del autor
 * @param totalVersions  cantidad total de versiones historicas del item
 * @param createdAt      fecha y hora de creacion de la version vigente
 * @param usedInContents HU50: en cuantos contenidos se copio la pregunta ("Usada en N cuestionarios")
 * @param sharingId      HU89: identificador de la publicacion activa en el catalogo, o null si no esta compartida
 * @param sharedAt       HU89: fecha y hora de la publicacion activa en UTC, o null si no esta compartida
 * @param categories     HU110: las categorias de la pregunta por nombre; vacia si esta "Sin categoria"
 * @param courseCohortId HU111: el curso de la pregunta, o null si es anterior a HU111
 */
public record ItemSummaryResponse(
        @JsonProperty("item_id") Long itemId,
        @JsonProperty("item_version_id") Long itemVersionId,
        @JsonProperty("version_number") Integer versionNumber,
        String statement,
        ItemType type,
        @JsonProperty("author_id") String authorId,
        @JsonProperty("total_versions") Integer totalVersions,
        @JsonProperty("created_at") Instant createdAt,
        @Schema(description = "HU50: en cuantos contenidos se copio esta pregunta. Arreglarla en el banco no "
                + "cambia esas copias: cada contenido tiene la suya", example = "3")
        @JsonProperty("used_in_contents")
        Long usedInContents,
        @Schema(description = "HU89: identificador de la publicacion activa en el catalogo, o null si no esta compartida")
        @JsonProperty("sharing_id")
        UUID sharingId,
        @Schema(description = "HU89: fecha y hora de la publicacion activa en UTC, o null si no esta compartida")
        @JsonProperty("shared_at")
        Instant sharedAt,
        @Schema(description = "HU110: las categorias del profesor en las que esta la pregunta, por nombre; "
                + "vacia si esta \"Sin categoria\"")
        List<ItemCategorySummary> categories,
        @Schema(description = "HU111: el curso (cohorte de Cursos) en el que esta la pregunta, o null si es "
                + "anterior a HU111 y todavia no tiene curso")
        @JsonProperty("course_cohort_id")
        UUID courseCohortId) {

    /**
     * La fila del listado con sus categorias, que se leen en lote para toda la pagina (HU110).
     *
     * @param row            la fila como la arma la consulta del banco
     * @param itemCategories las categorias de la pregunta
     * @return la fila completa
     */
    public static ItemSummaryResponse of(final ItemBankRow row, final List<ItemCategorySummary> itemCategories) {
        return new ItemSummaryResponse(row.itemId(), row.itemVersionId(), row.versionNumber(), row.statement(),
                row.type(), row.authorId(), row.totalVersions(), row.createdAt(), row.usedInContents(),
                row.sharingId(), row.sharedAt(), itemCategories, row.courseCohortId());
    }
}
