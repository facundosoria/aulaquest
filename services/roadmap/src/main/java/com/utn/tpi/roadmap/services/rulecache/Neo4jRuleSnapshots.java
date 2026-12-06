package com.utn.tpi.roadmap.services.rulecache;

import com.utn.tpi.roadmap.graph.read.GraphReadSwitch;
import com.utn.tpi.roadmap.graph.read.Neo4jStructure;
import com.utn.tpi.roadmap.graph.read.Neo4jStructureLoader;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Reads a fresh projected rule snapshot once per roadmap and readonly
 * transaction.
 */
@Component
@RequiredArgsConstructor
public class Neo4jRuleSnapshots {

    /** Pending-copy and availability guard shared with the graph reader. */
    private final GraphReadSwitch readSwitch;
    /** Consistent Neo4j read transaction. */
    private final Neo4jStructureLoader projected;
    /**
     * Resolves ownership only; it does not load Postgres rules on the graph
     * path.
     */
    private final RoadmapRulesLoader ownership;

    /**
     * Returns no snapshot when the existing Postgres path must remain
     * authoritative.
     * @param ownerId node or section whose rules are needed
     * @return projected rules, or empty for the existing Postgres reader
     */
    public Optional<RoadmapRules> rulesOwning(UUID ownerId) {
        if (!TransactionSynchronizationManager.isCurrentTransactionReadOnly()
                || !TransactionSynchronizationManager.isSynchronizationActive()) {
            return Optional.empty();
        }
        TransactionRules state = transactionRules();
        Optional<UUID> roadmapId = state.owners.computeIfAbsent(ownerId,
                id -> Optional.ofNullable(ownership.roadmapOf(id)));
        if (roadmapId.isEmpty()) {
            return Optional.empty();
        }
        Optional<RoadmapRules> rules = state.snapshots.computeIfAbsent(roadmapId.get(), id -> {
            Optional<RoadmapRules> loaded = read(id);
            loaded.ifPresent(snapshot -> snapshot.ownerIds().forEach(owner ->
                    state.owners.put(owner, Optional.of(snapshot.roadmapId()))));
            return loaded;
        });
        return rules.filter(snapshot -> snapshot.knownNodeIds().contains(ownerId)
                || snapshot.knownSectionIds().contains(ownerId));
    }

    private Optional<RoadmapRules> read(UUID roadmapId) {
        return readSwitch.fromNeo4j(roadmapId, () -> {
            Neo4jStructure structure = projected.load(roadmapId)
                    .orElseThrow(() -> new IllegalStateException("Projected roadmap is missing: " + roadmapId));
            if (!roadmapId.equals(structure.roadmap().id())) {
                throw new IllegalStateException("Projected roadmap identity does not match the requested one");
            }
            return Neo4jRulesMapper.from(structure);
        });
    }

    private TransactionRules transactionRules() {
        for (TransactionSynchronization synchronization : TransactionSynchronizationManager.getSynchronizations()) {
            if (synchronization instanceof TransactionRules state && state.source.equals(this)) {
                return state;
            }
        }
        // Synchronizations are transaction-scoped and suspended for
        // REQUIRES_NEW. No ThreadLocal
        // survives completion, and a later request must check the projection
        // guard again.
        TransactionRules state = new TransactionRules(this);
        TransactionSynchronizationManager.registerSynchronization(state);
        return state;
    }

    /**
     * One immutable view (including failed reads) for a transaction, never a
     * cross-request cache.
     */
    private static final class TransactionRules implements TransactionSynchronization {
        /** Reader instance owning this synchronization. */
        private final Neo4jRuleSnapshots source;
        /** Ownership lookups already resolved in this transaction. */
        private final Map<UUID, Optional<UUID>> owners = new HashMap<>();
        /** One successful or rejected projection per roadmap. */
        private final Map<UUID, Optional<RoadmapRules>> snapshots = new HashMap<>();

        private TransactionRules(Neo4jRuleSnapshots reader) {
            this.source = reader;
        }
    }
}
