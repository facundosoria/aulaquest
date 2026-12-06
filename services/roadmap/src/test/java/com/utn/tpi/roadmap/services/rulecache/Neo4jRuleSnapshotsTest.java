package com.utn.tpi.roadmap.services.rulecache;

import com.utn.tpi.roadmap.graph.model.GraphNode;
import com.utn.tpi.roadmap.graph.model.GraphSection;
import com.utn.tpi.roadmap.graph.read.GraphReadSwitch;
import com.utn.tpi.roadmap.graph.resilience.GraphResilienceProperties;
import com.utn.tpi.roadmap.graph.read.Neo4jStructure;
import com.utn.tpi.roadmap.graph.read.Neo4jStructureLoader;
import com.utn.tpi.roadmap.graph.resilience.GraphAvailability;
import com.utn.tpi.roadmap.graph.sync.GraphSyncMarks;
import com.utn.tpi.roadmap.graph.sync.GraphSyncMarks.PendingMark;
import com.utn.tpi.roadmap.graph.sync.Neo4jGraphCounter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** B4: only a fresh, guarded projection is reused within one readonly transaction. */
@ExtendWith(MockitoExtension.class)
class Neo4jRuleSnapshotsTest {
    @Mock
    private GraphSyncMarks marks;
    @Mock
    private Neo4jGraphCounter counter;
    @Mock
    private Neo4jStructureLoader projected;
    @Mock
    private RoadmapRulesLoader ownership;
    @Mock
    private GraphAvailability availability;

    private final UUID roadmap = UUID.randomUUID();
    private final UUID owner = UUID.randomUUID();
    private final UUID section = UUID.randomUUID();

    @BeforeEach
    void beginReadonlyTransaction() {
        TransactionSynchronizationManager.initSynchronization();
        TransactionSynchronizationManager.setCurrentTransactionReadOnly(true);
    }

    @AfterEach
    void endTransaction() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
        TransactionSynchronizationManager.setCurrentTransactionReadOnly(false);
    }

    @Test
    void aWriteTransactionNeverUsesProjectedRules() {
        TransactionSynchronizationManager.setCurrentTransactionReadOnly(false);
        assertThat(reader(true).rulesOwning(owner)).isEmpty();
        verifyNoInteractions(ownership, marks, counter, projected);
    }

    @Test
    void noTransactionCannotLeaveAThreadScopedSnapshotBehind() {
        endTransaction();
        assertThat(reader(true).rulesOwning(owner)).isEmpty();
        verifyNoInteractions(ownership, marks, counter, projected);
    }

    @Test
    void reusesOneSnapshotForDifferentOwnersInTheSameRoadmap() {
        available(structure());
        Neo4jRuleSnapshots reader = reader(true);
        RoadmapRules first = reader.rulesOwning(owner).orElseThrow();
        assertThat(reader.rulesOwning(section)).containsSame(first);
        verify(projected).load(roadmap);
        verify(ownership).roadmapOf(owner);
        verify(ownership, times(0)).roadmapOf(section);
    }

    @Test
    void aLaterTransactionChecksAndLoadsTheProjectionAgain() {
        available(structure());
        Neo4jRuleSnapshots reader = reader(true);
        assertThat(reader.rulesOwning(owner)).isPresent();
        endTransaction();
        beginReadonlyTransaction();
        assertThat(reader.rulesOwning(owner)).isPresent();
        verify(projected, times(2)).load(roadmap);
        verify(counter, times(2)).isActive(roadmap);
    }

    @Test
    void aRejectedReadDoesNotPoisonTheNextTransactionAfterRecovery() {
        when(ownership.roadmapOf(owner)).thenReturn(roadmap);
        when(counter.isActive(roadmap)).thenReturn(true);
        when(projected.load(roadmap)).thenThrow(new IllegalStateException("temporary outage"))
                .thenReturn(Optional.of(structure()));
        Neo4jRuleSnapshots reader = reader(true);
        assertThat(reader.rulesOwning(owner)).isEmpty();
        assertThat(reader.rulesOwning(owner)).isEmpty();
        endTransaction();
        beginReadonlyTransaction();
        assertThat(reader.rulesOwning(owner)).isPresent();
        verify(projected, times(2)).load(roadmap);
    }

    @Test
    void separateReadersNeverShareATransactionSnapshotAccidentally() {
        available(structure());
        assertThat(reader(true).rulesOwning(owner)).isPresent();
        assertThat(reader(true).rulesOwning(owner)).isPresent();
        verify(projected, times(2)).load(roadmap);
    }

    @Test
    void pendingCopyNeverReadsTheProjection() {
        when(ownership.roadmapOf(owner)).thenReturn(roadmap);
        when(marks.of(roadmap)).thenReturn(Optional.of(new PendingMark(roadmap, Instant.now(), 0, 1)));
        assertThat(reader(true).rulesOwning(owner)).isEmpty();
        verifyNoInteractions(counter, projected);
    }

    @Test
    void anEditCommittedDuringTheReadRejectsTheSnapshot() {
        available(structure());
        when(marks.of(roadmap)).thenReturn(Optional.empty(),
                Optional.of(new PendingMark(roadmap, Instant.now(), 0, 1)));
        assertThat(reader(true).rulesOwning(owner)).isEmpty();
    }

    @Test
    void unavailableProjectionIsAttemptedOnlyOnceInTheTransaction() {
        when(ownership.roadmapOf(owner)).thenReturn(roadmap);
        when(counter.isActive(roadmap)).thenReturn(true);
        when(projected.load(roadmap)).thenThrow(new IllegalStateException("driver unavailable"));
        Neo4jRuleSnapshots reader = reader(true);
        assertThat(reader.rulesOwning(owner)).isEmpty();
        assertThat(reader.rulesOwning(owner)).isEmpty();
        verify(projected).load(roadmap);
    }

    @Test
    void anAbsentRoadmapCannotProduceAnEmptyPermissiveRuleSet() {
        when(ownership.roadmapOf(owner)).thenReturn(roadmap);
        when(counter.isActive(roadmap)).thenReturn(true);
        assertThat(reader(true).rulesOwning(owner)).isEmpty();
        verify(projected).load(roadmap);
    }

    @Test
    void wrongProjectedIdentityFallsBackInsteadOfCrossingRoadmaps() {
        Neo4jStructure expected = structure();
        Neo4jStructure wrong = new Neo4jStructure(new Neo4jStructure.RoadmapData(UUID.randomUUID(),
                UUID.randomUUID(), false, List.of()), expected.sections(), expected.nodesBySection(),
                Map.of(), List.of(), Map.of());
        available(wrong);
        assertThat(reader(true).rulesOwning(owner)).isEmpty();
    }

    @Test
    void missingStoredTreeIsAReadFailureNotAnUnrestrictedRule() {
        Neo4jStructure graph = structure();
        graph.nodesBySection().get(section).get(0).setStoredRule(true);
        available(graph);
        assertThat(reader(true).rulesOwning(owner)).isEmpty();
    }

    @Test
    void anOwnerMissingFromTheProjectionIsLeftToThePostgresReader() {
        Neo4jStructure graph = structure();
        Neo4jStructure missing = new Neo4jStructure(graph.roadmap(), graph.sections(), Map.of(),
                Map.of(), List.of(), Map.of());
        available(missing);
        assertThat(reader(true).rulesOwning(owner)).isEmpty();
    }

    private Neo4jRuleSnapshots reader(boolean enabled) {
        lenient().when(availability.allowRequest()).thenReturn(enabled);
        GraphReadSwitch readSwitch = new GraphReadSwitch(marks, counter, availability,
                new GraphResilienceProperties(3, java.time.Duration.ofSeconds(30), 1,
                        java.time.Duration.ofSeconds(1)));
        return new Neo4jRuleSnapshots(readSwitch, projected, ownership);
    }

    private void available(Neo4jStructure graph) {
        when(ownership.roadmapOf(owner)).thenReturn(roadmap);
        when(counter.isActive(roadmap)).thenReturn(true);
        when(projected.load(roadmap)).thenReturn(Optional.of(graph));
    }

    private Neo4jStructure structure() {
        GraphSection unit = new GraphSection();
        unit.setGateRulesVersion(1);
        unit.setId(section);
        GraphNode node = new GraphNode();
        node.setGateRulesVersion(1);
        node.setId(owner);
        return new Neo4jStructure(new Neo4jStructure.RoadmapData(roadmap, UUID.randomUUID(), false, List.of()),
                List.of(unit), Map.of(section, List.of(node)), Map.of(), List.of(), Map.of());
    }
}
