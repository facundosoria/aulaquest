package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.entities.CompletedNodeEntity;
import com.utn.tpi.roadmap.entities.XpMovementEntity;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.XpMovementRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Aprobado de un desafío por alumno y roadmap, no por nodo (#471). Un nodo
 * nuevo con el desafío de otro nodo del mismo roadmap hereda sus aprobados,
 * y aprobar de nuevo no vuelve a pagar XP.
 */
@Component
@RequiredArgsConstructor
public class ChallengeApprovals {

    /** Estado de cierre aprobado del Motor. */
    private static final String STATUS_APPROVED = "APPROVED";

    /** Ledger de XP: guarda el roadmap, el desafío y el nodo de cada cierre. */
    private final XpMovementRepository movements;

    /** Aprobados por nodo. */
    private final CompletedNodeRepository completedNodes;

    /** Recalcula la disponibilidad de obligatorios (#252) tras heredar. */
    private final MandatoryAvailabilityEvents mandatoryAvailability;

    /**
     * Alumnos que aprobaron el desafío en otro nodo del roadmap.
     * @param roadmapId roadmap
     * @param challengeId desafío
     * @param nodeId nodo que se excluye
     * @return alumnos con el desafío aprobado
     */
    public Set<UUID> approvedElsewhere(UUID roadmapId, UUID challengeId, UUID nodeId) {
        return approvedStudents(movements.findByRoadmapIdAndChallengeId(roadmapId, challengeId), nodeId);
    }

    /**
     * Si el alumno aprobó el desafío en otro nodo del roadmap.
     * @param studentId alumno
     * @param roadmapId roadmap
     * @param challengeId desafío
     * @param nodeId nodo que se excluye
     * @return true si sigue aprobado en otro nodo
     */
    public boolean isApprovedElsewhere(UUID studentId, UUID roadmapId, UUID challengeId, UUID nodeId) {
        return approvedStudents(movements.findByStudentIdAndRoadmapIdAndChallengeId(
                studentId, roadmapId, challengeId), nodeId).contains(studentId);
    }

    /**
     * Hereda los aprobados del desafío; sin XP ni NODE_COMPLETED.
     * @param courseCohortId cohorte del roadmap
     * @param roadmapId roadmap
     * @param nodeId nodo que recibe los aprobados
     * @param challengeId desafío del nodo; null no hereda nada
     */
    public void inherit(UUID courseCohortId, UUID roadmapId, UUID nodeId, UUID challengeId) {
        // El alumno no completó nada nuevo: no se paga ni se publica otra vez.
        if (challengeId == null) {
            return;
        }
        complete(courseCohortId, nodeId, approvedElsewhere(roadmapId, challengeId, nodeId));
    }

    /**
     * Da el nodo por aprobado a los alumnos dados que todavía no lo tienen.
     * @param courseCohortId cohorte del roadmap
     * @param nodeId nodo
     * @param studentIds alumnos
     */
    public void complete(UUID courseCohortId, UUID nodeId, Collection<UUID> studentIds) {
        for (UUID studentId : studentIds) {
            if (completedNodes.existsByStudentIdAndNodeId(studentId, nodeId)) {
                continue;
            }
            // La fila es única por alumno y nodo: una dada de baja se revive.
            if (completedNodes.restoreDeleted(studentId, nodeId, false) == 0) {
                completedNodes.save(CompletedNodeEntity.builder().studentId(studentId).nodeId(nodeId)
                        .enteredViaCrossUnitException(false).build());
            }
            mandatoryAvailability.request(courseCohortId, studentId);
        }
    }

    /**
     * Misma regla que la rectificación: cada intento vale por su última
     * revisión, aprobada y sin rehacer pendiente; una reversión lo anula.
     * @param ledger movimientos del desafío en el roadmap
     * @param nodeId nodo cuyos movimientos no cuentan
     * @return alumnos con algún intento aprobado
     */
    static Set<UUID> approvedStudents(List<XpMovementEntity> ledger, UUID nodeId) {
        Map<UUID, XpMovementEntity> latest = new HashMap<>();
        Set<UUID> students = new HashSet<>();
        for (XpMovementEntity movement : ledger) {
            if (Objects.equals(nodeId, movement.getNodeId())) {
                continue;
            }
            if (movement.getAttemptId() == null) {
                if (isApproved(movement)) {
                    students.add(movement.getStudentId());
                }
            } else {
                latest.merge(movement.getAttemptId(), movement,
                        (a, b) -> revisionOf(b) >= revisionOf(a) ? b : a);
            }
        }
        latest.values().stream().filter(ChallengeApprovals::isApproved)
                .map(XpMovementEntity::getStudentId).forEach(students::add);
        return students;
    }

    private static boolean isApproved(XpMovementEntity movement) {
        return STATUS_APPROVED.equals(movement.getStatus()) && !movement.isPendingRedo();
    }

    private static int revisionOf(XpMovementEntity movement) {
        return movement.getResultRevision() == null ? 0 : movement.getResultRevision();
    }
}
