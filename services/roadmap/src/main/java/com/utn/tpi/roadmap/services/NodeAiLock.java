package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.NodeAttemptStartedRepository;
import com.utn.tpi.roadmap.repositories.XpMovementRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Once a student has started an attempt on a node, its AI settings freeze.
 * Started: approved by the motor gate (maybe still open) or already closed.
 * The closed signal keeps nodes locked before the gate recorded starts.
 */
@Component
@RequiredArgsConstructor
public class NodeAiLock {

    /** Error code of the 409 answered when the settings are frozen. */
    public static final String LOCKED = "node.ai-locked";

    /** Closed attempts, approved or not. */
    private final XpMovementRepository movements;

    /** Approved nodes. */
    private final CompletedNodeRepository completedNodes;

    /** Attempts the motor gate approved, open or not. */
    private final NodeAttemptStartedRepository startedAttempts;

    /**
     * Nodes with at least one started or closed attempt.
     * @param nodeIds nodes to check
     * @return the locked ones
     */
    public Set<UUID> lockedAmong(Collection<UUID> nodeIds) {
        if (nodeIds.isEmpty()) {
            return Set.of();
        }
        Set<UUID> locked = new HashSet<>(startedAttempts.findNodeIdsByNodeIdIn(nodeIds));
        locked.addAll(movements.findNodeIdsByNodeIdIn(nodeIds));
        locked.addAll(completedNodes.findNodeIdsByNodeIdIn(nodeIds));
        return locked;
    }

    /**
     * Whether the node has a started or closed attempt.
     * @param nodeId node to check
     * @return true if its AI settings are frozen
     */
    public boolean isLocked(UUID nodeId) {
        return !lockedAmong(Set.of(nodeId)).isEmpty();
    }

    /**
     * Rejects an AI edit on a locked node.
     * @param nodeId node being edited
     * @throws ApiException 409 {@code node.ai-locked}
     */
    public void requireUnlocked(UUID nodeId) {
        if (isLocked(nodeId)) {
            throw new ApiException(HttpStatus.CONFLICT, LOCKED, nodeId);
        }
    }
}
