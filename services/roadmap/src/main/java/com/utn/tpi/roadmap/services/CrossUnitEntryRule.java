package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.rules.RuleElementType;
import com.utn.tpi.roadmap.rules.RuleGroup;
import com.utn.tpi.roadmap.rules.RuleLeaf;
import com.utn.tpi.roadmap.rules.RuleOwnerType;
import com.utn.tpi.roadmap.services.rulecache.RuleReads;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Shared rule for the one-node cross-unit entry exception. */
@Component
@RequiredArgsConstructor
public class CrossUnitEntryRule {

    /** Repository used to compare the sections that own both nodes. */
    private final NodeRepository nodes;

    /** Structure reads used to walk each node's owning section to its root. */
    private final RuleReads ruleReads;

    /**
     * Finds the sole active node leaf when the current node's rule has exactly the
     * exception shape and the leaf belongs to a different root unit. This decision
     * uses the current form of the rule; it does not record how the student entered
     * the node, so changing the rule can change the exception retroactively.
     * @param nodeId node whose current rule is inspected
     * @return the required node id if the exception applies
     */
    @Transactional(readOnly = true)
    public Optional<UUID> soleCrossUnitNodeLeaf(UUID nodeId) {
        RuleGroup tree = ruleReads.tree(nodeId, RuleOwnerType.NODE)
                .orElseGet(() -> RuleGroup.ofLegacy(ruleReads.nodeMode(nodeId), ruleReads.nodeRequirements(nodeId),
                        RuleElementType.NODE));
        if (tree.minXp() != null || tree.operands().size() != 1
                || !(tree.operands().getFirst() instanceof RuleLeaf leaf)
                || leaf.effectiveElementType(RuleElementType.NODE) != RuleElementType.NODE) {
            return Optional.empty();
        }
        UUID requiredNodeId = leaf.elementId();
        if (!ruleReads.activeNodes(List.of(requiredNodeId)).contains(requiredNodeId)) {
            return Optional.empty();
        }
        Map<UUID, NodeEntity> nodesById = new HashMap<>();
        nodes.findAllById(List.of(nodeId, requiredNodeId)).forEach(node -> nodesById.put(node.getId(), node));
        NodeEntity node = nodesById.get(nodeId);
        NodeEntity required = nodesById.get(requiredNodeId);
        if (node == null || required == null
                || rootUnitOf(required.getSection().getId()).equals(rootUnitOf(node.getSection().getId()))) {
            return Optional.empty();
        }
        return Optional.of(requiredNodeId);
    }

    private UUID rootUnitOf(UUID sectionId) {
        UUID current = sectionId;
        while (true) {
            Optional<UUID> parent = ruleReads.parentOf(current);
            if (parent.isEmpty()) {
                return current;
            }
            current = parent.get();
        }
    }
}
