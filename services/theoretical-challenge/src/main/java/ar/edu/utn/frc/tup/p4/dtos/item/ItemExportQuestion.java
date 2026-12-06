package ar.edu.utn.frc.tup.p4.dtos.item;

import ar.edu.utn.frc.tup.p4.models.ItemType;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import tools.jackson.databind.JsonNode;

import java.util.List;

/**
 * HU114 - Contenido portable de la version vigente; los ids son trazabilidad, no pedidos de alta.
 *
 * @param itemId identidad de origen
 * @param itemVersionId version de origen
 * @param versionNumber numero de version
 * @param type tipo de pregunta
 * @param statement enunciado
 * @param payload contenido visible
 * @param criterion clave privada del docente
 * @param aiCorrection si la respuesta abierta permite sugerencias de correccion por IA
 * @param categories las categorias de la pregunta, primero las subcategorias y despues por nombre; la importacion la
 *                   vuelve a ubicar ahi
 */
public record ItemExportQuestion(@JsonProperty("item_id") Long itemId,
                                 @JsonProperty("item_version_id") Long itemVersionId,
                                 @JsonProperty("version_number") Integer versionNumber,
                                 ItemType type, String statement,
                                 @Schema(implementation = Object.class) JsonNode payload,
                                 @Schema(implementation = Object.class) JsonNode criterion,
                                 @JsonProperty("ai_correction") boolean aiCorrection,
                                 @Schema(description = "Las categorias de la pregunta; vacio si no tiene")
                                 List<ItemExportCategory> categories) {

    /**
     * La primera categoria: la unica que escriben los formatos de una categoria por pregunta (planilla, Moodle).
     *
     * @return la categoria, o {@code null} si no tiene
     */
    @JsonIgnore
    public String category() {
        return categories.isEmpty() ? null : categories.getFirst().category();
    }

    /**
     * La subcategoria de la primera categoria.
     *
     * @return la subcategoria, o {@code null}
     */
    @JsonIgnore
    public String subcategory() {
        return categories.isEmpty() ? null : categories.getFirst().subcategory();
    }
}
