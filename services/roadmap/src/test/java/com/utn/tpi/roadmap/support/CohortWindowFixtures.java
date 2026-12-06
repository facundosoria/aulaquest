package com.utn.tpi.roadmap.support;

import com.utn.tpi.roadmap.clients.courses.SectionGroupRestriction;
import com.utn.tpi.roadmap.clients.courses.SectionGroupRestriction.DateWindow;
import com.utn.tpi.roadmap.clients.courses.SectionGroupRestriction.Operator;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.models.NodeType;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Datos de prueba de las ventanas de la cohorte (#452): nodos sin guardar con
 * su unidad y roadmap, y condiciones DATE de Courses.
 */
public final class CohortWindowFixtures {

    /** Cohorte de los nodos armados por estas fábricas. */
    public static final UUID COHORT = UUID.fromString("8c8b51c8-3b4d-4aeb-b86f-023fc6e7c12d");

    private CohortWindowFixtures() {
    }

    /**
     * Nodo práctico disponible del desafío, en una unidad sin fechas ni sección de Courses.
     *
     * @param challengeId desafío vinculado
     * @return el nodo, con id asignado
     */
    public static NodeEntity node(UUID challengeId) {
        RoadmapEntity roadmap = new RoadmapEntity();
        roadmap.setCourseCohortId(COHORT);
        roadmap.setPrimary(true);
        SectionEntity section = new SectionEntity();
        section.setRoadmap(roadmap);
        section.setName("Unidad");
        NodeEntity node = new NodeEntity();
        ReflectionTestUtils.setField(node, "id", UUID.randomUUID());
        node.setSection(section);
        node.setType(NodeType.PRACTICAL_CHALLENGE);
        node.setName("Desafío");
        node.setChallengeId(challengeId);
        return node;
    }

    /**
     * Nodo con ventana propia, en una unidad sin fechas.
     *
     * @param challengeId desafío vinculado
     * @param from apertura del nodo, o null
     * @param until cierre del nodo, o null
     * @return el nodo
     */
    public static NodeEntity dated(UUID challengeId, String from, String until) {
        NodeEntity node = node(challengeId);
        node.setAvailableFrom(instant(from));
        node.setAvailableUntil(instant(until));
        return node;
    }

    /**
     * Le pone fechas a la unidad del nodo.
     *
     * @param node nodo armado con {@link #node(UUID)}
     * @param from apertura de la unidad, o null
     * @param until cierre de la unidad, o null
     * @return el mismo nodo
     */
    public static NodeEntity inSectionWindow(NodeEntity node, String from, String until) {
        node.getSection().setAvailableFrom(instant(from));
        node.getSection().setAvailableUntil(instant(until));
        return node;
    }

    /**
     * Ancla la unidad del nodo a una sección de Courses.
     *
     * @param node nodo armado con {@link #node(UUID)}
     * @param courseSectionId sección de Courses
     * @return el mismo nodo
     */
    public static NodeEntity inCourseSection(NodeEntity node, UUID courseSectionId) {
        node.getSection().setCourseSectionId(courseSectionId);
        return node;
    }

    /**
     * Condición DATE de Courses que exige estar dentro de todas las fechas.
     *
     * @param from apertura local, o null
     * @param until cierre local, o null
     * @return la restricción con operador ALL
     */
    public static SectionGroupRestriction allDates(String from, String until) {
        return new SectionGroupRestriction(Operator.ALL, List.of(),
                List.of(new DateWindow(local(from), local(until))));
    }

    /**
     * Condición ANY entre una comisión y una fecha: no hay cierre para toda la cohorte.
     *
     * @param groupId comisión habilitada
     * @param until cierre local de la condición DATE
     * @return la restricción con operador ANY
     */
    public static SectionGroupRestriction anyGroupOrDate(UUID groupId, String until) {
        return new SectionGroupRestriction(Operator.ANY, List.of(groupId),
                List.of(new DateWindow(null, local(until))));
    }

    private static Instant instant(String value) {
        return value == null ? null : Instant.parse(value);
    }

    private static LocalDateTime local(String value) {
        return value == null ? null : LocalDateTime.parse(value);
    }
}
