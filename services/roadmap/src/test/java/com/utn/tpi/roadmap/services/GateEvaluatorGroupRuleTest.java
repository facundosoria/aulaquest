package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.clients.inventory.StudentLives;
import com.utn.tpi.roadmap.dtos.GateDtos.AttemptType;
import com.utn.tpi.roadmap.dtos.GateDtos.GateEvaluation;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.models.GateReason;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.models.SectionReadingProgress;
import com.utn.tpi.roadmap.services.groups.UnitAccess;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** HU-44 (T-44.3): la regla de comisión dentro del evaluador único del gate, y su orden. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class GateEvaluatorGroupRuleTest {

    @Mock
    private SectionReadingProgressService readingProgress;

    @Mock
    private PrerequisiteService prerequisites;

    @Mock
    private SectionPrerequisiteService sectionPrerequisites;

    private GateEvaluator evaluator;

    private final UUID course = UUID.randomUUID();

    private final UUID student = UUID.randomUUID();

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
        when(readingProgress.progressFor(any(), any())).thenReturn(reading(true));
        when(prerequisites.isSatisfied(node.getId(), student)).thenReturn(true);
        when(sectionPrerequisites.isSatisfied(any(), any())).thenReturn(true);
    }

    @Test
    @DisplayName("unidad de otra comisión: group_restricted")
    void evaluate_should_returnGroupRestricted_when_theUnitIsOfAnotherGroup() {
        assertEquals(blockedOnNode(GateReason.GROUP_RESTRICTED),
                evaluator.evaluate(node, student, context(false, true, UnitAccess.GROUP_RESTRICTED, 1)));
    }

    @Test
    @DisplayName("con acceso a la unidad, la comisión no bloquea")
    void evaluate_should_allow_when_theStudentHasAccessToTheUnit() {
        assertEquals(allowedOnNode(),
                evaluator.evaluate(node, student, context(false, true, UnitAccess.ALLOWED, 1)));
    }

    @Test
    @DisplayName("group_restricted gana sobre lectura, prerrequisito y vidas, y no los consulta")
    void evaluate_should_returnGroupRestricted_when_laterRulesAlsoFail() {
        when(readingProgress.progressFor(any(), any())).thenReturn(reading(false));
        when(prerequisites.isSatisfied(node.getId(), student)).thenReturn(false);

        assertEquals(GateReason.GROUP_RESTRICTED,
                evaluator.evaluate(node, student, context(false, true, UnitAccess.GROUP_RESTRICTED, 0)).reason());
        verify(readingProgress, never()).progressFor(any(), any());
        verify(prerequisites, never()).isSatisfied(any(), any());
    }

    @Test
    @DisplayName("archivado y sin matrícula ganan sobre group_restricted")
    void evaluate_should_keepArchivedAndNotEnrolledFirst() {
        assertEquals(GateReason.COURSE_ARCHIVED,
                evaluator.evaluate(node, student, context(true, false, UnitAccess.GROUP_RESTRICTED, 1)).reason());
        assertEquals(GateReason.NOT_ENROLLED,
                evaluator.evaluate(node, student, context(false, false, UnitAccess.GROUP_RESTRICTED, 1)).reason());
    }

    @Test
    @DisplayName("evaluateForReading también aplica la comisión, después de la matrícula")
    void evaluateForReading_should_applyTheGroupRuleAfterEnrollment() {
        assertEquals(GateReason.GROUP_RESTRICTED, evaluator.evaluateForReading(
                node, student, context(false, true, UnitAccess.GROUP_RESTRICTED, 1)).reason());
        assertEquals(GateReason.NOT_ENROLLED, evaluator.evaluateForReading(
                node, student, context(false, false, UnitAccess.GROUP_RESTRICTED, 1)).reason());
        assertEquals(allowedOnNode(), evaluator.evaluateForReading(
                node, student, context(false, true, UnitAccess.ALLOWED, 1)));
    }

    @Test
    @DisplayName("el contexto sin control de comisiones no restringe: el progreso del staff queda como hoy")
    void contextWithoutGroupAccess_should_neverRestrict() {
        GateEvaluator.Context withoutGroups =
                new GateEvaluator.Context(false, true, () -> new StudentLives(course, student, 1, 0));

        assertEquals(allowedOnNode(), evaluator.evaluate(node, student, withoutGroups));
    }

    private GateEvaluation allowedOnNode() {
        return GateEvaluation.allowed(node.getChallengeId(), AttemptType.of(node.getType(), node.getLivesPolicy()),
                node.isMandatory(), course, node.getType() == NodeType.EXAM);
    }

    private GateEvaluation blockedOnNode(GateReason reason) {
        return GateEvaluation.blocked(reason, node.getChallengeId(), AttemptType.of(node.getType(), node.getLivesPolicy()),
                node.isMandatory(), course, node.getType() == NodeType.EXAM);
    }

    private GateEvaluator.Context context(boolean archived, boolean enrolled, UnitAccess access, int freeLives) {
        return new GateEvaluator.Context(archived, enrolled,
                () -> new StudentLives(course, student, freeLives, 0), evaluated -> access);
    }

    private static SectionReadingProgress reading(boolean complete) {
        return SectionReadingProgress.builder().mandatoryTotal(1).readCount(complete ? 1 : 0).build();
    }
}
