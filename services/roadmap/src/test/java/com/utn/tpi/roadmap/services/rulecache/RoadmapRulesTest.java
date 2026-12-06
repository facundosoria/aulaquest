package com.utn.tpi.roadmap.services.rulecache;

import com.utn.tpi.roadmap.models.PrerequisiteMode;
import com.utn.tpi.roadmap.rules.RuleGroup;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Foto de las reglas de un roadmap (T-18.4): responde lo que sabe y deja
 * vacío lo que no, para que se lea de la base.
 */
class RoadmapRulesTest {

    /** Nodo vigente sin árbol. */
    private final UUID variables = UUID.randomUUID();

    /** Nodo vigente con árbol. */
    private final UUID loops = UUID.randomUUID();

    /** Nodo dado de baja. */
    private final UUID removedNode = UUID.randomUUID();

    /** Unidad vigente y visible. */
    private final UUID basics = UUID.randomUUID();

    /** Unidad vigente y oculta. */
    private final UUID hiddenUnit = UUID.randomUUID();

    /** Unidad dada de baja. */
    private final UUID removedUnit = UUID.randomUUID();

    /** Árbol de Bucles: pide Variables. */
    private final RuleGroup loopsTree = RuleGroup.and(RuleGroup.leaf(variables));

    /** Foto del roadmap. */
    private final RoadmapRules rules = new RoadmapRules(UUID.randomUUID(),
            Map.of(variables, new OwnerRules(null, PrerequisiteMode.AND, List.of()),
                    loops, new OwnerRules(loopsTree, PrerequisiteMode.OR, List.of(variables))),
            Map.of(basics, new OwnerRules(null, PrerequisiteMode.AND, List.of()),
                    hiddenUnit, new OwnerRules(null, PrerequisiteMode.AND, List.of())),
            Set.of(variables, loops, removedNode),
            Set.of(basics, hiddenUnit, removedUnit),
            Set.of(basics));

    @Nested
    class Owners {

        @Test
        void answersTheRulesOfAnActiveNode() {
            OwnerRules owner = rules.node(loops).orElseThrow();

            assertThat(owner.tree()).contains(loopsTree);
            assertThat(owner.mode()).isEqualTo(PrerequisiteMode.OR);
            assertThat(owner.requirements()).containsExactly(variables);
        }

        @Test
        void tellsANodeWithoutTreeApart() {
            assertThat(rules.node(variables).orElseThrow().tree()).isEmpty();
        }

        @Test
        void doesNotKnowARemovedNode() {
            assertThat(rules.node(removedNode)).isEmpty();
        }

        @Test
        void doesNotKnowANodeOfAnotherRoadmap() {
            assertThat(rules.node(UUID.randomUUID())).isEmpty();
        }

        @Test
        void answersTheRulesOfAnActiveUnit() {
            assertThat(rules.section(basics)).isPresent();
            assertThat(rules.section(removedUnit)).isEmpty();
        }
    }

    @Nested
    class ActiveLeaves {

        @Test
        void keepsOnlyTheActiveNodes() {
            assertThat(rules.activeAmong(List.of(variables, removedNode))).contains(Set.of(variables));
        }

        @Test
        void doesNotAnswerWhenALeafIsUnknown() {
            assertThat(rules.activeAmong(List.of(variables, UUID.randomUUID()))).isEmpty();
        }

        @Test
        void answersAnEmptyTree() {
            assertThat(rules.activeAmong(List.of())).contains(Set.of());
        }
    }

    @Nested
    class UnitRequirements {

        @Test
        void aVisibleActiveUnitCounts() {
            assertThat(rules.countsAsRequirement(basics)).contains(true);
        }

        @Test
        void aHiddenUnitDoesNotCount() {
            assertThat(rules.countsAsRequirement(hiddenUnit)).contains(false);
        }

        @Test
        void aRemovedUnitDoesNotCount() {
            assertThat(rules.countsAsRequirement(removedUnit)).contains(false);
        }

        @Test
        void anUnknownUnitIsLeftToTheDatabase() {
            assertThat(rules.countsAsRequirement(UUID.randomUUID())).isEmpty();
        }
    }

    @Nested
    class Copies {

        @Test
        void listsEveryOwnerItKnowsForTheIndex() {
            assertThat(rules.ownerIds()).containsExactlyInAnyOrder(variables, loops, removedNode, basics,
                    hiddenUnit, removedUnit);
        }

        @Test
        void isNotChangedByTheListsItWasBuiltWith() {
            List<UUID> requirements = new java.util.ArrayList<>(List.of(variables));
            OwnerRules owner = new OwnerRules(null, PrerequisiteMode.AND, requirements);

            requirements.add(loops);

            assertThat(owner.requirements()).containsExactly(variables);
        }
    }
}
