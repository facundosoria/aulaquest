package com.utn.tpi.roadmap.repositories;

import com.utn.tpi.roadmap.entities.NodeAttemptStartedEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** Attempts started per node and student. */
public interface NodeAttemptStartedRepository extends JpaRepository<NodeAttemptStartedEntity, UUID> {

    /**
     * Whether the student already started an attempt on the node.
     * @param nodeId node
     * @param studentId student
     * @return true if recorded
     */
    boolean existsByNodeIdAndStudentId(UUID nodeId, UUID studentId);

    /**
     * Nodes, among the given ones, where any student started an attempt.
     * @param nodeIds nodes to check
     * @return node ids, without repeats
     */
    @Query("SELECT DISTINCT a.nodeId FROM NodeAttemptStartedEntity a WHERE a.nodeId IN :nodeIds")
    List<UUID> findNodeIdsByNodeIdIn(@Param("nodeIds") Collection<UUID> nodeIds);
}
