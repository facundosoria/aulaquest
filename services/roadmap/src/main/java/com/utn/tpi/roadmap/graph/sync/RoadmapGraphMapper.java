package com.utn.tpi.roadmap.graph.sync;

import com.utn.tpi.roadmap.dtos.RelationDtos.RelationElement;
import com.utn.tpi.roadmap.graph.model.FlatNodePrerequisite;
import com.utn.tpi.roadmap.graph.model.FlatSectionPrerequisite;
import com.utn.tpi.roadmap.graph.model.GraphEdge;
import com.utn.tpi.roadmap.graph.model.GraphNode;
import com.utn.tpi.roadmap.graph.model.StoredRuleDocument;
import com.utn.tpi.roadmap.graph.model.GraphRoadmap;
import com.utn.tpi.roadmap.graph.model.GraphRule;
import com.utn.tpi.roadmap.graph.model.GraphSection;
import com.utn.tpi.roadmap.graph.model.GroupOperand;
import com.utn.tpi.roadmap.graph.model.NodeOperand;
import com.utn.tpi.roadmap.graph.model.NodeRelation;
import com.utn.tpi.roadmap.graph.model.SectionOperand;
import com.utn.tpi.roadmap.graph.model.SectionRelation;
import com.utn.tpi.roadmap.graph.sync.RoadmapSnapshot.FlatEdge;
import com.utn.tpi.roadmap.graph.sync.RoadmapSnapshot.FlatRules;
import com.utn.tpi.roadmap.graph.sync.RoadmapSnapshot.NodeData;
import com.utn.tpi.roadmap.graph.sync.RoadmapSnapshot.RelationData;
import com.utn.tpi.roadmap.graph.sync.RoadmapSnapshot.SectionData;
import com.utn.tpi.roadmap.models.Node;
import com.utn.tpi.roadmap.models.PrerequisiteMode;
import com.utn.tpi.roadmap.models.Section;
import com.utn.tpi.roadmap.rules.RuleElementType;
import com.utn.tpi.roadmap.rules.RuleGroup;
import com.utn.tpi.roadmap.rules.RuleLeaf;
import com.utn.tpi.roadmap.rules.RuleNode;
import lombok.NoArgsConstructor;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Convierte la foto de Postgres de un roadmap en el modelo de Neo4j de T-16.4
 * (T-18.3, DEC-021): mismo id para cada pieza y la misma regla que evalúa el gate.
 */
@Component
@NoArgsConstructor
public class RoadmapGraphMapper {

    // Las reglas no tienen id propio en Postgres (los árboles planos se arman
    // al vuelo), así que el id de cada grupo y de cada operando sale del dueño
    // y de su lugar en el árbol: proyectar dos veces da los mismos ids y
    // MERGE no duplica nada.

    /**
     * Arma el grafo del roadmap; cada pieza aparece una sola vez, con un único objeto.
     *
     * @param snapshot estructura vigente leída de Postgres
     * @return el roadmap listo para guardar en Neo4j
     */
    public GraphRoadmap map(RoadmapSnapshot snapshot) {
        GraphRoadmap roadmap = roadmap(snapshot);
        Map<UUID, GraphSection> sections = new HashMap<>();
        Map<UUID, GraphNode> nodes = new HashMap<>();
        for (SectionData data : snapshot.sections()) {
            GraphSection section = section(data);
            sections.put(section.getId(), section);
            roadmap.getSections().add(section);
            for (NodeData nodeData : data.nodes()) {
                GraphNode node = node(nodeData);
                nodes.put(node.getId(), node);
                section.getNodes().add(node);
            }
        }
        // Una zona sigue colgando del roadmap como toda unidad; HAS_SUBSECTION
        // dice además de qué unidad es (T-58.2).
        for (SectionData data : snapshot.sections()) {
            GraphSection parent = sections.get(data.section().getParentSectionId());
            if (parent != null) {
                parent.getSubsections().add(sections.get(data.section().getId()));
            }
        }
        for (SectionData data : snapshot.sections()) {
            sections.get(data.section().getId()).setUnlockedBy(rule(data.section().getId(), data.rule(), sections,
                    nodes));
            for (NodeData nodeData : data.nodes()) {
                nodes.get(nodeData.node().getId()).setUnlockedBy(rule(nodeData.node().getId(), nodeData.rule(),
                        sections, nodes));
            }
        }
        for (SectionData data : snapshot.sections()) {
            addFlatEdges(sections.get(data.section().getId()), data.flat(), sections);
            for (NodeData nodeData : data.nodes()) {
                addFlatEdges(nodes.get(nodeData.node().getId()), nodeData.flat(), nodes);
            }
        }
        snapshot.relations().forEach(relation -> addRelation(relation, sections, nodes));
        return roadmap;
    }

    /**
     * Id estable derivado de un dueño y un lugar dentro de su regla.
     *
     * @param ownerId nodo o unidad dueño de la regla
     * @param path lugar en el árbol, por ejemplo {@code rule/0/1}
     * @return siempre el mismo UUID para el mismo dueño y lugar
     */
    static UUID derivedId(UUID ownerId, String path) {
        return UUID.nameUUIDFromBytes((ownerId + "/" + path).getBytes(StandardCharsets.UTF_8));
    }

    private static GraphRoadmap roadmap(RoadmapSnapshot snapshot) {
        GraphRoadmap roadmap = new GraphRoadmap();
        roadmap.setId(snapshot.roadmap().id());
        roadmap.setCourseCohortId(snapshot.roadmap().courseCohortId());
        roadmap.setPrimary(snapshot.roadmap().primary());
        roadmap.setName(snapshot.roadmap().name());
        roadmap.setArchived(snapshot.roadmap().archived());
        roadmap.setCreatedAt(snapshot.roadmap().createdAt());
        roadmap.setHiddenRelationTypes(snapshot.hiddenTypes().stream().sorted().toList());
        return roadmap;
    }

    private static GraphSection section(SectionData data) {
        Section source = data.section();
        GraphSection section = new GraphSection();
        section.setId(source.getId());
        section.setName(source.getName());
        section.setSortOrder(source.getSortOrder());
        section.setCourseSectionId(source.getCourseSectionId());
        section.setBiome(source.getBiome());
        section.setVisible(source.isVisible());
        section.setAvailableFrom(source.getAvailableFrom());
        section.setAvailableUntil(source.getAvailableUntil());
        section.setCreatedAt(data.createdAt());
        section.setPrerequisiteMode(modeOf(source.getPrerequisiteMode()));
        section.setStoredRule(data.flat().storedRule());
        section.setStoredRuleJson(StoredRuleDocument.encode(data.flat().rawTree()));
        section.setGateRulesVersion(StoredRuleDocument.VERSION);
        section.setRequirementIds(new ArrayList<>(data.flat().requirementIds()));
        return section;
    }

    private static GraphNode node(NodeData data) {
        Node source = data.node();
        GraphNode node = new GraphNode();
        node.setId(source.getId());
        node.setType(source.getType());
        node.setName(source.getName());
        node.setDescription(source.getDescription());
        node.setIconKey(source.getIconKey());
        node.setSortOrder(source.getSortOrder());
        node.setMandatory(source.isMandatory());
        node.setLivesPolicy(source.getLivesPolicy());
        node.setAvailable(source.isAvailable());
        node.setAvailableFrom(source.getAvailableFrom());
        node.setAvailableUntil(source.getAvailableUntil());
        node.setAllowedRetries(source.getAllowedRetries());
        node.setTimeLimitMinutes(source.getTimeLimitMinutes());
        node.setAllowedItemEffects(source.getAllowedItemEffects());
        node.setUsesAi(source.getUsesAi());
        node.setAiMode(source.getAiMode());
        node.setAgentLevel(source.getAgentLevel());
        node.setAiRoles(source.getAiRoles());
        node.setChallengeUnavailable(source.isChallengeUnavailable());
        node.setChallengePublished(source.isChallengePublished());
        node.setChallengeId(source.getChallengeId());
        node.setContentId(source.getContentId());
        node.setDifficulty(source.getDifficulty());
        node.setResourceUrl(source.getResourceUrl());
        node.setResourceType(source.getResourceType());
        node.setBiome(source.getBiome());
        node.setX(source.getPositionX());
        node.setY(source.getPositionY());
        node.setCreatedAt(data.createdAt());
        node.setPrerequisiteMode(modeOf(source.getPrerequisiteMode()));
        node.setStoredRule(data.flat().storedRule());
        node.setStoredRuleJson(StoredRuleDocument.encode(data.flat().rawTree()));
        node.setGateRulesVersion(StoredRuleDocument.VERSION);
        node.setRequirementIds(new ArrayList<>(data.flat().requirementIds()));
        return node;
    }

    // Una regla vacía (sin operandos ni XP mínimo) es «no pide nada»: el nodo
    // o la unidad quedan sin UNLOCKED_BY, igual que en el gate.
    private static GraphRule rule(UUID ownerId, RuleGroup group, Map<UUID, GraphSection> sections,
                                  Map<UUID, GraphNode> nodes) {
        if (group == null || group.isEmpty() && group.minXp() == null) {
            return null;
        }
        return group(ownerId, "rule", group, sections, nodes);
    }

    private static GraphRule group(UUID ownerId, String path, RuleGroup group, Map<UUID, GraphSection> sections,
                                   Map<UUID, GraphNode> nodes) {
        GraphRule rule = new GraphRule();
        rule.setId(derivedId(ownerId, path));
        rule.setOp(group.op());
        rule.setMinXp(group.minXp());
        List<RuleNode> operands = group.operands();
        for (int index = 0; index < operands.size(); index++) {
            String operandPath = path + "/" + index;
            RuleNode operand = operands.get(index);
            if (operand instanceof RuleGroup child) {
                rule.getGroupOperands().add(groupOperand(derivedId(ownerId, operandPath), index,
                        group(ownerId, operandPath, child, sections, nodes)));
            } else if (operand instanceof RuleLeaf leaf) {
                addLeaf(rule, Operand.at(derivedId(ownerId, operandPath), index, leaf.elementId(),
                        leaf.elementType()), sections, nodes);
            }
        }
        return rule;
    }

    private static GroupOperand groupOperand(UUID edgeId, int position, GraphRule target) {
        GroupOperand edge = new GroupOperand();
        edge.setId(edgeId);
        edge.setPosition(position);
        edge.setTarget(target);
        return edge;
    }

    // Una hoja que apunta a una pieza dada de baja no se copia: el gate
    // tampoco la exige, porque ya no hay forma de completarla. El tipo
    // explícito de la hoja decide si el operando apunta a un nodo o a una
    // unidad; en las reglas heredadas, sin tipo, manda la pieza que existe.
    private static void addLeaf(GraphRule rule, Operand leaf, Map<UUID, GraphSection> sections,
                                Map<UUID, GraphNode> nodes) {
        GraphSection section = sections.get(leaf.elementId());
        GraphNode node = nodes.get(leaf.elementId());
        if (leaf.elementType() == RuleElementType.SECTION && section != null) {
            rule.getSectionOperands().add(sectionOperand(leaf, section));
        } else if (node != null) {
            rule.getNodeOperands().add(nodeOperand(leaf, node));
        } else if (section != null) {
            rule.getSectionOperands().add(sectionOperand(leaf, section));
        }
    }

    private static NodeOperand nodeOperand(Operand leaf, GraphNode target) {
        NodeOperand edge = new NodeOperand();
        edge.setId(leaf.edgeId());
        edge.setPosition(leaf.position());
        edge.setElementType(leaf.elementType());
        edge.setTarget(target);
        return edge;
    }

    private static SectionOperand sectionOperand(Operand leaf, GraphSection target) {
        SectionOperand edge = new SectionOperand();
        edge.setId(leaf.edgeId());
        edge.setPosition(leaf.position());
        edge.setElementType(leaf.elementType());
        edge.setTarget(target);
        return edge;
    }

    // Las aristas planas sólo unen piezas vigentes: FlatRulesReader ya dejó
    // afuera las que apuntan a una pieza dada de baja.
    private static void addFlatEdges(GraphSection owner, FlatRules flat, Map<UUID, GraphSection> sections) {
        flat.edges().stream()
                .filter(edge -> sections.containsKey(edge.targetId()))
                .map(edge -> flatSectionEdge(edge, sections.get(edge.targetId())))
                .forEach(owner.getFlatPrerequisites()::add);
    }

    private static void addFlatEdges(GraphNode owner, FlatRules flat, Map<UUID, GraphNode> nodes) {
        flat.edges().stream()
                .filter(edge -> nodes.containsKey(edge.targetId()))
                .map(edge -> flatNodeEdge(edge, nodes.get(edge.targetId())))
                .forEach(owner.getFlatPrerequisites()::add);
    }

    private static FlatSectionPrerequisite flatSectionEdge(FlatEdge source, GraphSection target) {
        FlatSectionPrerequisite edge = new FlatSectionPrerequisite();
        edge.setId(source.id());
        edge.setCreatedAt(source.createdAt());
        edge.setTarget(target);
        return edge;
    }

    private static FlatNodePrerequisite flatNodeEdge(FlatEdge source, GraphNode target) {
        FlatNodePrerequisite edge = new FlatNodePrerequisite();
        edge.setId(source.id());
        edge.setCreatedAt(source.createdAt());
        edge.setTarget(target);
        return edge;
    }

    private static PrerequisiteMode modeOf(PrerequisiteMode stored) {
        return stored == null ? PrerequisiteMode.AND : stored;
    }

    /**
     * Una hoja de la regla en su lugar del grupo.
     *
     * @param edgeId id derivado del operando
     * @param position lugar dentro del grupo
     * @param elementId nodo o unidad exigido
     * @param elementType tipo explícito de la hoja; null si la regla es heredada
     */
    private record Operand(UUID edgeId, int position, UUID elementId, RuleElementType elementType) {

        static Operand at(UUID edgeId, int position, UUID elementId, RuleElementType elementType) {
            return new Operand(edgeId, position, elementId, elementType);
        }
    }

    private static void addRelation(RelationData relation, Map<UUID, GraphSection> sections,
                                    Map<UUID, GraphNode> nodes) {
        if (relation.element() == RelationElement.SECTION) {
            GraphSection source = sections.get(relation.sourceId());
            GraphSection target = sections.get(relation.targetId());
            if (source != null && target != null) {
                SectionRelation edge = new SectionRelation();
                edge.setTarget(target);
                source.relations(relation.type()).add(describe(edge, relation));
            }
        } else {
            GraphNode source = nodes.get(relation.sourceId());
            GraphNode target = nodes.get(relation.targetId());
            if (source != null && target != null) {
                NodeRelation edge = new NodeRelation();
                edge.setTarget(target);
                source.relations(relation.type()).add(describe(edge, relation));
            }
        }
    }

    private static <E extends GraphEdge> E describe(E edge, RelationData relation) {
        edge.setId(relation.id());
        edge.setLabel(relation.label());
        edge.setVisible(relation.visible());
        edge.setCreatedAt(relation.createdAt());
        return edge;
    }
}
