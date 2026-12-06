package com.utn.tpi.roadmap.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonValue;
import com.utn.tpi.roadmap.entities.NodePrerequisiteEntity;
import com.utn.tpi.roadmap.entities.SectionPrerequisiteEntity;
import com.utn.tpi.roadmap.entities.TypedRelationEntity;
import com.utn.tpi.roadmap.graph.model.RelationType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;

/**
 * Contratos REST de las relaciones con tipo de un roadmap (HU-65, T-65.5).
 */
// Un solo supresor para el archivo: RelationResponse tiene 8 componentes y
// Checkstyle pide un @param por cada uno, que no entra en las 6 líneas de PMD.
@SuppressWarnings("PMD.CommentSize")
public interface RelationDtos {

    /**
     * Nivel de las dos piezas que une una relación.
     */
    @Schema(description = "Nivel de la relación: entre nodos o entre secciones")
    enum RelationElement {

        /** Nodo con nodo. */
        NODE("node"),

        /** Sección con sección. */
        SECTION("section");

        /** Valor en el JSON de la API. */
        private final String wireValue;

        RelationElement(String serializedValue) {
            wireValue = serializedValue;
        }

        /** @return el valor que viaja en el JSON */
        @JsonValue
        public String value() {
            return wireValue;
        }
    }

    /**
     * Alta de una relación informativa. El nivel (nodos o secciones) sale de
     * las piezas: tienen que ser las dos del mismo nivel y del roadmap.
     * @param sourceId nodo o sección de origen
     * @param targetId nodo o sección de destino
     * @param relationType tipo del catálogo, por ejemplo {@code related_to}
     * @param label nombre propio de la arista; opcional
     * @param visible si el alumno ve la arista; null = sí
     */
    record RelationRequest(@NotNull @JsonProperty("source_id") UUID sourceId,
                           @NotNull @JsonProperty("target_id") UUID targetId,
                           @NotBlank @JsonProperty("relation_type") String relationType,
                           @Size(max = RelationRequest.LABEL_MAX_LENGTH) String label,
                           Boolean visible) {

        /** Largo máximo del nombre propio de una arista (columna label de V38). */
        public static final int LABEL_MAX_LENGTH = 80;
    }

    /**
     * Edición parcial de una relación informativa: null no toca el campo.
     * @param relationType tipo del catálogo; {@code requires} no se edita acá
     * @param label nombre propio de la arista; cadena vacía lo borra
     * @param visible si el alumno ve la arista; null no la cambia
     */
    record RelationPatch(@Size(max = RelationRequest.LABEL_MAX_LENGTH)
                         @JsonProperty("relation_type") String relationType,
                         @Size(max = RelationRequest.LABEL_MAX_LENGTH) String label,
                         Boolean visible) {
    }

    /**
     * Una relación del roadmap, de cualquiera de los cinco tipos. Las de tipo
     * {@code requires} salen de los prerrequisitos y se editan con las reglas.
     * @param id relación, o arista de prerrequisito si es {@code requires}
     * @param element si une nodos o secciones
     * @param sourceId origen; en {@code requires}, lo que hay que cumplir antes
     * @param targetId destino; en {@code requires}, lo que queda bloqueado
     * @param relationType tipo del catálogo
     * @param label nombre propio; null = el nombre del tipo
     * @param visible si el alumno ve la arista
     * @param affectsUnlock true solo en {@code requires} (HU-65 CA4)
     */
    record RelationResponse(UUID id,
                            RelationElement element,
                            @JsonProperty("source_id") UUID sourceId,
                            @JsonProperty("target_id") UUID targetId,
                            @JsonProperty("relation_type") RelationType relationType,
                            String label,
                            boolean visible,
                            @JsonProperty("affects_unlock") boolean affectsUnlock) {

        /**
         * Relación informativa guardada en {@code node_relation} o {@code section_relation}.
         * @param relation fila guardada
         * @param element nivel de la tabla de origen
         * @return la relación para la API
         */
        public static RelationResponse from(TypedRelationEntity relation, RelationElement element) {
            RelationType type = relation.getRelationType();
            return new RelationResponse(relation.getId(), element, relation.getSourceId(), relation.getTargetId(),
                    type, relation.getLabel(), relation.isVisible(), type.affectsUnlock());
        }

        /**
         * Prerrequisito entre nodos visto como {@code requires}: el origen es el
         * prerrequisito y el destino el nodo que lo exige.
         * @param edge arista de {@code node_prerequisite}
         * @return la relación para la API
         */
        public static RelationResponse requires(NodePrerequisiteEntity edge) {
            return new RelationResponse(edge.getId(), RelationElement.NODE, edge.getPrerequisiteNodeId(),
                    edge.getNodeId(), RelationType.REQUIRES, null, true, true);
        }

        /**
         * Requisito entre secciones visto como {@code requires}.
         * @param edge arista de {@code section_prerequisite}
         * @return la relación para la API
         */
        public static RelationResponse requires(SectionPrerequisiteEntity edge) {
            return new RelationResponse(edge.getId(), RelationElement.SECTION, edge.getPrerequisiteSectionId(),
                    edge.getSectionId(), RelationType.REQUIRES, null, true, true);
        }
    }

    /**
     * Reemplazo de los tipos ocultos del roadmap: los que no vienen se muestran.
     * @param hiddenTypes tipos a ocultar, por ejemplo {@code ["belongs_to"]}
     */
    record HiddenTypesRequest(@NotNull @JsonProperty("hidden_types") List<@NotBlank String> hiddenTypes) {
    }

    /**
     * Tipos ocultos vigentes del roadmap, en el orden del catálogo.
     * @param roadmapId roadmap
     * @param hiddenTypes tipos que el alumno no ve en el mapa
     */
    record HiddenTypesResponse(@JsonProperty("roadmap_id") UUID roadmapId,
                               @JsonProperty("hidden_types") List<RelationType> hiddenTypes) {
    }
}
