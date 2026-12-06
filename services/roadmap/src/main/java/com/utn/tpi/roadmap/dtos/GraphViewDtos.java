package com.utn.tpi.roadmap.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.utn.tpi.roadmap.dtos.RelationDtos.RelationResponse;
import com.utn.tpi.roadmap.graph.model.RelationType;
import com.utn.tpi.roadmap.models.Biome;
import com.utn.tpi.roadmap.models.IconKey;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;

import java.util.List;
import java.util.UUID;

/**
 * Contrato de {@code GET /roadmaps/{id}/graph} (HT-18, T-18.5): todo lo que
 * la vista de grafo necesita para dibujar un roadmap en una sola llamada.
 */
// Un solo supresor para el archivo, como en RelationDtos: GraphViewNode tiene
// 11 componentes y Checkstyle pide un @param por cada uno.
@SuppressWarnings("PMD.CommentSize")
public interface GraphViewDtos {

    /**
     * El grafo de un roadmap.
     * @param roadmapId roadmap dibujado
     * @param courseId cohorte del curso
     * @param nodes nodos vigentes de todas las unidades
     * @param edges las cinco relaciones, primero los requires
     * @param layout unidades que agrupan los nodos y tipos ocultos
     */
    record GraphView(@JsonProperty("roadmap_id") UUID roadmapId,
                     @JsonProperty("course_id") UUID courseId,
                     List<GraphViewNode> nodes,
                     List<RelationResponse> edges,
                     GraphLayout layout) {
    }

    /**
     * Un nodo para dibujar. Sin posición, el front lo acomoda solo.
     * @param id nodo
     * @param sectionId unidad que lo agrupa
     * @param type tipo del catálogo cerrado (DEC-018)
     * @param name nombre visible
     * @param sortOrder posición dentro de la unidad
     * @param mandatory si es obligatorio
     * @param available interruptor del profesor: si se puede iniciar
     * @param challengePublished el desafío está publicado en el Motor; el nodo abre con ambos
     * @param livesPolicy distingue los desafíos de IA y de recuperación (D2)
     * @param iconKey ícono del catálogo, o null
     * @param x columna guardada, o null si nunca se movió
     * @param y fila guardada, o null si nunca se movió
     */
    record GraphViewNode(UUID id,
                         @JsonProperty("section_id") UUID sectionId,
                         NodeType type,
                         String name,
                         @JsonProperty("sort_order") int sortOrder,
                         boolean mandatory,
                         boolean available,
                         @JsonProperty("challenge_published") boolean challengePublished,
                         @JsonProperty("lives_policy") LivesPolicy livesPolicy,
                         @JsonProperty("icon_key") IconKey iconKey,
                         Integer x,
                         Integer y) {
    }

    /**
     * Lo que ordena el dibujo además de nodos y aristas.
     * @param sections unidades en el orden del roadmap
     * @param hiddenTypes tipos que el alumno no ve; vacío en la vista del alumno
     */
    record GraphLayout(List<GraphViewSection> sections,
                       @JsonProperty("hidden_types") List<RelationType> hiddenTypes) {
    }

    /**
     * Una unidad que agrupa nodos en el grafo.
     * @param id unidad
     * @param name nombre visible
     * @param sortOrder posición en el roadmap; en una zona, entre sus hermanas
     * @param visible si el alumno la ve
     * @param biome bioma del mapa
     * @param parentSectionId unidad que contiene a la zona (T-58.2); null en las raíces
     */
    record GraphViewSection(UUID id, String name, @JsonProperty("sort_order") int sortOrder, boolean visible,
                            Biome biome, @JsonProperty(WireNames.PARENT_SECTION_ID) UUID parentSectionId) {
    }
}
