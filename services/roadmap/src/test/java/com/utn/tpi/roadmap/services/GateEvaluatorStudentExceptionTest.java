package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.clients.inventory.StudentLives;
import com.utn.tpi.roadmap.dtos.GateDtos.GateEvaluation;
import com.utn.tpi.roadmap.dtos.GateDtos.StudentException;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.entities.StudentNodeExceptionEntity;
import com.utn.tpi.roadmap.models.GateReason;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.services.groups.UnitAccess;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Excepción por alumno en el gate: la ventana del alumno reemplaza la de sección y nodo cuando
 * la excepción trae fin propio, y los reintentos del alumno viajan en la decisión.
 */
class GateEvaluatorStudentExceptionTest {

    /** Instante fijo de evaluación para que las ventanas no dependan del reloj. */
    private static final Instant NOW = Instant.parse("2026-11-13T12:00:00Z");

    private final UUID course = UUID.randomUUID();

    private final UUID student = UUID.randomUUID();

    private final PrerequisiteService prerequisites = mock(PrerequisiteService.class);

    private final SectionPrerequisiteService sectionPrerequisites = mock(SectionPrerequisiteService.class);

    private GateEvaluator evaluator;

    private NodeEntity node;

    @BeforeEach
    void setUp() {
        evaluator = new GateEvaluator(prerequisites, sectionPrerequisites);
        RoadmapEntity roadmap = new RoadmapEntity();
        roadmap.setCourseCohortId(course);
        SectionEntity section = new SectionEntity();
        ReflectionTestUtils.setField(section, "id", UUID.randomUUID());
        section.setRoadmap(roadmap);
        node = new NodeEntity();
        ReflectionTestUtils.setField(node, "id", UUID.randomUUID());
        node.setSection(section);
        node.setLivesPolicy(LivesPolicy.STANDARD);
        node.setChallengeId(UUID.randomUUID());
        when(prerequisites.isSatisfied(node.getId(), student)).thenReturn(true);
        when(sectionPrerequisites.isSatisfied(any(), any())).thenReturn(true);
    }

    @Test
    @DisplayName("sin excepción: el fin efectivo es el corte de sección y nodo y student_exception es null")
    void withoutException_should_reportSectionCut_and_noStudentException() {
        node.getSection().setAvailableUntil(NOW.plus(Duration.ofDays(2)));

        GateEvaluation decision = decide(node, null, NOW);

        assertTrue(decision.eligible());
        assertEquals(NOW.plus(Duration.ofDays(2)), decision.effectiveUntil());
        assertNull(decision.studentException());
    }

    @Test
    @DisplayName("sección cerrada y excepción con fin futuro: el alumno entra (date_restricted levantado)")
    void sectionClosed_should_allow_when_exceptionHasFutureUntil() {
        node.getSection().setAvailableUntil(NOW.minus(Duration.ofHours(1)));
        Instant exceptionUntil = NOW.plus(Duration.ofDays(1));

        GateEvaluation without = decide(node, null, NOW);
        GateEvaluation with = decide(node, exception(exceptionUntil, null), NOW);

        assertEquals(GateReason.DATE_RESTRICTED, without.reason());
        assertTrue(with.eligible());
        assertNull(with.reason());
        assertEquals(exceptionUntil, with.effectiveUntil());
        assertEquals(new StudentException(exceptionUntil, null), with.studentException());
    }

    @Test
    @DisplayName("nodo cerrado y excepción con fin futuro: el alumno entra")
    void nodeClosed_should_allow_when_exceptionHasFutureUntil() {
        node.setAvailableUntil(NOW.minus(Duration.ofHours(1)));

        GateEvaluation decision = decide(node, exception(NOW.plus(Duration.ofDays(1)), null), NOW);

        assertTrue(decision.eligible());
    }

    @Test
    @DisplayName("fin propio más corto que la sección: lo restringe cuando vence")
    void exceptionUntilShorterThanSection_should_restrict_afterItExpires() {
        node.getSection().setAvailableUntil(NOW.plus(Duration.ofDays(2)));
        StudentNodeExceptionEntity exception = exception(NOW.plus(Duration.ofHours(1)), null);

        assertTrue(decide(node, exception, NOW.plus(Duration.ofMinutes(30))).eligible());
        GateEvaluation expired = decide(node, exception, NOW.plus(Duration.ofHours(2)));
        assertEquals(GateReason.DATE_RESTRICTED, expired.reason());
        assertEquals(NOW.plus(Duration.ofHours(1)), expired.effectiveUntil());
    }

    @Test
    @DisplayName("excepción sin fin propio: la ventana sigue siendo la de sección y nodo")
    void exceptionWithoutUntil_should_keepSectionWindow_butCarryRetries() {
        node.getSection().setAvailableUntil(NOW.minus(Duration.ofHours(1)));
        StudentNodeExceptionEntity exception = exception(null, 3);

        GateEvaluation decision = decide(node, exception, NOW);

        assertEquals(GateReason.DATE_RESTRICTED, decision.reason());
        assertEquals(NOW.minus(Duration.ofHours(1)), decision.effectiveUntil());
        assertEquals(new StudentException(null, 3), decision.studentException());
    }

    @Test
    @DisplayName("el curso archivado sigue bloqueando aunque el alumno tenga excepción")
    void archivedCourse_should_stillBlock_withException() {
        GateEvaluation decision = evaluator.evaluate(node, student,
                new GateEvaluator.Context(true, true, () -> lives(1), node2 -> UnitAccess.ALLOWED, NOW)
                        .withStudentException(exception(NOW.plus(Duration.ofDays(1)), 5)));

        assertEquals(GateReason.COURSE_ARCHIVED, decision.reason());
    }

    @Test
    @DisplayName("el alumno sin matrícula sigue bloqueado aunque tenga excepción")
    void notEnrolled_should_stillBlock_withException() {
        GateEvaluation decision = evaluator.evaluate(node, student,
                new GateEvaluator.Context(false, false, () -> lives(1), node2 -> UnitAccess.ALLOWED, NOW)
                        .withStudentException(exception(NOW.plus(Duration.ofDays(1)), 5)));

        assertEquals(GateReason.NOT_ENROLLED, decision.reason());
    }

    @Test
    @DisplayName("restricción por comisión: sigue bloqueando aunque la excepción abra la fecha")
    void groupRestriction_should_stillBlock_withException() {
        GateEvaluation decision = evaluator.evaluate(node, student,
                new GateEvaluator.Context(false, true, () -> lives(1), node2 -> UnitAccess.GROUP_RESTRICTED, NOW)
                        .withStudentException(exception(NOW.plus(Duration.ofDays(1)), null)));

        assertEquals(GateReason.GROUP_RESTRICTED, decision.reason());
    }

    @Test
    @DisplayName("la excepción no cambia la regla de vidas: sin vidas sigue sin poder entrar")
    void noLives_should_stillBlock_withException() {
        GateEvaluation decision = evaluator.evaluate(node, student,
                new GateEvaluator.Context(false, true, () -> lives(0), node2 -> UnitAccess.ALLOWED, NOW)
                        .withStudentException(exception(NOW.plus(Duration.ofDays(1)), 5)));

        assertEquals(GateReason.NO_LIVES, decision.reason());
    }

    @Test
    @DisplayName("el contexto evalúa con la ventana de la excepción y expone su vista")
    void context_should_expose_exceptionViewAndWindow() {
        StudentNodeExceptionEntity exception = exception(NOW.plus(Duration.ofDays(1)), 4);
        GateEvaluator.Context context = new GateEvaluator.Context(false, true, () -> lives(1),
                node2 -> UnitAccess.ALLOWED, NOW).withStudentException(exception);

        assertTrue(context.withinAvailabilityWindow(node));
        assertEquals(NOW.plus(Duration.ofDays(1)), context.effectiveUntil(node));
        assertEquals(new StudentException(NOW.plus(Duration.ofDays(1)), 4), context.studentExceptionView(node));
        assertEquals(NOW.plus(Duration.ofDays(1)), StudentExceptionWindow.effectiveUntil(node, exception));
        assertNull(StudentExceptionWindow.viewOf(null));
    }

    private GateEvaluation decide(NodeEntity target, StudentNodeExceptionEntity exception, Instant at) {
        GateEvaluator.Context context = new GateEvaluator.Context(false, true, () -> lives(1),
                node2 -> UnitAccess.ALLOWED, at).withStudentException(exception);
        return evaluator.evaluate(target, student, context);
    }

    private StudentNodeExceptionEntity exception(Instant until, Integer retries) {
        return StudentNodeExceptionEntity.builder()
                .courseCohortId(course)
                .nodeId(node.getId())
                .studentId(student)
                .availableUntil(until)
                .allowedRetries(retries)
                .build();
    }

    private StudentLives lives(int free) {
        return new StudentLives(course, student, free, 0);
    }
}
