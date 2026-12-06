package ar.edu.utn.frc.tup.p4.dtos.item;

import ar.edu.utn.frc.tup.p4.models.EditClassification;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import tools.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * CI-76 - Las marcas temporales se exponen como Instant en UTC.
 *
 * <p>DTO de respuesta con los datos de un item y su version vigente o creada
 * (HU10, HU12, HU59). El {@code criterion} viaja en esta respuesta porque quien la
 * recibe es siempre el profesor dueno del item, nunca el alumno: esconderselo
 * al alumno es responsabilidad de HU15, no de este endpoint de administracion.</p>
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ItemResponseDto {

    /**
     * Identificador inmutable del item.
     */
    @JsonProperty("item_id")
    private Long itemId;

    /**
     * Identificador especifico de la version del contenido.
     */
    @JsonProperty("item_version_id")
    private Long itemVersionId;

    /**
     * Numero correlativo de version (1 para la inicial, 2 para la primera edicion, etc.).
     */
    @JsonProperty("version_number")
    private Integer versionNumber;

    /**
     * Enunciado o texto de la consigna.
     */
    private String statement;

    /**
     * Uno de los tipos autocorregibles (HU12, HU37).
     */
    private ItemType type;

    /**
     * Lo que ve el alumno (HU12).
     */
    @Schema(implementation = Object.class)
    private JsonNode payload;

    /**
     * La clave de correccion (HU12).
     */
    @Schema(implementation = Object.class)
    private JsonNode criterion;

    /**
     * Identificador del autor de la pregunta.
     */
    @JsonProperty("author_id")
    private String authorId;

    /**
     * Cantidad total de versiones historicas existentes para este item.
     */
    @JsonProperty("total_versions")
    private Integer totalVersions;

    /**
     * Fecha y hora de creacion de esta version.
     */
    @JsonProperty("created_at")
    private Instant createdAt;

    /**
     * HU123: si se pide la sugerencia de correccion con IA de las respuestas a esta version de la pregunta.
     */
    @JsonProperty("ai_correction")
    @Schema(description = "HU123: true si se pide la sugerencia de correccion con IA de las respuestas a esta pregunta "
            + "abierta; false en los demas tipos.")
    private boolean aiCorrection;

    /**
     * CI-67 (HU48): como clasifico el servicio la edicion. Solo en la respuesta de una edicion;
     * en el alta y en la lectura no viaja.
     */
    @JsonProperty("edit_classification")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Schema(description = "HU48: ERRATUM (no se recalcula ninguna nota) o "
            + "RECALCULATION (se pide recalcular las entregas). Solo en la respuesta de PUT /items/{itemId}.")
    private EditClassification editClassification;

    /**
     * HU84: la pregunta del generador de Tema 07 de la que salio el item. Solo viaja si la tiene.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Schema(description = "HU84: origen del item si se importo del generador de Tema 07; ausente si se cargo a mano.")
    private ItemOriginDto origin;

    /**
     * HU89: la publicacion activa en el catalogo, o null si no esta compartida.
     */
    @JsonProperty("sharing_id")
    @Schema(description = "HU89: identificador de la publicacion activa en el catalogo, o null si no esta compartida")
    private UUID sharingId;

    /**
     * HU89: fecha y hora de la publicacion activa en UTC, o null si no esta compartida.
     */
    @JsonProperty("shared_at")
    @Schema(description = "HU89: fecha y hora de la publicacion activa en UTC, o null si no esta compartida")
    private Instant sharedAt;

    /**
     * HU110: las categorias del profesor en las que esta la pregunta, para que el editor las muestre elegidas.
     */
    @Schema(description = "HU110: las categorias del profesor en las que esta la pregunta, por nombre; vacia si "
            + "esta \"Sin categoria\"")
    private List<ItemCategorySummary> categories;
}
