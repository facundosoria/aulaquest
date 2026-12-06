package com.utn.tpi.roadmap.services.rulecache;

import com.utn.tpi.roadmap.models.PrerequisiteMode;
import com.utn.tpi.roadmap.rules.RuleGroup;
import com.utn.tpi.roadmap.rules.RuleOwnerType;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Lecturas cacheadas (T-18.4): responden desde la foto lo que la foto
 * conoce, y le dejan a la base el resto.
 */
@ExtendWith(MockitoExtension.class)
class CachedRuleReadsTest {

    /** Fotos por roadmap, simuladas. */
    @Mock
    private RoadmapRuleCache cache;

    /** Lecturas contra la base, simuladas. */
    @Mock
    private DirectRuleReads direct;

    /** Lecturas probadas. */
    @InjectMocks
    private CachedRuleReads reads;

    /** Nodo con árbol guardado. */
    private final UUID treeNode = UUID.randomUUID();

    /** Nodo con lista plana. */
    private final UUID flatNode = UUID.randomUUID();

    /** Nodo dado de baja. */
    private final UUID removedNode = UUID.randomUUID();

    /** Unidad vigente y visible. */
    private final UUID unit = UUID.randomUUID();

    /** Árbol del primer nodo. */
    private final RuleGroup tree = RuleGroup.and(RuleGroup.leaf(flatNode));

    /** Foto del roadmap. */
    private final RoadmapRules rules = new RoadmapRules(UUID.randomUUID(),
            Map.of(treeNode, new OwnerRules(tree, PrerequisiteMode.AND, List.of()),
                    flatNode, new OwnerRules(null, PrerequisiteMode.OR, List.of(treeNode))),
            Map.of(unit, new OwnerRules(null, PrerequisiteMode.OR, List.of())),
            Set.of(treeNode, flatNode, removedNode), Set.of(unit), Set.of(unit));

    @Nested
    class FromThePhoto {

        @Test
        void readsAStoredTree() {
            when(cache.rulesOwning(treeNode)).thenReturn(Optional.of(rules));

            assertThat(reads.tree(treeNode, RuleOwnerType.NODE)).contains(tree);
            verify(direct, never()).tree(any(), any());
        }

        @Test
        void aKnownNodeWithoutTreeIsAnAnswerNotAMiss() {
            when(cache.rulesOwning(flatNode)).thenReturn(Optional.of(rules));

            assertThat(reads.tree(flatNode, RuleOwnerType.NODE)).isEmpty();
            verify(direct, never()).tree(any(), any());
        }

        @Test
        void readsModeAndRequirementsOfANode() {
            when(cache.rulesOwning(flatNode)).thenReturn(Optional.of(rules));

            assertThat(reads.nodeMode(flatNode)).isEqualTo(PrerequisiteMode.OR);
            assertThat(reads.nodeRequirements(flatNode)).containsExactly(treeNode);
            verify(direct, never()).nodeMode(any());
        }

        @Test
        void readsModeRequirementsAndWeightOfAUnit() {
            when(cache.rulesOwning(unit)).thenReturn(Optional.of(rules));

            assertThat(reads.sectionMode(unit)).isEqualTo(PrerequisiteMode.OR);
            assertThat(reads.sectionRequirements(unit)).isEmpty();
            assertThat(reads.countsAsRequirement(unit)).isTrue();
            verify(direct, never()).countsAsRequirement(any());
        }

        @Test
        void aUnitIsNotReadAsANode() {
            when(cache.rulesOwning(unit)).thenReturn(Optional.of(rules));
            when(direct.tree(unit, RuleOwnerType.NODE)).thenReturn(Optional.empty());

            assertThat(reads.tree(unit, RuleOwnerType.NODE)).isEmpty();
            verify(direct).tree(unit, RuleOwnerType.NODE);
        }

        @Test
        void filtersTheRemovedLeaves() {
            when(cache.rulesOwning(treeNode)).thenReturn(Optional.of(rules));

            assertThat(reads.activeNodes(List.of(treeNode, removedNode))).containsExactly(treeNode);
            verify(direct, never()).activeNodes(any());
        }
    }

    @Nested
    class FromTheDatabase {

        @Test
        void whenTheCacheDoesNotApply() {
            UUID nodeId = UUID.randomUUID();
            when(cache.rulesOwning(nodeId)).thenReturn(Optional.empty());
            when(direct.tree(nodeId, RuleOwnerType.NODE)).thenReturn(Optional.of(tree));
            when(direct.nodeMode(nodeId)).thenReturn(PrerequisiteMode.AND);

            assertThat(reads.tree(nodeId, RuleOwnerType.NODE)).contains(tree);
            assertThat(reads.nodeMode(nodeId)).isEqualTo(PrerequisiteMode.AND);
        }

        @Test
        void whenTheNodeWasRemoved() {
            when(cache.rulesOwning(removedNode)).thenReturn(Optional.of(rules));
            when(direct.nodeRequirements(removedNode)).thenReturn(List.of(flatNode));

            assertThat(reads.nodeRequirements(removedNode)).containsExactly(flatNode);
        }

        @Test
        void whenALeafIsNotOfTheRoadmap() {
            UUID foreign = UUID.randomUUID();
            List<UUID> leaves = List.of(treeNode, foreign);
            when(cache.rulesOwning(treeNode)).thenReturn(Optional.of(rules));
            when(direct.activeNodes(leaves)).thenReturn(Set.of(treeNode));

            assertThat(reads.activeNodes(leaves)).containsExactly(treeNode);
        }

        @Test
        void whenTheTreeHasNoLeaves() {
            when(direct.activeNodes(List.of())).thenReturn(Set.of());

            assertThat(reads.activeNodes(List.of())).isEmpty();
        }

        @Test
        void whenTheUnitIsNotOfTheRoadmap() {
            UUID other = UUID.randomUUID();
            when(cache.rulesOwning(other)).thenReturn(Optional.of(rules));
            when(direct.countsAsRequirement(other)).thenReturn(true);
            when(direct.sectionMode(other)).thenReturn(PrerequisiteMode.AND);

            assertThat(reads.countsAsRequirement(other)).isTrue();
            assertThat(reads.sectionMode(other)).isEqualTo(PrerequisiteMode.AND);
        }
    }
}
