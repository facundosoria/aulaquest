package com.utn.tpi.roadmap.graph.testing;

import com.utn.tpi.roadmap.graph.model.GraphEdge;
import com.utn.tpi.roadmap.graph.model.GraphNode;
import com.utn.tpi.roadmap.graph.model.GraphRoadmap;
import com.utn.tpi.roadmap.graph.model.GraphRule;
import com.utn.tpi.roadmap.graph.model.GraphSection;
import com.utn.tpi.roadmap.graph.model.NodeRelation;
import com.utn.tpi.roadmap.graph.model.SectionOperand;
import com.utn.tpi.roadmap.graph.model.SectionRelation;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.models.PrerequisiteMode;

import java.time.Instant;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Datos de prueba del modelo completo del módulo graph (T-18.1): roadmaps,
 * subsecciones, reglas de sección y relaciones del catálogo. Las piezas
 * sueltas (sección, nodo, grupo) salen de {@link GraphFixtures}.
 */
public final class RoadmapFixtures {

    private RoadmapFixtures() {
    }

    /**
     * Roadmap vacío con id nuevo.
     * @param courseCohortId cohorte del curso
     * @param primary si es el principal del curso
     * @return el roadmap, sin guardar
     */
    public static GraphRoadmap roadmap(UUID courseCohortId, boolean primary) {
        GraphRoadmap roadmap = new GraphRoadmap();
        roadmap.setId(UUID.randomUUID());
        roadmap.setCourseCohortId(courseCohortId);
        roadmap.setPrimary(primary);
        roadmap.setCreatedAt(Instant.now());
        return roadmap;
    }

    /**
     * Operando sección visible: la arista REQUIRES hacia {@code target}.
     * @param target sección requerida
     * @return el operando
     */
    public static SectionOperand requiresSection(GraphSection target) {
        return stamp(new SectionOperand(), operand -> operand.setTarget(target));
    }

    /**
     * Relación informativa visible hacia un nodo.
     * @param target nodo destino
     * @return la relación
     */
    public static NodeRelation nodeRelation(GraphNode target) {
        return stamp(new NodeRelation(), relation -> relation.setTarget(target));
    }

    /**
     * Relación informativa visible hacia una sección.
     * @param target sección destino
     * @return la relación
     */
    public static SectionRelation sectionRelation(GraphSection target) {
        return stamp(new SectionRelation(), relation -> relation.setTarget(target));
    }

    /**
     * Un curso con dos unidades: la 1 tiene una subsección y la 2 exige la 1.
     * @param courseCohortId cohorte del curso
     * @return el roadmap principal y sus piezas, sin guardar
     */
    public static TwoUnits twoUnits(UUID courseCohortId) {
        GraphRoadmap roadmap = roadmap(courseCohortId, true);
        GraphSection first = GraphFixtures.section("Unidad 1");
        GraphSection practice = GraphFixtures.section("Unidad 1: práctica");
        GraphSection second = GraphFixtures.section("Unidad 2");
        second.setSortOrder(2);
        first.getSubsections().add(practice);
        first.getNodes().add(GraphFixtures.node(NodeType.CONTENT, "Variables", 1));
        practice.getNodes().add(GraphFixtures.node(NodeType.PRACTICAL_CHALLENGE, "Ejercicio de variables", 1));

        GraphRule rule = GraphFixtures.rule(PrerequisiteMode.AND);
        rule.getSectionOperands().add(requiresSection(first));
        second.setUnlockedBy(rule);

        roadmap.getSections().add(first);
        roadmap.getSections().add(second);
        return new TwoUnits(roadmap, first, practice, second);
    }

    private static <E extends GraphEdge> E stamp(E edge, Consumer<E> target) {
        edge.setId(UUID.randomUUID());
        edge.setCreatedAt(Instant.now());
        target.accept(edge);
        return edge;
    }

    /**
     * Roadmap principal con dos unidades.
     * @param roadmap el roadmap
     * @param first unidad 1, con subsección
     * @param practice subsección de la unidad 1
     * @param second unidad 2, que exige la unidad 1
     */
    public record TwoUnits(GraphRoadmap roadmap, GraphSection first, GraphSection practice,
                           GraphSection second) {
    }
}
