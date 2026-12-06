package com.utn.tpi.roadmap.support;

import com.utn.tpi.roadmap.dtos.GraphDtos.NodeRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionRequest;
import com.utn.tpi.roadmap.dtos.RelationDtos.RelationRequest;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.services.GraphService;

import java.util.UUID;

/**
 * Datos de prueba de las relaciones con tipo (HU-65, T-65.5): un roadmap con
 * dos unidades y dos nodos en la primera, armado por el editor real, y los
 * pedidos de alta que usan los tests del servicio y del controller.
 */
public final class TypedRelationFixtures {

    private TypedRelationFixtures() {
    }

    /**
     * Arma un roadmap principal nuevo para la cohorte con dos unidades y dos
     * nodos de contenido en la primera.
     *
     * @param graph editor real del roadmap
     * @param roadmaps roadmaps, para leer el id del principal
     * @param courseCohortId cohorte nueva del caso
     * @return los ids de las piezas creadas
     */
    public static TwoUnits twoUnits(GraphService graph, RoadmapRepository roadmaps, UUID courseCohortId) {
        UUID firstSection = graph.createSection(courseCohortId, new SectionRequest("Fundamentos", 1)).id();
        UUID secondSection = graph.createSection(courseCohortId, new SectionRequest("Estructuras", 2)).id();
        UUID roadmapId = roadmaps.findByCourseCohortIdAndPrimaryTrue(courseCohortId).orElseThrow().getId();
        UUID variables = contentNode(graph, firstSection, "Variables", 1);
        UUID loops = contentNode(graph, firstSection, "Bucles", 2);
        return new TwoUnits(courseCohortId, roadmapId, firstSection, secondSection, variables, loops);
    }

    /**
     * Nodo de contenido obligatorio en la unidad.
     *
     * @param graph editor real del roadmap
     * @param sectionId unidad
     * @param name nombre visible, único en la unidad
     * @param sortOrder posición
     * @return el id del nodo
     */
    public static UUID contentNode(GraphService graph, UUID sectionId, String name, int sortOrder) {
        return graph.createNode(sectionId, new NodeRequest(NodeType.CONTENT,name,sortOrder,null,true,LivesPolicy.STANDARD,null,null,null,"https://example.com/guia",com.utn.tpi.roadmap.models.ResourceType.PDF,null,null,null,null,null,null,null,null,null,null,null,null, null)).id();
    }

    /**
     * Pedido de alta sin nombre propio y con la visibilidad por defecto.
     *
     * @param sourceId origen
     * @param targetId destino
     * @param type valor de la API, por ejemplo {@code related_to}
     * @return el pedido
     */
    public static RelationRequest relation(UUID sourceId, UUID targetId, String type) {
        return new RelationRequest(sourceId, targetId, type, null, null);
    }

    /**
     * Cuerpo JSON de un alta, tal como lo manda el front.
     *
     * @param sourceId origen
     * @param targetId destino
     * @param type valor de la API
     * @return el JSON del pedido
     */
    public static String relationJson(UUID sourceId, UUID targetId, String type) {
        return "{\"source_id\":\"" + sourceId + "\",\"target_id\":\"" + targetId
                + "\",\"relation_type\":\"" + type + "\"}";
    }

    /**
     * Piezas de un roadmap de prueba.
     *
     * @param courseCohortId cohorte del roadmap
     * @param roadmapId roadmap principal
     * @param firstSection primera unidad, con los dos nodos
     * @param secondSection segunda unidad, vacía
     * @param variables primer nodo de la primera unidad
     * @param loops segundo nodo de la primera unidad
     */
    @SuppressWarnings("PMD.CommentSize")
    public record TwoUnits(UUID courseCohortId, UUID roadmapId, UUID firstSection, UUID secondSection,
                           UUID variables, UUID loops) {
    }
}
