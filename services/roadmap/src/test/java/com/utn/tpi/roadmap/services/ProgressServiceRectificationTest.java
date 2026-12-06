package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.entities.CompletedNodeEntity;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.entities.XpMovementEntity;
import com.utn.tpi.roadmap.events.ChallengeResultRectifiedPayload;
import com.utn.tpi.roadmap.events.NonRetryableEventException;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.ContentReadingRepository;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.repositories.XpMovementRepository;
import com.utn.tpi.roadmap.services.ActivityDayService;
import com.utn.tpi.roadmap.services.BadgeEvaluator;
import com.utn.tpi.roadmap.services.ChallengeNodeResolver;
import com.utn.tpi.roadmap.services.EnrollmentResolver;
import com.utn.tpi.roadmap.services.GateEvaluator;
import com.utn.tpi.roadmap.services.MandatoryAvailabilityEvents;
import com.utn.tpi.roadmap.services.PrerequisiteService;
import com.utn.tpi.roadmap.services.ProgressService;
import com.utn.tpi.roadmap.services.ResultRoadmapLocator;
import com.utn.tpi.roadmap.services.groups.GroupAccessService;
import com.utn.tpi.roadmap.events.outbox.OutboxService;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.models.StudentCourse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.context.MessageSource;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ProgressServiceRectificationTest {
    @Mock RoadmapRepository roadmaps;
    @Mock StudentCourseRepository studentCourses;
    @Mock EnrollmentResolver enrollmentResolver;
    @Mock XpMovementRepository movements;
    @Mock CompletedNodeRepository completedNodes;
    @Mock PrerequisiteService prerequisites;
    @Mock GateEvaluator gateEvaluator;
    @Mock SectionPrerequisiteService sectionPrerequisites;
    @Mock NodeRepository nodes;
    @Mock ContentReadingRepository contentReadings;
    @Mock MessageSource messages;
    @Mock OutboxService outbox;
    @Mock BadgeEvaluator badgeEvaluator;
    @Mock ActivityDayService activityDays;
    @Mock ChallengeNodeResolver nodeResolver;
    @Mock ResultRoadmapLocator roadmapLocator;
    @Mock GroupAccessService groupAccess;
    @Mock MandatoryAvailabilityEvents mandatoryAvailability;
    @InjectMocks ProgressService service;

    private final UUID eventId = UUID.randomUUID();
    private final UUID studentId = UUID.randomUUID();
    private final UUID courseId = UUID.randomUUID();
    private final UUID attemptId = UUID.randomUUID();
    private final UUID nodeId = UUID.randomUUID();
    private final UUID challengeId = UUID.randomUUID();
    private StudentCourseEntity enrollment;
    private XpMovementEntity closure;

    @BeforeEach
    void setUp() {
        lenient().when(messages.getMessage(anyString(), any(), any(Locale.class))).thenReturn("log");
        enrollment = mock(StudentCourseEntity.class);
        when(studentCourses.findWithLockByCourseCohortIdAndStudentId(courseId, studentId))
                .thenReturn(Optional.of(enrollment));
        when(enrollment.toModel()).thenReturn(StudentCourse.builder().totalXp(400).build());
        when(enrollment.getTotalXp()).thenReturn(400L);
        when(prerequisites.recordXpUnlocks(any(), eq(studentId), eq(eventId))).thenReturn(List.of());
        NodeEntity practical = new NodeEntity();
        practical.setType(NodeType.PRACTICAL_CHALLENGE);
        lenient().when(nodes.findById(nodeId)).thenReturn(Optional.of(practical));
        closure = movement(1, "APPROVED", 100, false);
        when(movements.existsByEventId(eventId)).thenReturn(false);
        when(movements.findByAttemptIdOrderByResultRevisionAsc(attemptId)).thenReturn(List.of(closure));
        when(completedNodes.existsByStudentIdAndNodeId(studentId, nodeId)).thenReturn(false);
    }

    @Test
    void appliesPositiveNegativeAndZeroDeltasAndAdvancesRevision() {
        apply(2, "APPROVED", 200);
        apply(3, "APPROVED", 50);
        apply(4, "APPROVED", 50);

        ArgumentCaptor<XpMovementEntity> captured = ArgumentCaptor.forClass(XpMovementEntity.class);
        verify(movements, org.mockito.Mockito.times(3)).saveAndFlush(captured.capture());
        assertEquals(List.of(100L, -50L, -50L), captured.getAllValues().stream().map(XpMovementEntity::getXp).toList());
        assertEquals(List.of(2, 3, 4), captured.getAllValues().stream().map(XpMovementEntity::getResultRevision).toList());
    }

    @Test
    void noClosureRequiresReconciliation() {
        when(movements.findByAttemptIdOrderByResultRevisionAsc(attemptId)).thenReturn(List.of());
        assertThrows(NonRetryableEventException.class,
                () -> service.applyRectification(eventId, payload(2, "APPROVED", 100)));
        verify(movements, never()).saveAndFlush(any());
    }

    @Test
    void ignoresDuplicateEventAndAlreadyAppliedRevision() {
        XpMovementEntity second = movement(2, "APPROVED", 100, false);
        when(second.getScore()).thenReturn(90);
        when(movements.findByAttemptIdOrderByResultRevisionAsc(attemptId)).thenReturn(List.of(closure, second));
        when(movements.findByEventId(eventId)).thenReturn(Optional.of(second));
        service.applyRectification(eventId, payload(2, "APPROVED", 200));
        verify(movements, never()).saveAndFlush(any());

        service.applyRectification(UUID.randomUUID(), payload(2, "APPROVED", 200));
        verify(movements, never()).saveAndFlush(any());
    }

    @Test
    void acceptsRevisionJumpAndComputesDeltaFromAllAttemptMovements() {
        XpMovementEntity revisionTwo = movement(2, "APPROVED", 50, false);
        when(movements.findByAttemptIdOrderByResultRevisionAsc(attemptId)).thenReturn(List.of(closure, revisionTwo));
        service.applyRectification(eventId, payload(4, "APPROVED", 250));
        ArgumentCaptor<XpMovementEntity> captured = ArgumentCaptor.forClass(XpMovementEntity.class);
        verify(movements).saveAndFlush(captured.capture());
        assertEquals(100L, captured.getValue().getXp());
        assertEquals(4, captured.getValue().getResultRevision());
    }

    @Test
    void ideTutorialRectifiedToApprovedKeepsItsIdentityAndEarnsOnlyItsOwnBadge() {
        when(closure.isIdeTutorial()).thenReturn(true);
        when(closure.getStatus()).thenReturn("DISAPPROVE");
        when(prerequisites.recordUnlocksAfter(nodeId, studentId, eventId)).thenReturn(List.of());

        service.applyRectification(eventId, payload(2, "APPROVED", 100));

        // la fila de rectificacion hereda la marca y la insignia es solo la del tutorial
        ArgumentCaptor<XpMovementEntity> saved = ArgumentCaptor.forClass(XpMovementEntity.class);
        verify(movements).saveAndFlush(saved.capture());
        assertEquals(true, saved.getValue().isIdeTutorial());
        verify(badgeEvaluator).awardIdeTutorial(courseId, studentId);
        verify(badgeEvaluator, never()).awardEarned(any(), any(), org.mockito.ArgumentMatchers.anyLong(),
                any(), org.mockito.ArgumentMatchers.anyBoolean());
    }

    @Test
    void disapprovedToApprovedCompletesNodeAndAwardsFirstAttemptBadge() {
        when(closure.getStatus()).thenReturn("DISAPPROVE");
        when(prerequisites.recordUnlocksAfter(nodeId, studentId, eventId)).thenReturn(List.of());
        service.applyRectification(eventId, payload(2, "APPROVED", 100));
        verify(completedNodes).save(any());
        verify(activityDays).registerInCurrentTransaction(eq(studentId), eq(courseId), any(Instant.class));
        verify(prerequisites).recordUnlocksAfter(nodeId, studentId, eventId);
        verify(badgeEvaluator).awardEarned(courseId, studentId, 400, 1, true);
    }

    @Test
    void passingAfterAnotherAttemptCompletedNodeForcesZeroExpectedXp() {
        when(closure.getStatus()).thenReturn("DISAPPROVE");
        when(completedNodes.existsByStudentIdAndNodeId(studentId, nodeId)).thenReturn(true);
        service.applyRectification(eventId, payload(2, "APPROVED", 300));
        ArgumentCaptor<XpMovementEntity> captured = ArgumentCaptor.forClass(XpMovementEntity.class);
        verify(movements).saveAndFlush(captured.capture());
        assertEquals(-100L, captured.getValue().getXp());
        assertEquals(true, captured.getValue().isPostPassRepeat());
        verify(completedNodes, never()).save(any());
    }

    @Test
    void restoresXpForAttemptThatOriginallyCompletedNode() {
        XpMovementEntity disapproval = movement(2, "DISAPPROVE", -100, false);
        when(closure.getStatus()).thenReturn("APPROVED");
        // La baja previa reabrió el nodo: la fila vigente ya no está.
        when(completedNodes.existsByStudentIdAndNodeId(studentId, nodeId)).thenReturn(false);
        when(completedNodes.restoreDeleted(studentId, nodeId, false)).thenReturn(1);
        when(movements.findByAttemptIdOrderByResultRevisionAsc(attemptId)).thenReturn(List.of(closure, disapproval));

        service.applyRectification(eventId, payload(3, "APPROVED", 100));

        ArgumentCaptor<XpMovementEntity> captured = ArgumentCaptor.forClass(XpMovementEntity.class);
        verify(movements).saveAndFlush(captured.capture());
        assertEquals(100L, captured.getValue().getXp());
        assertEquals(false, captured.getValue().isPostPassRepeat());
        verify(completedNodes, never()).save(any());
    }

    @Test
    void restoresXpWhenThisAttemptPreviouslyCompletedNodeByRectification() {
        XpMovementEntity firstApproval = movement(2, "APPROVED", 100, false);
        XpMovementEntity secondDisapproval = movement(3, "DISAPPROVE", -100, false);
        when(closure.getXp()).thenReturn(0L);
        when(closure.getStatus()).thenReturn("DISAPPROVE");
        // La baja previa reabrió el nodo: la fila vigente ya no está.
        when(completedNodes.existsByStudentIdAndNodeId(studentId, nodeId)).thenReturn(false);
        when(completedNodes.restoreDeleted(studentId, nodeId, false)).thenReturn(1);
        when(movements.findByAttemptIdOrderByResultRevisionAsc(attemptId))
                .thenReturn(List.of(closure, firstApproval, secondDisapproval));

        service.applyRectification(eventId, payload(4, "APPROVED", 100));

        ArgumentCaptor<XpMovementEntity> captured = ArgumentCaptor.forClass(XpMovementEntity.class);
        verify(movements).saveAndFlush(captured.capture());
        assertEquals(100L, captured.getValue().getXp());
        assertEquals(false, captured.getValue().isPostPassRepeat());
        verify(completedNodes, never()).save(any());
    }

    @Test
    void d4RepeatFreezesAttemptForLaterApprovals() {
        XpMovementEntity d4 = movement(2, "APPROVED", -100, true);
        when(closure.getStatus()).thenReturn("DISAPPROVE");
        when(completedNodes.existsByStudentIdAndNodeId(studentId, nodeId)).thenReturn(true);
        when(movements.findByAttemptIdOrderByResultRevisionAsc(attemptId)).thenReturn(List.of(closure, d4));

        service.applyRectification(eventId, payload(3, "APPROVED", 300));

        ArgumentCaptor<XpMovementEntity> captured = ArgumentCaptor.forClass(XpMovementEntity.class);
        verify(movements).saveAndFlush(captured.capture());
        assertEquals(0L, captured.getValue().getXp());
        assertEquals(true, captured.getValue().isPostPassRepeat());
    }

    @Test
    void approvedToDisapprovedRemovesXpAndReopensNodeWhenNoOtherAttemptPasses() {
        CompletedNodeEntity row = mock(CompletedNodeEntity.class);
        when(completedNodes.existsByStudentIdAndNodeId(studentId, nodeId)).thenReturn(true);
        when(completedNodes.findByStudentIdAndNodeId(studentId, nodeId)).thenReturn(Optional.of(row));
        when(movements.findByStudentIdAndNodeId(studentId, nodeId)).thenReturn(List.of(closure));
        service.applyRectification(eventId, payload(2, "DISAPPROVE", 0));
        ArgumentCaptor<XpMovementEntity> captured = ArgumentCaptor.forClass(XpMovementEntity.class);
        verify(movements).saveAndFlush(captured.capture());
        assertEquals(-100L, captured.getValue().getXp());
        verify(row).softDelete();
        verify(completedNodes).save(row);
        verifyNoInteractions(outbox);
    }

    @Test
    void approvedToDisapprovedKeepsNodeWhenAnotherAttemptStillPasses() {
        UUID otherAttempt = UUID.randomUUID();
        XpMovementEntity other = movement(1, "APPROVED", 0, true);
        when(other.getAttemptId()).thenReturn(otherAttempt);
        when(completedNodes.existsByStudentIdAndNodeId(studentId, nodeId)).thenReturn(true);
        when(movements.findByStudentIdAndNodeId(studentId, nodeId)).thenReturn(List.of(closure, other));
        service.applyRectification(eventId, payload(2, "DISAPPROVE", 0));
        verify(completedNodes, never()).findByStudentIdAndNodeId(any(), any());
        verify(completedNodes, never()).save(any());
    }

    @Test
    void approvedToDisapprovedReopensNodeWhenTheOtherAttemptIsAlreadyDisapproved() {
        UUID otherAttempt = UUID.randomUUID();
        XpMovementEntity otherClosure = movement(1, "APPROVED", 0, true);
        XpMovementEntity otherLatest = movement(2, "DISAPPROVE", 0, true);
        when(otherClosure.getAttemptId()).thenReturn(otherAttempt);
        when(otherLatest.getAttemptId()).thenReturn(otherAttempt);
        CompletedNodeEntity row = mock(CompletedNodeEntity.class);
        when(completedNodes.existsByStudentIdAndNodeId(studentId, nodeId)).thenReturn(true);
        when(completedNodes.findByStudentIdAndNodeId(studentId, nodeId)).thenReturn(Optional.of(row));
        when(movements.findByStudentIdAndNodeId(studentId, nodeId))
                .thenReturn(List.of(closure, otherClosure, otherLatest));
        service.applyRectification(eventId, payload(2, "DISAPPROVE", 0));
        verify(row).softDelete();
    }

    @Test
    void reapprovalAfterReopeningRevivesTheCompletionRow() {
        when(completedNodes.restoreDeleted(studentId, nodeId, false)).thenReturn(1);
        when(closure.getStatus()).thenReturn("DISAPPROVE");
        when(prerequisites.recordUnlocksAfter(nodeId, studentId, eventId)).thenReturn(List.of());
        service.applyRectification(eventId, payload(2, "APPROVED", 100));
        verify(completedNodes, never()).save(any());
    }

    @Test
    void reapprovalOfTheSameAttemptAfterReopeningRevivesTheCompletionRow() {
        // El mismo intento ya había aprobado (revisión 1) y la baja de nota lo reabrió:
        // la nueva aprobación tiene que completar el nodo aunque `owned` siga en true.
        when(closure.getStatus()).thenReturn("APPROVED");
        XpMovementEntity downgrade = movement(2, "DISAPPROVE", -100, false);
        when(movements.findByAttemptIdOrderByResultRevisionAsc(attemptId))
                .thenReturn(List.of(closure, downgrade));
        when(completedNodes.existsByStudentIdAndNodeId(studentId, nodeId)).thenReturn(false);
        when(completedNodes.restoreDeleted(studentId, nodeId, false)).thenReturn(1);
        when(prerequisites.recordUnlocksAfter(nodeId, studentId, eventId)).thenReturn(List.of());

        service.applyRectification(eventId, payload(3, "APPROVED", 100));

        verify(completedNodes).restoreDeleted(studentId, nodeId, false);
        verify(completedNodes, never()).save(any());
        verify(outbox).enqueue(eq(OutboxService.NODE_COMPLETED), eq(OutboxService.AGGREGATE_NODE), eq(nodeId),
                eq(courseId), eq(studentId), any());
    }

    @Test
    void reapprovalAfterLoweringPaysNoD4XpWhenTheNodeIsStillCompleted() {
        // Rev 1 aprobó, rev 2 bajó y otro intento volvió a completar el nodo: la
        // re-aprobación de este intento no puede pagar el objetivo otra vez.
        when(closure.getStatus()).thenReturn("APPROVED");
        XpMovementEntity downgrade = movement(2, "DISAPPROVE", -100, false);
        when(movements.findByAttemptIdOrderByResultRevisionAsc(attemptId))
                .thenReturn(List.of(closure, downgrade));
        when(completedNodes.existsByStudentIdAndNodeId(studentId, nodeId)).thenReturn(true);

        service.applyRectification(eventId, payload(3, "APPROVED", 100));

        ArgumentCaptor<XpMovementEntity> captured = ArgumentCaptor.forClass(XpMovementEntity.class);
        verify(movements).saveAndFlush(captured.capture());
        assertEquals(0L, captured.getValue().getXp());
        verify(completedNodes, never()).findByStudentIdAndNodeId(any(), any());
    }

    @Test
    void reapprovalOfAPostPassRepeatRevivesTheCompletionRow() {
        // Un intento D4 vuelve a aprobar con la fila dada de baja: el D4 es del XP,
        // no del completado, así que el nodo se revive igual.
        when(closure.getStatus()).thenReturn("DISAPPROVE");
        when(closure.isPostPassRepeat()).thenReturn(true);
        when(completedNodes.existsByStudentIdAndNodeId(studentId, nodeId)).thenReturn(false);
        when(completedNodes.restoreDeleted(studentId, nodeId, false)).thenReturn(1);
        when(prerequisites.recordUnlocksAfter(nodeId, studentId, eventId)).thenReturn(List.of());

        service.applyRectification(eventId, payload(2, "APPROVED", 300));

        verify(completedNodes).restoreDeleted(studentId, nodeId, false);
        verify(completedNodes, never()).save(any());
    }

    @Test
    void disapprovedRectificationNeverPaysTheTargetEvenWhenThePayloadCarriesIt() {
        when(closure.getStatus()).thenReturn("APPROVED");
        when(completedNodes.existsByStudentIdAndNodeId(studentId, nodeId)).thenReturn(true);
        CompletedNodeEntity row = mock(CompletedNodeEntity.class);
        when(completedNodes.findByStudentIdAndNodeId(studentId, nodeId)).thenReturn(Optional.of(row));
        when(movements.findByStudentIdAndNodeId(studentId, nodeId)).thenReturn(List.of(closure));

        service.applyRectification(eventId, payload(2, "DISAPPROVE", 100));

        ArgumentCaptor<XpMovementEntity> captured = ArgumentCaptor.forClass(XpMovementEntity.class);
        verify(movements).saveAndFlush(captured.capture());
        assertEquals(-100L, captured.getValue().getXp());
        verify(row).softDelete();
    }

    @Test
    void disapprovedNodeThatNoLongerExistsIsNotReopened() {
        when(closure.getStatus()).thenReturn("APPROVED");
        when(nodes.findById(nodeId)).thenReturn(Optional.empty());
        when(completedNodes.existsByStudentIdAndNodeId(studentId, nodeId)).thenReturn(true);

        service.applyRectification(eventId, payload(2, "DISAPPROVE", 0));

        verify(completedNodes, never()).findByStudentIdAndNodeId(any(), any());
        verify(completedNodes, never()).save(any());
    }

    @Test
    void disapprovedExamKeepsItsApprovalAndIsNotReopened() {
        // Un examen se rinde una sola vez: la baja no puede habilitar un reintento.
        NodeEntity exam = new NodeEntity();
        exam.setType(NodeType.EXAM);
        when(nodes.findById(nodeId)).thenReturn(Optional.of(exam));
        when(closure.getStatus()).thenReturn("APPROVED");
        XpMovementEntity downgrade = movement(2, "DISAPPROVE", -100, false);
        when(movements.findByAttemptIdOrderByResultRevisionAsc(attemptId))
                .thenReturn(List.of(closure, downgrade));
        when(completedNodes.existsByStudentIdAndNodeId(studentId, nodeId)).thenReturn(true);

        service.applyRectification(eventId, payload(3, "DISAPPROVE", 0));

        verify(completedNodes, never()).findByStudentIdAndNodeId(any(), any());
        verify(completedNodes, never()).save(any());
    }

    @Test
    void targetRaiseWithdrawsXpAndReopensTheNode() {
        when(closure.getStatus()).thenReturn("APPROVED");
        when(closure.getXp()).thenReturn(100L);
        when(closure.getTargetExperience()).thenReturn(100L);
        when(completedNodes.existsByStudentIdAndNodeId(studentId, nodeId)).thenReturn(true);
        CompletedNodeEntity row = mock(CompletedNodeEntity.class);
        when(completedNodes.findByStudentIdAndNodeId(studentId, nodeId)).thenReturn(Optional.of(row));

        service.applyRectification(eventId, payload(2, "APPROVED", 300));

        ArgumentCaptor<XpMovementEntity> captured = ArgumentCaptor.forClass(XpMovementEntity.class);
        verify(movements).saveAndFlush(captured.capture());
        assertEquals(-100L, captured.getValue().getXp());
        assertEquals(true, captured.getValue().isPendingRedo());
        verify(row).softDelete();
        verify(completedNodes).save(row);
    }

    @Test
    void laterApprovalOfAPendingRedoAttemptDoesNotCompleteTheNode() {
        // Un intento pending_redo ya retiró su XP y reabrió el nodo: otra revisión
        // aprobada del mismo intento no puede revivirlo ni pagar el target.
        when(closure.getStatus()).thenReturn("APPROVED");
        when(closure.getXp()).thenReturn(100L);
        when(closure.getTargetExperience()).thenReturn(100L);
        XpMovementEntity pending = movement(2, "APPROVED", -100, false);
        when(pending.isPendingRedo()).thenReturn(true);
        when(pending.getTargetExperience()).thenReturn(300L);
        when(movements.findByAttemptIdOrderByResultRevisionAsc(attemptId))
                .thenReturn(List.of(closure, pending));
        when(completedNodes.existsByStudentIdAndNodeId(studentId, nodeId)).thenReturn(false);

        service.applyRectification(eventId, payload(3, "APPROVED", 300));

        ArgumentCaptor<XpMovementEntity> captured = ArgumentCaptor.forClass(XpMovementEntity.class);
        verify(movements).saveAndFlush(captured.capture());
        assertEquals(0L, captured.getValue().getXp());
        assertEquals(true, captured.getValue().isPendingRedo());
        verify(completedNodes, never()).findByStudentIdAndNodeId(any(), any());
        verify(completedNodes, never()).save(any());
    }

    @Test
    void disapprovedRevisionOfAPendingRedoAttemptNeverPaysXp() {
        // Aunque Motor mande un target positivo con DISAPPROVE, el intento retirado no cobra.
        when(closure.getStatus()).thenReturn("APPROVED");
        XpMovementEntity pending = movement(2, "APPROVED", -100, false);
        when(pending.isPendingRedo()).thenReturn(true);
        when(pending.getTargetExperience()).thenReturn(300L);
        when(movements.findByAttemptIdOrderByResultRevisionAsc(attemptId))
                .thenReturn(List.of(closure, pending));
        when(completedNodes.existsByStudentIdAndNodeId(studentId, nodeId)).thenReturn(false);

        service.applyRectification(eventId, payload(3, "DISAPPROVE", 300));

        ArgumentCaptor<XpMovementEntity> captured = ArgumentCaptor.forClass(XpMovementEntity.class);
        verify(movements).saveAndFlush(captured.capture());
        assertEquals(0L, captured.getValue().getXp());
        assertEquals(true, captured.getValue().isPendingRedo());
    }

    @Test
    void targetRaiseOnAPostPassRepeatDoesNotReopenTheApprovedNode() {
        // Un intento D4 no vuelve a pagar ni reabre el nodo que sostiene otro intento.
        when(closure.isPostPassRepeat()).thenReturn(true);
        when(closure.getStatus()).thenReturn("APPROVED");
        when(closure.getXp()).thenReturn(0L);
        when(closure.getTargetExperience()).thenReturn(100L);
        when(completedNodes.existsByStudentIdAndNodeId(studentId, nodeId)).thenReturn(true);

        service.applyRectification(eventId, payload(2, "APPROVED", 300));

        ArgumentCaptor<XpMovementEntity> captured = ArgumentCaptor.forClass(XpMovementEntity.class);
        verify(movements).saveAndFlush(captured.capture());
        assertEquals(0L, captured.getValue().getXp());
        assertEquals(false, captured.getValue().isPendingRedo());
        verify(completedNodes, never()).findByStudentIdAndNodeId(any(), any());
        verify(completedNodes, never()).save(any());
    }

    @Test
    void targetRaiseOnAnExamPaysTheDifferenceWithoutReopening() {
        NodeEntity exam = new NodeEntity();
        exam.setType(NodeType.EXAM);
        when(nodes.findById(nodeId)).thenReturn(Optional.of(exam));
        when(closure.getStatus()).thenReturn("APPROVED");
        when(closure.getXp()).thenReturn(100L);
        when(closure.getTargetExperience()).thenReturn(100L);
        when(completedNodes.existsByStudentIdAndNodeId(studentId, nodeId)).thenReturn(true);

        service.applyRectification(eventId, payload(2, "APPROVED", 300));

        ArgumentCaptor<XpMovementEntity> captured = ArgumentCaptor.forClass(XpMovementEntity.class);
        verify(movements).saveAndFlush(captured.capture());
        assertEquals(200L, captured.getValue().getXp());
        assertEquals(false, captured.getValue().isPendingRedo());
        verify(completedNodes, never()).findByStudentIdAndNodeId(any(), any());
    }

    @Test
    void sameTargetApprovalKeepsTheCurrentRule() {
        when(closure.getStatus()).thenReturn("APPROVED");
        when(closure.getXp()).thenReturn(100L);
        when(closure.getTargetExperience()).thenReturn(100L);
        when(completedNodes.existsByStudentIdAndNodeId(studentId, nodeId)).thenReturn(true);

        service.applyRectification(eventId, payload(2, "APPROVED", 100));

        ArgumentCaptor<XpMovementEntity> captured = ArgumentCaptor.forClass(XpMovementEntity.class);
        verify(movements).saveAndFlush(captured.capture());
        assertEquals(0L, captured.getValue().getXp());
        assertEquals(false, captured.getValue().isPendingRedo());
        verify(completedNodes, never()).findByStudentIdAndNodeId(any(), any());
    }

    @Test
    void pendingRedoDoesNotCountAsApprovalWhenReopening() {
        // A quedó pending_redo por una suba de target y B baja: el nodo se reabre.
        UUID otherAttempt = UUID.randomUUID();
        XpMovementEntity aClosure = movement(1, "APPROVED", 100, false);
        XpMovementEntity aPending = movement(2, "APPROVED", 0, false);
        when(aClosure.getAttemptId()).thenReturn(otherAttempt);
        when(aPending.getAttemptId()).thenReturn(otherAttempt);
        when(aPending.isPendingRedo()).thenReturn(true);
        when(closure.getStatus()).thenReturn("APPROVED");
        when(movements.findByAttemptIdOrderByResultRevisionAsc(attemptId)).thenReturn(List.of(closure));
        when(movements.findByStudentIdAndNodeId(studentId, nodeId))
                .thenReturn(List.of(closure, aClosure, aPending));
        when(completedNodes.existsByStudentIdAndNodeId(studentId, nodeId)).thenReturn(true);
        CompletedNodeEntity row = mock(CompletedNodeEntity.class);
        when(completedNodes.findByStudentIdAndNodeId(studentId, nodeId)).thenReturn(Optional.of(row));

        service.applyRectification(eventId, payload(2, "DISAPPROVE", 0));

        verify(row).softDelete();
    }

    @Test
    void postPassRepeatStaysAtZeroXp() {
        when(closure.isPostPassRepeat()).thenReturn(true);
        service.applyRectification(eventId, payload(2, "APPROVED", 300));
        ArgumentCaptor<XpMovementEntity> captured = ArgumentCaptor.forClass(XpMovementEntity.class);
        verify(movements).saveAndFlush(captured.capture());
        assertEquals(-100L, captured.getValue().getXp());
        assertEquals(true, captured.getValue().isPostPassRepeat());
    }

    @Test
    void roadmapOnlyRectificationDoesNotUpdateCourseTotal() {
        when(closure.isCountedInCourse()).thenReturn(false);
        service.applyRectification(eventId, payload(2, "APPROVED", 300));
        ArgumentCaptor<XpMovementEntity> captured = ArgumentCaptor.forClass(XpMovementEntity.class);
        verify(movements).saveAndFlush(captured.capture());
        assertEquals(200L, captured.getValue().getXp());
        assertEquals(false, captured.getValue().isCountedInCourse());
        verify(enrollment, never()).updateFrom(any(StudentCourse.class));
    }

    @Test
    void missingEnrollmentRequiresReconciliation() {
        when(studentCourses.findWithLockByCourseCohortIdAndStudentId(courseId, studentId)).thenReturn(Optional.empty());
        assertThrows(NonRetryableEventException.class,
                () -> service.applyRectification(eventId, payload(2, "APPROVED", 200)));
        verify(movements, never()).saveAndFlush(any());
    }

    // ---------------------------------------------------------------- dispensa de mínimos (HT-22 / G05)

    @Test
    void waivedApprovalOverFailedMinimumsCompletesNodeAndUnlocksDependents() {
        failedMinimumsClosure();
        when(prerequisites.recordUnlocksAfter(nodeId, studentId, eventId)).thenReturn(List.of());

        service.applyRectification(eventId, payload(2, "APPROVED", 100, false, true));

        ArgumentCaptor<XpMovementEntity> captured = ArgumentCaptor.forClass(XpMovementEntity.class);
        verify(movements).saveAndFlush(captured.capture());
        assertEquals(false, captured.getValue().getRequiredMinimumsMet());
        assertEquals(true, captured.getValue().getMinimumsWaived());
        assertEquals(100L, captured.getValue().getXp());
        verify(completedNodes).save(any());
        verify(prerequisites).recordUnlocksAfter(nodeId, studentId, eventId);
    }

    @Test
    void approvalOverFailedMinimumsWithoutWaiverIsStillRejected() {
        failedMinimumsClosure();

        assertThrows(NonRetryableEventException.class,
                () -> service.applyRectification(eventId, payload(2, "APPROVED", 100, false, null)));
        assertThrows(NonRetryableEventException.class,
                () -> service.applyRectification(eventId, payload(2, "APPROVED", 100, false, false)));

        verify(movements, never()).saveAndFlush(any());
        verify(completedNodes, never()).save(any());
    }

    @Test
    void waiverDoesNotApproveWhenTheVerdictIsDisapprove() {
        failedMinimumsClosure();

        service.applyRectification(eventId, payload(2, "DISAPPROVE", 0, false, true));

        verify(movements).saveAndFlush(any());
        verify(completedNodes, never()).save(any());
    }

    @Test
    void waiverOnAnAttemptThatMetTheMinimumsChangesNothing() {
        closure = movement(1, "DISAPPROVE", 0, false, true, null);
        when(movements.findByAttemptIdOrderByResultRevisionAsc(attemptId)).thenReturn(List.of(closure));
        when(prerequisites.recordUnlocksAfter(nodeId, studentId, eventId)).thenReturn(List.of());

        service.applyRectification(eventId, payload(2, "APPROVED", 100, null, true));

        ArgumentCaptor<XpMovementEntity> captured = ArgumentCaptor.forClass(XpMovementEntity.class);
        verify(movements).saveAndFlush(captured.capture());
        assertEquals(true, captured.getValue().getRequiredMinimumsMet());
        verify(completedNodes).save(any());
    }

    @Test
    void rectificationOfAReversedAttemptIsIgnoredEvenWithTheRevisionOfTheReversal() {
        XpMovementEntity reversal = movement(2, XpMovementEntity.STATUS_REVERSED, -100, false);
        when(reversal.isReversal()).thenReturn(true);
        when(movements.findByAttemptIdOrderByResultRevisionAsc(attemptId)).thenReturn(List.of(closure, reversal));

        service.applyRectification(eventId, payload(2, "APPROVED", 200));

        verify(movements, never()).saveAndFlush(any());
        verify(enrollment, never()).updateFrom(any());
        verify(completedNodes, never()).save(any());
    }

    @Test
    void laterRevisionWithoutWaiverDisapprovesRemovesXpAndKeepsTheCompletedNode() {
        failedMinimumsClosure();
        XpMovementEntity waived = movement(2, "APPROVED", 100, false, false, true);
        when(movements.findByAttemptIdOrderByResultRevisionAsc(attemptId)).thenReturn(List.of(closure, waived));
        when(completedNodes.existsByStudentIdAndNodeId(studentId, nodeId)).thenReturn(true);

        service.applyRectification(eventId, payload(3, "DISAPPROVE", 0, false, false));

        ArgumentCaptor<XpMovementEntity> captured = ArgumentCaptor.forClass(XpMovementEntity.class);
        verify(movements).saveAndFlush(captured.capture());
        assertEquals(-100L, captured.getValue().getXp());
        assertEquals(false, captured.getValue().getMinimumsWaived());
        verify(completedNodes, never()).save(any());
    }

    @Test
    void replayOfAWaivedRevisionIsIgnoredButAnotherWaiverValueConflicts() {
        failedMinimumsClosure();
        XpMovementEntity waived = movement(2, "APPROVED", 100, false, false, true);
        when(waived.getScore()).thenReturn(90);
        when(movements.findByAttemptIdOrderByResultRevisionAsc(attemptId)).thenReturn(List.of(closure, waived));
        when(movements.findByEventId(eventId)).thenReturn(Optional.of(waived));

        service.applyRectification(eventId, payload(2, "APPROVED", 100, false, true));
        verify(movements, never()).saveAndFlush(any());

        assertThrows(NonRetryableEventException.class,
                () -> service.applyRectification(eventId, payload(2, "APPROVED", 100, false, false)));
        assertThrows(NonRetryableEventException.class,
                () -> service.applyRectification(eventId, payload(2, "APPROVED", 100, false, null)));
        verify(movements, never()).saveAndFlush(any());
    }

    @Test
    void anAbsentWaiverAndAnExplicitFalseAreTheSameOnReplay() {
        failedMinimumsClosure();
        XpMovementEntity stored = movement(2, "DISAPPROVE", -100, false, false, null);
        when(stored.getScore()).thenReturn(90);
        when(movements.findByAttemptIdOrderByResultRevisionAsc(attemptId)).thenReturn(List.of(closure, stored));
        when(movements.findByEventId(eventId)).thenReturn(Optional.of(stored));

        service.applyRectification(eventId, payload(2, "DISAPPROVE", 0, false, false));

        verify(movements, never()).saveAndFlush(any());
    }

    /** Cierre desaprobado porque no se cumplieron los mínimos obligatorios del plan de corrección. */
    private void failedMinimumsClosure() {
        closure = movement(1, "DISAPPROVE", 0, false, false, null);
        when(movements.findByAttemptIdOrderByResultRevisionAsc(attemptId)).thenReturn(List.of(closure));
    }

    @Test
    void unboundedTargetExperienceIsRejectedBeforeTouchingTheLedger() {
        assertThrows(NonRetryableEventException.class,
                () -> service.applyRectification(eventId,
                        payload(2, "APPROVED", com.utn.tpi.roadmap.events.XpEventLimits.MAX_XP_PER_EVENT + 1)));
        verify(movements, never()).saveAndFlush(any());
        verify(studentCourses, never()).findWithLockByCourseCohortIdAndStudentId(any(), any());
    }

    private void apply(int revision, String status, long targetXp) {
        when(movements.findByAttemptIdOrderByResultRevisionAsc(attemptId)).thenReturn(List.of(closure));
        ChallengeResultRectifiedPayload payload = payload(revision, status, targetXp);
        service.applyRectification(eventId, payload);
    }

    private ChallengeResultRectifiedPayload payload(int revision, String status, long xp) {
        return payload(revision, status, xp, null, null);
    }

    private ChallengeResultRectifiedPayload payload(int revision, String status, long xp, Boolean minimums,
                                                    Boolean waived) {
        return new ChallengeResultRectifiedPayload(studentId, courseId, attemptId, challengeId, revision,
                status, 90, xp, minimums, null, null, null, null, waived);
    }

    private XpMovementEntity movement(int revision, String status, long xp, boolean repeat) {
        return movement(revision, status, xp, repeat, null, null);
    }

    private XpMovementEntity movement(int revision, String status, long xp, boolean repeat, Boolean minimums,
                                      Boolean waived) {
        XpMovementEntity movement = mock(XpMovementEntity.class);
        when(movement.getResultRevision()).thenReturn(revision);
        when(movement.getMaxScore()).thenReturn(null);
        when(movement.getRequiredMinimumsMet()).thenReturn(minimums);
        when(movement.getMinimumsWaived()).thenReturn(waived);
        when(movement.getTargetExperience()).thenReturn(null);
        when(movement.getStatus()).thenReturn(status);
        when(movement.getXp()).thenReturn(xp);
        when(movement.isPostPassRepeat()).thenReturn(repeat);
        when(movement.getNodeId()).thenReturn(nodeId);
        when(movement.getCourseCohortId()).thenReturn(courseId);
        when(movement.getStudentId()).thenReturn(studentId);
        when(movement.getChallengeId()).thenReturn(challengeId);
        when(movement.getAttemptId()).thenReturn(attemptId);
        when(movement.getSectionId()).thenReturn(UUID.randomUUID());
        when(movement.getRoadmapId()).thenReturn(UUID.randomUUID());
        when(movement.isCountedInCourse()).thenReturn(true);
        when(movement.getAttemptNumber()).thenReturn(1);
        return movement;
    }
}
