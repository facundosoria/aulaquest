package com.utn.tpi.roadmap.repositories;

import com.utn.tpi.roadmap.entities.NodeUnlockEntity;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Desbloqueos de los estudiantes que ya se anunciaron, con su causa (T-03.3).
 */
@SuppressWarnings("PMD.CommentSize")
public interface NodeUnlockRepository extends JpaRepository<NodeUnlockEntity, UUID> {

    /**
     * Inserts one unlock row unless another transaction already recorded it.
     * @param unlock values persisted by the native insert
     * @return 1 when inserted, otherwise 0
     */
    @Modifying
    @Query(value = "INSERT INTO node_unlock (id, organization_id, student_id, node_id, origin, unlocked_by_node_id, "
            + "unlocked_by_event_id, unlocked_at) VALUES (:#{#unlock.id}, :#{#unlock.organizationId}, "
            + ":#{#unlock.studentId}, :#{#unlock.nodeId}, :#{#unlock.origin}, :#{#unlock.unlockedByNodeId}, "
            + ":#{#unlock.unlockedByEventId}, :#{#unlock.unlockedAt}) ON CONFLICT DO NOTHING",
            nativeQuery = true)
    int insertIfAbsentForOrganization(@Param("unlock") NodeUnlockInsert unlock);

    /**
     * Inserts a new unlock in the active organization.
     * @param id unlock identifier
     * @param studentId student identifier
     * @param nodeId unlocked node identifier
     * @param origin unlock origin
     * @param unlockedByNodeId prerequisite node identifier
     * @param unlockedByEventId source event identifier
     * @param unlockedAt unlock time
     * @return 1 when inserted, otherwise 0
     */
    default int insertIfAbsent(UUID id, UUID studentId, UUID nodeId, String origin, UUID unlockedByNodeId,
                               UUID unlockedByEventId, Instant unlockedAt) {
        NodeUnlockInsert unlock = new NodeUnlockInsert(id, OrganizationContext.requireCurrent(), studentId, nodeId,
                origin, unlockedByNodeId, unlockedByEventId, unlockedAt);
        return insertIfAbsentForOrganization(unlock);
    }

    /**
     * Values used by the idempotent unlock insert.
     * @param id unlock identifier
     * @param organizationId owning organization identifier
     * @param studentId student identifier
     * @param nodeId unlocked node identifier
     * @param origin unlock origin
     * @param unlockedByNodeId prerequisite node identifier
     * @param unlockedByEventId source event identifier
     * @param unlockedAt unlock time
     */
    record NodeUnlockInsert(UUID id, UUID organizationId, UUID studentId, UUID nodeId, String origin,
                            UUID unlockedByNodeId, UUID unlockedByEventId, Instant unlockedAt) {
    }

    /**
     * Indica si el estudiante ya tiene registrado el desbloqueo del nodo.
     * @param studentId estudiante
     * @param nodeId nodo
     * @return true si el desbloqueo está registrado
     */
    boolean existsByStudentIdAndNodeId(UUID studentId, UUID nodeId);

    /**
     * El desbloqueo registrado de un estudiante en un nodo, con su causa.
     * @param studentId estudiante
     * @param nodeId nodo
     * @return el desbloqueo si está registrado
     */
    Optional<NodeUnlockEntity> findByStudentIdAndNodeId(UUID studentId, UUID nodeId);
}
