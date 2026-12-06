package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.clients.inventory.StudentLives;
import com.utn.tpi.roadmap.dtos.GateDtos.AttemptType;
import com.utn.tpi.roadmap.dtos.GateDtos.GateEvaluation;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.models.GateReason;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeBlockReason;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.models.PrerequisiteMode;
import com.utn.tpi.roadmap.models.SectionReadingProgress;
import com.utn.tpi.roadmap.rules.RuleGap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** HU-14, T-14.1: reglas y orden del evaluador único del gate. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class GateEvaluatorTest {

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
    @DisplayName("todo en regla: habilitado y sin motivo")
    void evaluate_should_allow_when_everyRuleHolds() {
        assertEquals(allowedOnNode(), evaluator.evaluate(node, student, context(false, true, 1)));
    }

    @Test
    @DisplayName("issue #235: informa si el nodo es obligatorio en el curso, habilitado o no")
    void evaluate_should_reportMandatory_when_nodeIsMandatory() {
        node.setMandatory(true);

        assertEquals(true, evaluator.evaluate(node, student, context(false, true, 1)).mandatory());
        assertEquals(true, evaluator.evaluate(node, student, context(false, false, 1)).mandatory());
    }

    @Test
    @DisplayName("issue #235: un nodo optativo se informa con is_mandatory false")
    void evaluate_should_reportOptional_when_nodeIsNotMandatory() {
        node.setMandatory(false);

        assertEquals(false, evaluator.evaluate(node, student, context(false, true, 1)).mandatory());
    }

    @Test
    @DisplayName("archivado gana sobre todo lo demás")
    void evaluate_should_returnArchived_when_everythingFails() {
        failEverythingExceptArchived();

        assertEquals(GateReason.COURSE_ARCHIVED,
                evaluator.evaluate(node, student, context(true, false, 0)).reason());
    }

    @Test
    @DisplayName("sin matrícula gana sobre lectura, prerrequisito y vidas")
    void evaluate_should_returnNotEnrolled_when_laterRulesAlsoFail() {
        failEverythingExceptArchived();

        assertEquals(GateReason.NOT_ENROLLED,
                evaluator.evaluate(node, student, context(false, false, 0)).reason());
    }

    @Test
    @DisplayName("an unread mandatory reading does not replace an explicit prerequisite")
    void evaluate_should_returnPrerequisitePending_when_mandatoryReadingIsUnread() {
        failEverythingExceptArchived();

        assertEquals(GateReason.PREREQUISITE_PENDING,
                evaluator.evaluate(node, student, context(false, true, 1)).reason());
    }

    @Test
    @DisplayName("prerrequisito pendiente gana sobre vidas")
    void evaluate_should_returnPrerequisitePending_when_livesAlsoFail() {
        when(prerequisites.isSatisfied(node.getId(), student)).thenReturn(false);

        assertEquals(GateReason.PREREQUISITE_PENDING,
                evaluator.evaluate(node, student, context(false, true, 0)).reason());
    }

    @Test
    @DisplayName("solo sin vidas: no_lives")
    void evaluate_should_returnNoLives_when_onlyLivesFail() {
        assertEquals(GateReason.NO_LIVES, evaluator.evaluate(node, student, context(false, true, 0)).reason());
    }

    @Test
    @DisplayName("#438: sin vidas, un intento que no arriesga una vida no bloquea el nodo común")
    void evaluate_should_allowAStandardNode_when_theNextAttemptIsFree() {
        GateEvaluator.Context free = context(false, true, 0).withNextAttemptFree(evaluated -> true);

        GateEvaluation result = evaluator.evaluate(node, student, free);

        assertEquals(GateEvaluation.allowed(node.getChallengeId(), AttemptType.NORMAL, node.isMandatory(), course,
                false), result);
    }

    @Test
    @DisplayName("#438: con vidas libres no hace falta preguntar si el intento es gratis")
    void evaluate_should_notAskForAFreeAttempt_when_theStudentHasLives() {
        AtomicInteger asked = new AtomicInteger();
        GateEvaluator.Context withLives = context(false, true, 1).withNextAttemptFree(evaluated -> {
            asked.incrementAndGet();
            return false;
        });

        assertTrue(evaluator.evaluate(node, student, withLives).eligible());
        assertEquals(0, asked.get());
    }

    @Test
    @DisplayName("#438: un intento gratis no cambia la regla de la recuperación con vidas libres")
    void evaluate_should_keepLivesAvailable_forRecovery_evenWithAFreeAttempt() {
        node.setLivesPolicy(LivesPolicy.RECOVERY);
        GateEvaluator.Context free = context(false, true, 1).withNextAttemptFree(evaluated -> true);

        assertEquals(GateReason.LIVES_AVAILABLE, evaluator.evaluate(node, student, free).reason());
    }

    @Test
    @DisplayName("las vidas no se consultan si una regla anterior ya bloquea")
    void evaluate_should_notAskLives_when_anEarlierRuleBlocks() {
        AtomicInteger calls = new AtomicInteger();
        GateEvaluator.Context context = new GateEvaluator.Context(false, false, () -> {
            calls.incrementAndGet();
            return new StudentLives(course, student, 0, 0);
        });

        evaluator.evaluate(node, student, context);

        assertEquals(0, calls.get());
    }

    @Test
    @DisplayName("las vidas se consultan una sola vez aunque se evalúen varios nodos")
    void evaluate_should_askLivesOnce_when_contextIsReused() {
        AtomicInteger calls = new AtomicInteger();
        GateEvaluator.Context context = new GateEvaluator.Context(false, true, () -> {
            calls.incrementAndGet();
            return new StudentLives(course, student, 0, 0);
        });

        evaluator.evaluate(node, student, context);
        evaluator.evaluate(node, student, context);

        assertEquals(1, calls.get());
    }

    @Test
    @DisplayName("mandatory reading does not block challenges in the same unit")
    void evaluate_should_ignoreUnreadMandatoryContent_when_prerequisitesAreSatisfied() {
        when(readingProgress.progressFor(any(), any())).thenReturn(reading(false));
        GateEvaluator.Context context = context(false, true, 1);

        assertEquals(allowedOnNode(), evaluator.evaluate(node, student, context));

        verify(readingProgress, never()).progressFor(any(), any());
    }

    @Test
    @DisplayName("recuperación y LLM se habilitan con 0 vidas")
    void evaluate_should_allow_when_nodeIsExemptFromLives() {
        for (LivesPolicy policy : new LivesPolicy[] {LivesPolicy.RECOVERY, LivesPolicy.LLM}) {
            node.setLivesPolicy(policy);

            assertEquals(allowedOnNode(), evaluator.evaluate(node, student, context(false, true, 0)));
        }
    }

    @Test
    @DisplayName("la recuperación con vidas libres se bloquea con lives_available (#236)")
    void evaluate_should_blockRecovery_when_studentHasFreeLives() {
        node.setLivesPolicy(LivesPolicy.RECOVERY);

        GateEvaluation result = evaluator.evaluate(node, student, context(false, true, 1));

        assertEquals(GateEvaluation.blocked(GateReason.LIVES_AVAILABLE, node.getChallengeId(),
                AttemptType.LIVES, node.isMandatory(), course, false), result);
    }

    @Test
    @DisplayName("la misma lectura distingue vidas actuales de vidas libres")
    void evaluate_should_distinguishCurrentAndFreeLives_when_allLivesAreReserved() {
        AtomicInteger calls = new AtomicInteger();
        GateEvaluator.Context context = new GateEvaluator.Context(false, true, () -> {
            calls.incrementAndGet();
            return new StudentLives(course, student, 2, 2);
        });

        assertEquals(GateReason.NO_LIVES, evaluator.evaluate(node, student, context).reason());
        node.setLivesPolicy(LivesPolicy.RECOVERY);
        assertEquals(GateReason.LIVES_AVAILABLE, evaluator.evaluate(node, student, context).reason());
        assertEquals(1, calls.get());
    }

    @Test
    @DisplayName("publica la cohorte autorizada en decisiones positivas y negativas")
    void evaluate_should_publishCourseCohortId() {
        GateEvaluation allowed = evaluator.evaluate(node, student, context(false, true, 1));
        assertEquals(course, allowed.courseCohortId());

        GateEvaluation blocked = evaluator.evaluate(node, student, context(false, false, 1));
        assertEquals(course, blocked.courseCohortId());
    }

    @Test
    @DisplayName("un desafío LLM se habilita con vidas libres")
    void evaluate_should_allowLlm_when_studentHasFreeLives() {
        node.setLivesPolicy(LivesPolicy.LLM);

        assertEquals(allowedOnNode(), evaluator.evaluate(node, student, context(false, true, 1)));
    }

    @Test
    @DisplayName("evaluateForReading ignora lectura de sección y vidas")
    void evaluateForReading_should_ignoreSectionReadingAndLives() {
        failEverythingExceptArchived();
        when(prerequisites.isSatisfied(node.getId(), student)).thenReturn(true);

        assertEquals(allowedOnNode(), evaluator.evaluateForReading(node, student, context(false, true, 0)));
        verify(readingProgress, never()).progressFor(any(), any());
    }

    @Test
    @DisplayName("fuera de la ventana del nodo: date_restricted")
    void evaluate_should_returnDateRestricted_when_nodeWindowIsNotOpen() {
        node.setAvailableFrom(Instant.now().plusSeconds(3600));

        assertEquals(GateReason.DATE_RESTRICTED,
                evaluator.evaluate(node, student, context(false, true, 1)).reason());
    }

    @Test
    @DisplayName("fuera de la ventana de la sección: date_restricted")
    void evaluate_should_returnDateRestricted_when_sectionWindowIsClosed() {
        node.getSection().setAvailableUntil(Instant.now().minusSeconds(60));

        assertEquals(GateReason.DATE_RESTRICTED,
                evaluator.evaluate(node, student, context(false, true, 1)).reason());
    }

    @Test
    @DisplayName("la ventana gana sobre prerrequisitos y vidas")
    void evaluate_should_returnDateRestricted_beforePrerequisitesAndLives() {
        node.setAvailableUntil(Instant.now().minusSeconds(60));
        when(prerequisites.isSatisfied(node.getId(), student)).thenReturn(false);
        AtomicInteger calls = new AtomicInteger();
        GateEvaluator.Context context = new GateEvaluator.Context(false, true, () -> {
            calls.incrementAndGet();
            return new StudentLives(course, student, 0, 0);
        });

        assertEquals(GateReason.DATE_RESTRICTED, evaluator.evaluate(node, student, context).reason());
        assertEquals(0, calls.get());
        verify(prerequisites, never()).isSatisfied(any(), any());
    }

    @Test
    @DisplayName("con la ventana abierta la regla de vidas no cambia")
    void evaluate_should_keepLivesRule_when_windowIsOpen() {
        node.setAvailableFrom(Instant.now().minusSeconds(60));
        node.setAvailableUntil(Instant.now().plusSeconds(3600));

        assertEquals(GateReason.NO_LIVES, evaluator.evaluate(node, student, context(false, true, 0)).reason());
        assertEquals(allowedOnNode().withStudentWindow(null, node.getAvailableUntil()),
                evaluator.evaluate(node, student, context(false, true, 1)));
    }

    @Test
    @DisplayName("un examen se rinde siempre: con 0 vidas no se bloquea y su intento es EXAM")
    void evaluate_should_allowExamWithoutLives_when_studentHasNoFreeLives() {
        node.setType(NodeType.EXAM);

        GateEvaluation result = evaluator.evaluate(node, student, context(false, true, 0));

        assertTrue(result.eligible());
        assertEquals(AttemptType.EXAM, result.attemptType());
        assertTrue(result.isExam());
    }

    @Test
    @DisplayName("el examen conserva las reglas anteriores: un prerrequisito pendiente lo bloquea")
    void evaluate_should_keepTheEarlierRules_when_nodeIsExam() {
        node.setType(NodeType.EXAM);
        when(prerequisites.isSatisfied(node.getId(), student)).thenReturn(false);

        GateEvaluation result = evaluator.evaluate(node, student, context(false, true, 0));

        assertEquals(GateReason.PREREQUISITE_PENDING, result.reason());
        assertEquals(AttemptType.EXAM, result.attemptType());
    }

    @Test
    @DisplayName("un desafío común sigue bloqueándose sin vidas y su intento es NORMAL")
    void evaluate_should_blockStandardChallengeWithoutLives() {
        node.setType(NodeType.PRACTICAL_CHALLENGE);

        GateEvaluation result = evaluator.evaluate(node, student, context(false, true, 0));

        assertEquals(GateReason.NO_LIVES, result.reason());
        assertEquals(AttemptType.NORMAL, result.attemptType());
    }

    private GateEvaluation allowedOnNode() {
        return GateEvaluation.allowed(node.getChallengeId(), AttemptType.of(node.getType(), node.getLivesPolicy()),
                node.isMandatory(), course, node.getType() == NodeType.EXAM);
    }

    @Test
    @DisplayName("informa is_exam=true cuando el nodo es de tipo examen")
    void evaluate_should_reportIsExam_when_nodeIsExam() {
        node.setType(NodeType.EXAM);

        GateEvaluation result = evaluator.evaluate(node, student, context(false, true, 1));
        assertTrue(result.isExam());
    }

    @Test
    @DisplayName("evaluateForReading mantiene archivado, matrícula y prerrequisito, en ese orden")
    void evaluateForReading_should_keepTheRemainingRulesInOrder() {
        when(prerequisites.isSatisfied(node.getId(), student)).thenReturn(false);

        assertEquals(GateReason.COURSE_ARCHIVED,
                evaluator.evaluateForReading(node, student, context(true, false, 0)).reason());
        assertEquals(GateReason.NOT_ENROLLED,
                evaluator.evaluateForReading(node, student, context(false, false, 0)).reason());
        assertEquals(GateReason.PREREQUISITE_PENDING,
                evaluator.evaluateForReading(node, student, context(false, true, 0)).reason());
    }

    @Test
    @DisplayName("T-59.5: el faltante del prerrequisito sale de la regla del nodo")
    void missingOf_should_askTheNodeRule_when_prerequisitePending() {
        RuleGap gap = new RuleGap(PrerequisiteMode.AND, 0L, List.of(UUID.randomUUID()), List.of());
        when(prerequisites.gapOf(node.getId(), student)).thenReturn(Optional.of(gap));

        assertEquals(Optional.of(gap), evaluator.missingOf(node, student, NodeBlockReason.PREREQUISITE_PENDING));
        verify(sectionPrerequisites, never()).gapOf(any(), any());
    }

    @Test
    @DisplayName("T-59.5: el faltante de la unidad sale de la regla de su unidad")
    void missingOf_should_askTheUnitRule_when_unitPrerequisitePending() {
        RuleGap gap = new RuleGap(PrerequisiteMode.OR, 50L, List.of(), List.of());
        when(sectionPrerequisites.gapOf(node.getSection().getId(), student)).thenReturn(Optional.of(gap));

        assertEquals(Optional.of(gap),
                evaluator.missingOf(node, student, NodeBlockReason.UNIT_PREREQUISITE_PENDING));
        verify(prerequisites, never()).gapOf(any(), any());
    }

    @ParameterizedTest
    @EnumSource(value = NodeBlockReason.class, mode = EnumSource.Mode.EXCLUDE,
            names = {"PREREQUISITE_PENDING", "UNIT_PREREQUISITE_PENDING"})
    @DisplayName("T-59.5: un motivo que no es una regla no trae faltante ni consulta las reglas")
    void missingOf_should_beEmpty_when_theReasonIsNotARule(NodeBlockReason reason) {
        assertEquals(Optional.empty(), evaluator.missingOf(node, student, reason));
        verify(prerequisites, never()).gapOf(any(), any());
        verify(sectionPrerequisites, never()).gapOf(any(), any());
    }

    private void failEverythingExceptArchived() {
        when(readingProgress.progressFor(any(), any())).thenReturn(reading(false));
        when(prerequisites.isSatisfied(node.getId(), student)).thenReturn(false);
    }

    private GateEvaluator.Context context(boolean archived, boolean enrolled, int freeLives) {
        return new GateEvaluator.Context(archived, enrolled, () -> new StudentLives(course, student, freeLives, 0));
    }

    private static SectionReadingProgress reading(boolean complete) {
        return SectionReadingProgress.builder().mandatoryTotal(1).readCount(complete ? 1 : 0).build();
    }
}
