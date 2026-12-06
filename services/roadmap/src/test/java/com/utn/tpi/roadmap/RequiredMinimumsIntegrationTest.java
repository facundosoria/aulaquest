package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.utn.tpi.roadmap.dtos.GraphDtos.NodeRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionRequest;
import com.utn.tpi.roadmap.dtos.ProgressDtos.XpMovementView;
import com.utn.tpi.roadmap.entities.NodePrerequisiteEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.entities.XpMovementEntity;
import com.utn.tpi.roadmap.events.NonRetryableEventException;
import com.utn.tpi.roadmap.events.RoadmapEventListener;
import com.utn.tpi.roadmap.events.outbox.OutboxEventRepository;
import com.utn.tpi.roadmap.events.outbox.OutboxService;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.NodePrerequisiteRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.repositories.XpMovementRepository;
import com.utn.tpi.roadmap.services.GraphService;
import com.utn.tpi.roadmap.services.PrerequisiteService;
import com.utn.tpi.roadmap.services.ProgressService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.MessageSource;
import org.springframework.data.domain.Pageable;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.AopTestUtils;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;

/** Contrato híbrido contra H2/Flyway, transacciones reales y transporte local, sin broker. */
@SpringBootTest
class RequiredMinimumsIntegrationTest {

    @Autowired private GraphService graph;
    @Autowired private ProgressService progress;
    @Autowired private PrerequisiteService prerequisites;
    @Autowired private ObjectMapper mapper;
    @Autowired private MessageSource messages;
    @Autowired private StudentCourseRepository enrollments;
    @Autowired private XpMovementRepository movements;
    @Autowired private CompletedNodeRepository completed;
    @Autowired private NodePrerequisiteRepository nodePrerequisites;
    @Autowired private OutboxEventRepository outboxEvents;
    @MockitoSpyBean private OutboxService outbox;

    private final UUID courseId = UUID.randomUUID();
    private final UUID studentId = UUID.randomUUID();
    private final UUID challengeId = UUID.randomUUID();
    private UUID sectionId;
    private UUID nodeId;
    private RoadmapEventListener listener;
    private Acknowledgment ack;

    @BeforeEach
    void setUp() {
        reset(AopTestUtils.<OutboxService>getUltimateTargetObject(outbox));
        listener = new RoadmapEventListener(progress, mapper, messages);
        ack = mock(Acknowledgment.class);
        sectionId = graph.createSection(courseId, new SectionRequest("Minimums", 1)).id();
        nodeId = graph.createNode(sectionId,
                new NodeRequest(NodeType.PRACTICAL_CHALLENGE, "Practical", 1, challengeId, false,
                        LivesPolicy.STANDARD, null, null, null, null, null, null, null, null, null,
                        null, null, null, null, null, null, null, null, null)).id();
        StudentCourseEntity enrollment = new StudentCourseEntity();
        enrollment.setCourseCohortId(courseId);
        enrollment.setStudentId(studentId);
        enrollment.setActive(true);
        enrollment.setLives(3);
        enrollments.save(enrollment);
    }

    @Test
    void highScoreWithFailedMinimumStoresEvidenceWithoutApprovalOrRewards() {
        ObjectNode event = closure("DISAPPROVE", false, 95, 100, 0);
        consume(event);
        XpMovementEntity row = rows(event).getFirst();
        assertThat(row.getScore()).isEqualTo(95);
        assertThat(row.getRequiredMinimumsMet()).isFalse();
        assertThat(row.getMaxScore()).isEqualTo(100);
        assertThat(totalXp()).isZero();
        assertThat(completed.existsByStudentIdAndNodeId(studentId, nodeId)).isFalse();
        assertThat(outboxEvents.findAll()).noneMatch(e -> e.getAggregateId().equals(nodeId));
        assertThat(XpMovementView.from(row).requiredMinimumsMet()).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"true", "false", "null", "absent"})
    void disapprovalNeverCompletesNode(String minimum) {
        ObjectNode event = closure("DISAPPROVE", null, 95, 100, 0);
        setMinimum(result(event), minimum);
        consume(event);
        assertThat(completed.existsByStudentIdAndNodeId(studentId, nodeId)).isFalse();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(booleans = true)
    void approvedWithTrueOrLegacyNullCompletesNormally(Boolean minimum) {
        ObjectNode event = closure("APPROVED", minimum, 80, 100, 250);
        consume(event);
        consume(event);
        assertThat(rows(event)).hasSize(1);
        assertThat(totalXp()).isEqualTo(250);
        assertThat(completed.existsByStudentIdAndNodeId(studentId, nodeId)).isTrue();
    }

    @Test
    void legacyAbsentMinimumApprovesByStatus() {
        ObjectNode event = closure("APPROVED", null, 80, 100, 250);
        result(event).remove("required_minimums_met");
        consume(event);
        assertThat(rows(event).getFirst().getRequiredMinimumsMet()).isNull();
        assertThat(completed.existsByStudentIdAndNodeId(studentId, nodeId)).isTrue();
    }

    @Test
    void contradictoryApprovalHasNoEffectsAndDoesNotAcknowledge() {
        ObjectNode event = closure("APPROVED", false, 95, 100, 250);
        NonRetryableEventException conflict = assertThrows(NonRetryableEventException.class, () -> consume(event));
        assertThat(conflict.getMessage()).contains("mínimos obligatorios");
        assertThat(rows(event)).isEmpty();
        assertThat(totalXp()).isZero();
        assertThat(completed.existsByStudentIdAndNodeId(studentId, nodeId)).isFalse();
        verify(ack, never()).acknowledge();
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"true\"", "\"false\"", "1", "0", "1.0", "[]", "{}", "\"\""})
    void malformedMinimumIsRejectedInBothSchemas(String minimum) throws Exception {
        ObjectNode event = closure("APPROVED", true, 95, 100, 250);
        result(event).set("required_minimums_met", mapper.readTree(minimum));
        assertThrows(NonRetryableEventException.class, () -> consume(event));
        ObjectNode revision = rectification(event, 2, "APPROVED", true, 99, 300);
        payload(revision).set("required_minimums_met", mapper.readTree(minimum));
        assertThrows(NonRetryableEventException.class, () -> consume(revision));
        assertThat(rows(event)).isEmpty();
        verify(ack, never()).acknowledge();
    }

    @Test
    void falseSurvivesScoreOnlyRevisionAndLateLegacySnapshots() {
        ObjectNode event = closure("DISAPPROVE", false, 95, 100, 0);
        consume(event);
        ObjectNode revision = rectification(event, 2, "DISAPPROVE", null, 99, 0);
        payload(revision).remove("required_minimums_met");
        consume(revision);
        ObjectNode republished = revision.deepCopy().put("event_id", UUID.randomUUID().toString());
        consume(republished);
        ObjectNode lateClosure = event.deepCopy().put("event_id", UUID.randomUUID().toString());
        result(lateClosure).remove("required_minimums_met");
        consume(lateClosure);
        assertThat(rows(event)).hasSize(2);
        assertThat(rows(event).getLast().getScore()).isEqualTo(99);
        assertThat(rows(event).getLast().getRequiredMinimumsMet()).isFalse();
        assertThat(completed.existsByStudentIdAndNodeId(studentId, nodeId)).isFalse();
        ObjectNode attemptedOverride = rectification(event, 3, "APPROVED", null, 99, 300);
        assertThrows(NonRetryableEventException.class, () -> consume(attemptedOverride));
        payload(attemptedOverride).put("required_minimums_met", true);
        assertThrows(NonRetryableEventException.class, () -> consume(attemptedOverride));
        assertThat(rows(event)).hasSize(2);
    }

    @Test
    void teacherWaiverApprovesOverFailedMinimumsAndCompletesTheNode() {
        UUID dependent = graph.createNode(sectionId,
                new NodeRequest(NodeType.THEORETICAL_CHALLENGE, "Dependent", 2, UUID.randomUUID(), false,
                        LivesPolicy.STANDARD, null, null, null, null, null, null, null, null, null,
                        null, null, null, null, null, null, null, null, null)).id();
        NodePrerequisiteEntity edge = new NodePrerequisiteEntity();
        edge.setNodeId(dependent);
        edge.setPrerequisiteNodeId(nodeId);
        nodePrerequisites.save(edge);
        ObjectNode event = closure("DISAPPROVE", false, 95, 100, 0);
        consume(event);
        assertThat(prerequisites.isSatisfied(dependent, studentId)).isFalse();
        ObjectNode waived = rectification(event, 2, "APPROVED", false, 100, 300);
        payload(waived).put("minimums_waived", true);
        consume(waived);

        XpMovementEntity row = rows(event).getLast();
        assertThat(row.getRequiredMinimumsMet()).isFalse();
        assertThat(row.getMinimumsWaived()).isTrue();
        assertThat(totalXp()).isEqualTo(300);
        assertThat(completed.existsByStudentIdAndNodeId(studentId, nodeId)).isTrue();
        assertThat(prerequisites.isSatisfied(dependent, studentId)).isTrue();
        assertThat(outboxEvents.findAll()).anyMatch(e -> dependent.equals(e.getAggregateId())
                && OutboxService.NODE_UNLOCKED.equals(e.getEventType()));
        consume(waived);
        assertThat(rows(event)).hasSize(2);
    }

    @Test
    void waiverBelongsToItsRevisionAndALaterOneWithoutItDisapproves() {
        ObjectNode event = closure("DISAPPROVE", false, 95, 100, 0);
        consume(event);
        ObjectNode waived = rectification(event, 2, "APPROVED", false, 100, 300);
        payload(waived).put("minimums_waived", true);
        consume(waived);

        consume(rectification(event, 3, "DISAPPROVE", false, 60, 0));
        assertThat(totalXp()).isZero();
        assertThat(rows(event).getLast().getMinimumsWaived()).isNull();
        // Sin otro intento aprobado, la baja de la última revisión reabre el nodo.
        assertThat(completed.existsByStudentIdAndNodeId(studentId, nodeId)).isFalse();

        ObjectNode withoutWaiver = rectification(event, 4, "APPROVED", false, 100, 300);
        assertThrows(NonRetryableEventException.class, () -> consume(withoutWaiver));
        assertThat(rows(event)).hasSize(3);
    }

    @Test
    void revisionsCompensateOnceAndRankingUsesLatestScore() {
        ObjectNode event = closure("APPROVED", true, 90, 100, 250);
        consume(event);
        ObjectNode second = rectification(event, 2, "DISAPPROVE", false, 40, 0);
        consume(second);
        consume(second.deepCopy().put("event_id", UUID.randomUUID().toString()));
        ObjectNode third = rectification(event, 3, "DISAPPROVE", false, 30, 0);
        consume(third);
        consume(second);
        consume(event);
        assertThat(rows(event)).extracting(XpMovementEntity::getXp).containsExactly(250L, -250L, 0L);
        assertThat(totalXp()).isZero();
        // Revisión 1 aprobó y las siguientes no: el nodo queda reabierto.
        assertThat(completed.existsByStudentIdAndNodeId(studentId, nodeId)).isFalse();
        List<Object[]> ranking = movements.findAverageBestScoresByStudent(List.of(rows(event).getFirst().getRoadmapId()));
        assertThat(((Number) ranking.getFirst()[1]).doubleValue()).isEqualTo(30.0);
    }

    @Test
    void repeatedRevisionWithChangedDataOrIdentityIsConflict() {
        ObjectNode event = closure("DISAPPROVE", false, 95, 100, 0);
        consume(event);
        ObjectNode second = rectification(event, 2, "DISAPPROVE", false, 99, 0);
        consume(second);
        ObjectNode incompatible = second.deepCopy().put("event_id", UUID.randomUUID().toString());
        payload(incompatible).put("target_experience", 10);
        assertThrows(NonRetryableEventException.class, () -> consume(incompatible));
        payload(incompatible).put("target_experience", 0).put("score", 98);
        assertThrows(NonRetryableEventException.class, () -> consume(incompatible));
        payload(incompatible).put("score", 99).put("challenge_id", UUID.randomUUID().toString());
        assertThrows(NonRetryableEventException.class, () -> consume(incompatible));
        payload(incompatible).put("challenge_id", challengeId.toString())
                .put("closure_event_id", UUID.randomUUID().toString());
        assertThrows(NonRetryableEventException.class, () -> consume(incompatible));
        assertThat(rows(event)).hasSize(2);
    }

    @Test
    void repeatedInitialAttemptWithNewEventIdDoesNotPayAgain() {
        ObjectNode event = closure("DISAPPROVE", true, 60, 100, 10);
        consume(event);
        ObjectNode duplicate = event.deepCopy().put("event_id", UUID.randomUUID().toString());
        consume(duplicate);
        assertThat(totalXp()).isEqualTo(10);
        result(duplicate).put("score", 61);
        assertThrows(NonRetryableEventException.class, () -> consume(duplicate));
        assertThat(rows(event)).hasSize(1);
    }

    @Test
    void legacyWithoutAttemptCanOnlyDeduplicateByEventIdentity() {
        ObjectNode event = closure("DISAPPROVE", null, 60, 100, 10);
        payload(event).remove("id_attempt");
        consume(event);
        consume(event);
        assertThat(totalXp()).isEqualTo(10);
        consume(event.deepCopy().put("event_id", UUID.randomUUID().toString()));
        assertThat(totalXp()).isEqualTo(20);
        assertThat(movements.findByStudentIdAndCourseCohortId(studentId, courseId, Pageable.unpaged())).hasSize(2);
    }

    @Test
    void newRevisionCanIntroduceMinimumsWithoutBackfillingLegacyClosure() {
        ObjectNode event = closure("DISAPPROVE", null, 60, 100, 0);
        result(event).remove(List.of("required_minimums_met", "max_score"));
        consume(event);
        consume(rectification(event, 2, "DISAPPROVE", false, 99, 0));
        assertThat(rows(event).getFirst().getRequiredMinimumsMet()).isNull();
        assertThat(rows(event).getFirst().getPreviousResultRevision()).isNull();
        assertThat(rows(event).getLast().getRequiredMinimumsMet()).isFalse();
        assertThat(rows(event).getLast().getPreviousResultRevision()).isEqualTo(1);
        assertThat(rows(event).getLast().getSourceRevision()).isEqualTo(12);
        assertThat(completed.existsByStudentIdAndNodeId(studentId, nodeId)).isFalse();
    }

    @Test
    void newRevisionCanIntroduceUnknownScaleAndLaterRevisionsInheritIt() {
        ObjectNode event = closure("DISAPPROVE", null, 60, 100, 0);
        result(event).remove("max_score");
        consume(event);
        ObjectNode second = rectification(event, 2, "DISAPPROVE", false, 190, 0);
        payload(second).put("max_score", 200);
        consume(second);
        consume(rectification(event, 3, "DISAPPROVE", null, 199, 0));
        assertThat(rows(event).getFirst().getMaxScore()).isNull();
        assertThat(rows(event).getLast().getMaxScore()).isEqualTo(200);
        assertThat(rows(event).getLast().getRequiredMinimumsMet()).isFalse();
        ObjectNode changedScale = rectification(event, 4, "DISAPPROVE", false, 90, 0);
        payload(changedScale).put("max_score", 100);
        assertThrows(NonRetryableEventException.class, () -> consume(changedScale));
        assertThat(rows(event)).hasSize(3);
    }

    @ParameterizedTest
    @ValueSource(strings = {"required_minimums_met", "max_score"})
    void replayCannotBackfillUnknownInitialEvidence(String field) {
        ObjectNode event = closure("DISAPPROVE", null, 60, 100, 0);
        result(event).remove(List.of("required_minimums_met", "max_score"));
        consume(event);
        ObjectNode replay = event.deepCopy().put("event_id", UUID.randomUUID().toString());
        if ("required_minimums_met".equals(field)) {
            result(replay).put(field, false);
        } else {
            result(replay).put(field, 100);
        }
        assertThrows(NonRetryableEventException.class, () -> consume(replay));
        assertThat(rows(event)).hasSize(1);
        assertThat(rows(event).getFirst().getRequiredMinimumsMet()).isNull();
        assertThat(rows(event).getFirst().getMaxScore()).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"required_minimums_met", "max_score", "previous_result_revision", "source_revision"})
    void replayCannotBackfillUnknownRevisionEvidence(String field) {
        ObjectNode event = closure("DISAPPROVE", null, 60, 100, 0);
        result(event).remove("max_score");
        consume(event);
        ObjectNode second = rectification(event, 2, "DISAPPROVE", null, 65, 0);
        payload(second).remove(List.of("previous_result_revision", "source_revision"));
        consume(second);
        ObjectNode replay = second.deepCopy().put("event_id", UUID.randomUUID().toString());
        switch (field) {
            case "required_minimums_met" -> payload(replay).put(field, false);
            case "max_score" -> payload(replay).put(field, 100);
            case "previous_result_revision" -> payload(replay).put(field, 1);
            case "source_revision" -> payload(replay).put(field, 12);
            default -> throw new IllegalArgumentException(field);
        }
        assertThrows(NonRetryableEventException.class, () -> consume(replay));
        assertThat(rows(event)).hasSize(2);
        assertThat(rows(event).getLast().getRequiredMinimumsMet()).isNull();
        assertThat(rows(event).getLast().getMaxScore()).isNull();
        assertThat(rows(event).getLast().getPreviousResultRevision()).isNull();
        assertThat(rows(event).getLast().getSourceRevision()).isNull();
    }

    @Test
    void snapshotCanSkipUnseenRevisionsAndIgnoreTheirDelayedArrival() {
        ObjectNode event = closure("APPROVED", true, 80, 100, 250);
        consume(event);
        ObjectNode third = rectification(event, 3, "APPROVED", true, 95, 250);
        consume(third);
        consume(rectification(event, 2, "APPROVED", true, 90, 275));
        assertThat(rows(event)).extracting(XpMovementEntity::getResultRevision).containsExactly(1, 3);
        assertThat(rows(event).getLast().getPreviousResultRevision()).isEqualTo(2);
        assertThat(totalXp()).isEqualTo(250);
    }

    @Test
    void newRevisionCannotReferenceBeforeLastAppliedRevision() {
        ObjectNode event = closure("DISAPPROVE", true, 60, 100, 0);
        consume(event);
        consume(rectification(event, 2, "DISAPPROVE", true, 65, 0));
        ObjectNode third = rectification(event, 3, "DISAPPROVE", true, 68, 0);
        payload(third).put("previous_result_revision", 1);
        assertThrows(NonRetryableEventException.class, () -> consume(third));
        assertThat(rows(event)).hasSize(2);
        assertThat(rows(event).getLast().getScore()).isEqualTo(65);
    }

    @Test
    void rectificationBeforeBaseRequiresReconciliationAndCanBeReplayedAfterBase() {
        ObjectNode event = closure("DISAPPROVE", false, 95, 100, 0);
        ObjectNode revision = rectification(event, 2, "DISAPPROVE", false, 99, 0);
        assertThrows(NonRetryableEventException.class, () -> consume(revision));
        verify(ack, never()).acknowledge();
        consume(event);
        consume(revision);
        assertThat(rows(event)).hasSize(2);
    }

    @Test
    void anotherFailedAttemptKeepsApprovalAndD4PreventsSecondXpAward() {
        ObjectNode first = closure("APPROVED", true, 80, 100, 250);
        consume(first);
        ObjectNode second = closure("DISAPPROVE", null, 50, 100, 0);
        consume(second);
        ObjectNode revision = rectification(second, 2, "APPROVED", true, 90, 300);
        consume(revision);
        consume(revision.deepCopy().put("event_id", UUID.randomUUID().toString()));
        assertThat(totalXp()).isEqualTo(250);
        assertThat(rows(second).getLast().getXp()).isZero();
        assertThat(rows(second).getLast().getTargetExperience()).isEqualTo(300);
        assertThat(rows(second).getLast().isPostPassRepeat()).isTrue();
        assertThat(completed.existsByStudentIdAndNodeId(studentId, nodeId)).isTrue();
    }

    @Test
    void nonHundredScaleIsStoredAndInheritedWithoutAffectingVerdict() {
        ObjectNode event = closure("DISAPPROVE", false, 190, 200, 0);
        consume(event);
        ObjectNode revision = rectification(event, 2, "DISAPPROVE", false, 199, 0);
        consume(revision);
        XpMovementView view = XpMovementView.from(rows(event).getLast());
        assertThat(view.score()).isEqualTo(199);
        assertThat(view.maxScore()).isEqualTo(200);
        assertThat(completed.existsByStudentIdAndNodeId(studentId, nodeId)).isFalse();
    }

    @Test
    void abortedAndPracticalCorrectionHaveNoLocalEffects() {
        ObjectNode event = closure("DISAPPROVE", null, 95, 100, 0);
        event.put("event_type", "CHALLENGE_ABORTED");
        result(event).putNull("status").putNull("score").put("closure_reason", "CANCELLED");
        consume(event);
        event.put("event_type", "CHALLENGE_CORRECTED").put("producer", "tema-05-practical-service");
        consume(event);
        assertThat(rows(event)).isEmpty();
        assertThat(totalXp()).isZero();
    }

    @Test
    void failureAfterLedgerInsertRollsBackAllEffectsThenRetryAppliesOnce() {
        ObjectNode event = closure("APPROVED", true, 80, 100, 250);
        doThrow(new IllegalStateException("simulated crash"))
                .when(AopTestUtils.<OutboxService>getUltimateTargetObject(outbox))
                .enqueue(any(), any(), any(), any(), any(), any());
        assertThrows(IllegalStateException.class, () -> consume(event));
        assertThat(rows(event)).isEmpty();
        assertThat(totalXp()).isZero();
        assertThat(completed.existsByStudentIdAndNodeId(studentId, nodeId)).isFalse();
        verify(ack, never()).acknowledge();
        reset(AopTestUtils.<OutboxService>getUltimateTargetObject(outbox));
        consume(event);
        consume(event);
        assertThat(rows(event)).hasSize(1);
        assertThat(totalXp()).isEqualTo(250);
    }

    @Test
    void lostAcknowledgmentAfterCommitDoesNotRepeatEffects() {
        ObjectNode event = closure("APPROVED", true, 80, 100, 250);
        doThrow(new IllegalStateException("lost acknowledgment")).when(ack).acknowledge();
        assertThrows(IllegalStateException.class, () -> consume(event));
        assertThat(rows(event)).hasSize(1);
        assertThat(totalXp()).isEqualTo(250);
        ack = mock(Acknowledgment.class);
        consume(event);
        assertThat(rows(event)).hasSize(1);
        assertThat(totalXp()).isEqualTo(250);
        assertThat(outboxEvents.findAll().stream().filter(e -> nodeId.equals(e.getAggregateId())
                && OutboxService.NODE_COMPLETED.equals(e.getEventType())).count()).isEqualTo(1);
    }

    @ParameterizedTest
    @ValueSource(longs = {-1L, 1_000_001L})
    void outOfRangeXpIsNonRetryableAndLeavesNoTrace(long xp) {
        ObjectNode event = closure("APPROVED", true, 80, 100, xp);

        assertThrows(NonRetryableEventException.class, () -> consume(event));

        assertThat(rows(event)).isEmpty();
        assertThat(totalXp()).isZero();
        assertThat(completed.existsByStudentIdAndNodeId(studentId, nodeId)).isFalse();
        verify(ack, never()).acknowledge();
    }

    @Test
    void rectificationWithOutOfRangeTargetExperienceLeavesTheClosureIntact() {
        ObjectNode closure = closure("APPROVED", true, 80, 100, 250);
        consume(closure);
        reset(ack);
        ObjectNode rectified = rectification(closure, 2, "APPROVED", true, 80, 1_000_001L);

        assertThrows(NonRetryableEventException.class, () -> consume(rectified));

        assertThat(rows(closure)).hasSize(1);
        assertThat(rows(closure).getFirst().getXp()).isEqualTo(250);
        assertThat(totalXp()).isEqualTo(250);
        verify(ack, never()).acknowledge();
    }

    @Test
    void twoConsumersSerializeSameBusinessRevision() throws Exception {
        ObjectNode event = closure("DISAPPROVE", true, 60, 100, 10);
        ObjectNode republished = event.deepCopy().put("event_id", UUID.randomUUID().toString());
        CyclicBarrier barrier = new CyclicBarrier(2);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> { barrier.await(); OrganizationContext.withOrganization(TestOrganization.ID, () -> consume(event)); return null; });
            var second = executor.submit(() -> { barrier.await(); OrganizationContext.withOrganization(TestOrganization.ID, () -> consume(republished)); return null; });
            first.get();
            second.get();
        }
        assertThat(rows(event)).hasSize(1);
        assertThat(totalXp()).isEqualTo(10);
    }

    private ObjectNode closure(String status, Boolean minimum, int score, int maximum, long xp) {
        ObjectNode event = mapper.createObjectNode();
        event.put("event_id", UUID.randomUUID().toString()).put("event_type", "CHALLENGE_COMPLETED")
                .put("event_version", 1).put("timestamp", "2026-10-24T12:20:00Z")
                .put("producer", "tema-03-challenges-service");
        ObjectNode body = event.putObject("payload");
        body.put("id_user", studentId.toString()).put("id_course", courseId.toString())
                .put("id_node", nodeId.toString()).put("id_attempt", UUID.randomUUID().toString())
                .put("challenge_id", challengeId.toString()).put("challenge_version", 1)
                .put("challenge_type", "NORMAL").put("content_type", "PRACTICAL").put("difficulty", "MEDIUM")
                .put("mandatory", true).put("performed_by_user_id", studentId.toString())
                .put("performed_by_role", "STUDENT");
        ObjectNode resources = body.putObject("resources");
        resources.put("coins", 0.00).put("xp", xp).put("add_live", false).put("subtract_live", false);
        resources.putArray("active_item");
        ObjectNode result = body.putObject("result");
        result.put("status", status).put("score", score).put("max_score", maximum)
                .put("completed_at", "2026-10-24T12:20:00Z").put("late", false).put("attempt_number", 1)
                .put("resolution_time", 1200.0).put("started_at", "2026-10-24T12:00:00Z")
                .put("submitted_at", "2026-10-24T12:20:00Z").put("approval_threshold", 70)
                .put("max_attempts", 3).put("last_attempt", false).putNull("closure_reason")
                .putNull("closure_detail").putNull("cause").put("required_minimums_met", minimum);
        return event;
    }

    private ObjectNode rectification(ObjectNode closure, int revision, String status, Boolean minimum, int score, long xp) {
        ObjectNode event = closure.deepCopy();
        event.put("event_type", "CHALLENGE_RESULT_RECTIFIED").put("event_id", UUID.randomUUID().toString());
        ObjectNode body = payload(event);
        body.remove(List.of("result", "resources", "id_node"));
        body.put("closure_event_id", closure.get("event_id").asText()).put("result_revision", revision)
                .put("previous_result_revision", revision - 1).put("source_revision", revision + 10)
                .put("status", status).put("score", score).put("target_experience", xp)
                .put("required_minimums_met", minimum);
        return event;
    }

    private void setMinimum(ObjectNode target, String value) {
        if ("absent".equals(value)) {
            target.remove("required_minimums_met");
        } else if ("null".equals(value)) {
            target.putNull("required_minimums_met");
        } else {
            target.put("required_minimums_met", Boolean.parseBoolean(value));
        }
    }

    private ObjectNode payload(ObjectNode event) {
        return (ObjectNode) event.get("payload");
    }

    private ObjectNode result(ObjectNode event) {
        return (ObjectNode) payload(event).get("result");
    }

    private void consume(ObjectNode event) {
        listener.onChallengeClosureEvent(event.toString(), ack);
    }

    private List<XpMovementEntity> rows(ObjectNode closure) {
        return movements.findByAttemptIdOrderByResultRevisionAsc(UUID.fromString(payload(closure).get("id_attempt").asText()));
    }

    private long totalXp() {
        return enrollments.findByCourseCohortIdAndStudentId(courseId, studentId).orElseThrow().getTotalXp();
    }
}
