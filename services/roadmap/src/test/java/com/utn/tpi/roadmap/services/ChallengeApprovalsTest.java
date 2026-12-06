package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.entities.XpMovementEntity;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** #471: cada intento vale por su última revisión, como en la rectificación. */
class ChallengeApprovalsTest {

    private final UUID student = UUID.randomUUID();

    private final UUID deletedNode = UUID.randomUUID();

    private final UUID newNode = UUID.randomUUID();

    private final UUID attempt = UUID.randomUUID();

    @Test
    @DisplayName("un intento aprobado en otro nodo cuenta")
    void anApprovedAttemptOnAnotherNodeCounts() {
        assertThat(ChallengeApprovals.approvedStudents(List.of(movement(deletedNode, 1, "APPROVED", false)),
                newNode)).containsExactly(student);
    }

    @Test
    @DisplayName("los movimientos del propio nodo no cuentan")
    void theMovementsOfTheNodeItselfDoNotCount() {
        assertThat(ChallengeApprovals.approvedStudents(List.of(movement(newNode, 1, "APPROVED", false)),
                newNode)).isEmpty();
    }

    @Test
    @DisplayName("una rectificación que baja el intento lo deja sin aprobar")
    void aDowngradingRectificationWins() {
        assertThat(ChallengeApprovals.approvedStudents(List.of(
                movement(deletedNode, 2, "REJECTED", false),
                movement(deletedNode, 1, "APPROVED", false)), newNode)).isEmpty();
    }

    @Test
    @DisplayName("un intento con rehacer pendiente no cuenta como aprobado")
    void aPendingRedoIsNotApproved() {
        assertThat(ChallengeApprovals.approvedStudents(List.of(
                movement(deletedNode, 1, "APPROVED", false),
                movement(deletedNode, 2, "APPROVED", true)), newNode)).isEmpty();
    }

    @Test
    @DisplayName("una reversión anula el intento aprobado")
    void aReversalCancelsTheApproval() {
        assertThat(ChallengeApprovals.approvedStudents(List.of(
                movement(deletedNode, 1, "APPROVED", false),
                movement(deletedNode, 2, XpMovementEntity.STATUS_REVERSED, false)), newNode)).isEmpty();
    }

    private XpMovementEntity movement(UUID nodeId, int revision, String status, boolean pendingRedo) {
        return XpMovementEntity.builder().eventId(UUID.randomUUID()).studentId(student).nodeId(nodeId)
                .attemptId(attempt).resultRevision(revision).status(status).pendingRedo(pendingRedo).build();
    }
}
