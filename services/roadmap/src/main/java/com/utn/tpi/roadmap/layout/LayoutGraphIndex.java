package com.utn.tpi.roadmap.layout;

import com.utn.tpi.roadmap.dtos.GraphDtos.NodeResponse;
import com.utn.tpi.roadmap.dtos.GraphDtos.RoadmapResponse;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionResponse;
import com.utn.tpi.roadmap.dtos.RelationDtos.RelationResponse;
import com.utn.tpi.roadmap.dtos.RuleDto;
import com.utn.tpi.roadmap.graph.model.RelationType;
import com.utn.tpi.roadmap.layout.LayoutDocument.Edge;
import com.utn.tpi.roadmap.rules.RuleElementType;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Índice de identidades vigentes, incluidas las hojas de reglas mixtas. */
public final class LayoutGraphIndex {
    /** Tipos tal como los identifica el front. */
    private static final String NODE = "node";
    /** Tipo de región. */
    private static final String SECTION = "section";
    /** Secciones vigentes. */
    private final Set<UUID> regions = new HashSet<>();
    /** Nodos vigentes. */
    private final Set<UUID> nodes = new HashSet<>();
    /** Identidades de relaciones vigentes. */
    private final Map<String, Identity> edges = new HashMap<>();

    private record Identity(String kind, String sourceType, UUID sourceId,
                            String targetType, UUID targetId, UUID relationId) { }

    private LayoutGraphIndex() { }

    /** Construye el índice con el roadmap completo y sus relaciones informativas.
     * @param roadmap contenido vigente
     * @param relations relaciones del roadmap
     * @return índice consultable
     */
    public static LayoutGraphIndex of(RoadmapResponse roadmap, List<RelationResponse> relations) {
        LayoutGraphIndex index = new LayoutGraphIndex();
        roadmap.sections().forEach(index::collectElements);
        roadmap.sections().forEach(index::collectRules);
        relations.stream().filter(relation -> relation.relationType() != RelationType.REQUIRES)
                .forEach(index::collectRelation);
        return index;
    }

    /** Comprueba que la región corresponde a una sección vigente.
     * @param id identificador de sección
     * @return true si pertenece al roadmap
     */
    public boolean containsRegion(UUID id) {
        return regions.contains(id);
    }

    /** Comprueba identidad y extremos de una flecha vigente.
     * @param edge flecha del documento visual
     * @return true si coincide con una relación o regla vigente
     */
    public boolean containsEdge(Edge edge) {
        Identity identity = new Identity(edge.kind(), edge.sourceType(), edge.sourceId(),
                edge.targetType(), edge.targetId(), edge.relationId());
        return identity.equals(edges.get(edge.key()));
    }

    private void collectElements(SectionResponse section) {
        regions.add(section.id());
        section.nodes().forEach(node -> nodes.add(node.id()));
        section.subsections().forEach(this::collectElements);
    }

    private void collectRules(SectionResponse section) {
        if (section.rules().rule() != null) {
            collectRule(section.rules().rule(), SECTION, section.id());
        } else {
            section.rules().prerequisiteSectionIds().forEach(source -> addRequires(SECTION, source,
                    SECTION, section.id()));
        }
        section.nodes().forEach(this::collectNodeRules);
        section.subsections().forEach(this::collectRules);
    }

    private void collectNodeRules(NodeResponse node) {
        if (node.rule() != null) {
            collectRule(node.rule(), NODE, node.id());
        } else {
            node.prerequisiteNodeIds().forEach(source -> addRequires(NODE, source, NODE, node.id()));
        }
    }

    private void collectRule(RuleDto rule, String targetType, UUID targetId) {
        if (rule.elementId() != null) {
            String sourceType = rule.elementType() == null ? targetType
                    : rule.elementType() == RuleElementType.NODE ? NODE : SECTION;
            addRequires(sourceType, rule.elementId(), targetType, targetId);
        } else if (rule.operands() != null) {
            rule.operands().forEach(child -> collectRule(child, targetType, targetId));
        }
    }

    private void addRequires(String sourceType, UUID sourceId, String targetType, UUID targetId) {
        if (!hasElement(sourceType, sourceId) || !hasElement(targetType, targetId)) {
            return;
        }
        String key = LayoutKeys.requires(sourceType, sourceId, targetType, targetId);
        edges.put(key, new Identity("REQUIRES", sourceType, sourceId, targetType, targetId, null));
    }

    private void collectRelation(RelationResponse relation) {
        String type = relation.element().value();
        if (hasElement(type, relation.sourceId()) && hasElement(type, relation.targetId())) {
            String kind = relation.relationType().name();
            edges.put(LayoutKeys.relation(kind, relation.id()), new Identity(kind, type, relation.sourceId(),
                    type, relation.targetId(), relation.id()));
        }
    }

    /** Comprueba si un nodo o sección pertenece al roadmap vigente.
     * @param type tipo de elemento ("node" o "section")
     * @param id identificador del elemento
     * @return true si el elemento existe en el roadmap
     */
    public boolean hasElement(String type, UUID id) {
        return (NODE.equals(type) ? nodes : regions).contains(id);
    }
}
