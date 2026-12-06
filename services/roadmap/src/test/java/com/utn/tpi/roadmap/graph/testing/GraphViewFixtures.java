package com.utn.tpi.roadmap.graph.testing;

import com.utn.tpi.roadmap.dtos.GraphDtos.NodeRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.NodeResponse;
import com.utn.tpi.roadmap.dtos.GraphDtos.RoadmapResponse;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionPrerequisites;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionResponse;
import com.utn.tpi.roadmap.dtos.RelationDtos.RelationElement;
import com.utn.tpi.roadmap.dtos.RelationDtos.RelationResponse;
import com.utn.tpi.roadmap.graph.model.RelationType;
import com.utn.tpi.roadmap.models.Biome;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.models.PrerequisiteMode;

import java.util.List;
import java.util.UUID;

/**
 * Lecturas del editor armadas a mano para probar la vista de grafo
 * (HT-18, T-18.5), siempre con ids nuevos.
 */
public final class GraphViewFixtures {

    private GraphViewFixtures() {
    }

    /**
     * Roadmap con las unidades dadas.
     * @param sections unidades del roadmap
     * @return el roadmap como lo devuelve el editor
     */
    public static RoadmapResponse roadmap(SectionResponse... sections) {
        return new RoadmapResponse(UUID.randomUUID(), UUID.randomUUID(), false, List.of(sections));
    }

    /**
     * Unidad visible con sus nodos.
     * @param name nombre
     * @param sortOrder posición
     * @param nodes nodos de la unidad
     * @return la unidad
     */
    public static SectionResponse section(String name, int sortOrder, NodeResponse... nodes) {
        return section(name, sortOrder, true, nodes);
    }

    /**
     * Unidad con su visibilidad.
     * @param name nombre
     * @param sortOrder posición
     * @param visible si el alumno la ve
     * @param nodes nodos de la unidad
     * @return la unidad
     */
    public static SectionResponse section(String name, int sortOrder, boolean visible, NodeResponse... nodes) {
        return new SectionResponse(UUID.randomUUID(), name, sortOrder, visible, Biome.MEADOW,
                new SectionPrerequisites(PrerequisiteMode.AND, List.of(), null), List.of(nodes));
    }

    /**
     * Zona dentro de una unidad (T-58.2), con su visibilidad.
     * @param parent unidad que la contiene
     * @param name nombre
     * @param visible si el alumno la ve
     * @param nodes nodos de la zona
     * @return la zona, apuntando a su padre
     */
    public static SectionResponse zone(SectionResponse parent, String name, boolean visible, NodeResponse... nodes) {
        return new SectionResponse(UUID.randomUUID(), name, 1, visible, Biome.MEADOW,
                new SectionPrerequisites(PrerequisiteMode.AND, List.of(), null), List.of(nodes), null, null,
                parent.id(), null, List.of());
    }

    /**
     * Nodo de lectura con posición.
     * @param name nombre
     * @param x columna en el grafo, o null
     * @param y fila en el grafo, o null
     * @return el nodo
     */
    public static NodeResponse node(String name, Integer x, Integer y) {
        NodeRequest data = new NodeRequest(NodeType.CONTENT,name,1,null,true,LivesPolicy.STANDARD,null,null,null,null,null,x,y,null,null,null,null,null,null,null,null, null, null, null);
        return new NodeResponse(UUID.randomUUID(), PrerequisiteMode.AND, List.of(), true, null, false, true, data, null,
                null, false, null, null, null, null, false);
    }

    /**
     * Arista entre dos nodos.
     * @param type tipo del catálogo
     * @param source nodo de origen
     * @param target nodo de destino
     * @param visible si el alumno la ve
     * @return la arista
     */
    public static RelationResponse nodeEdge(RelationType type, NodeResponse source, NodeResponse target,
                                            boolean visible) {
        return new RelationResponse(UUID.randomUUID(), RelationElement.NODE, source.id(), target.id(), type,
                null, visible, type.affectsUnlock());
    }

    /**
     * Arista visible entre dos unidades.
     * @param type tipo del catálogo
     * @param source unidad de origen
     * @param target unidad de destino
     * @return la arista
     */
    public static RelationResponse sectionEdge(RelationType type, SectionResponse source, SectionResponse target) {
        return new RelationResponse(UUID.randomUUID(), RelationElement.SECTION, source.id(), target.id(), type,
                null, true, type.affectsUnlock());
    }
}
