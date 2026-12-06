package com.utn.tpi.roadmap.rules;

import com.utn.tpi.roadmap.models.PrerequisiteMode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.UUID;

import static com.utn.tpi.roadmap.rules.RuleGroup.and;
import static com.utn.tpi.roadmap.rules.RuleGroup.leaf;
import static com.utn.tpi.roadmap.rules.RuleGroup.or;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Quitar de una regla las hojas que ya no rigen, por ejemplo las de una sección dada de baja. */
class RuleGroupPruneTest {

    private final UUID a = UUID.randomUUID();

    private final UUID b = UUID.randomUUID();

    private final UUID c = UUID.randomUUID();

    private final UUID d = UUID.randomUUID();

    @Test
    @DisplayName("si todas las hojas siguen vigentes la regla queda igual")
    void keepsEverythingWhenAllLeavesAreAlive() {
        RuleGroup rule = and(leaf(a), or(leaf(b), leaf(c)));

        assertEquals(rule, rule.prune(id -> true));
    }

    @Test
    @DisplayName("se quita la hoja caída y se conservan las demás")
    void dropsTheDeadLeaf() {
        RuleGroup rule = and(leaf(a), leaf(b), leaf(c));

        assertEquals(and(leaf(a), leaf(c)), rule.prune(id -> !id.equals(b)));
    }

    @Test
    @DisplayName("el operador y el XP mínimo del grupo se conservan")
    void keepsOperatorAndMinXp() {
        RuleGroup rule = or(leaf(a), leaf(b)).withMinXp(300L);

        RuleGroup pruned = rule.prune(id -> id.equals(a));

        assertEquals(PrerequisiteMode.OR, pruned.op());
        assertEquals(300L, pruned.minXp());
        assertEquals(Set.of(a), pruned.leaves());
    }

    @Test
    @DisplayName("un grupo hijo que se queda sin hojas se descarta")
    void dropsAChildGroupThatEmptiesOut() {
        RuleGroup rule = and(leaf(a), or(leaf(b), leaf(c)));

        assertEquals(and(leaf(a)), rule.prune(id -> id.equals(a)));
    }

    @Test
    @DisplayName("un grupo hijo con XP mínimo se queda aunque pierda todas sus hojas")
    void keepsAChildGroupThatStillAsksForXp() {
        RuleGroup child = or(leaf(b)).withMinXp(100L);
        RuleGroup rule = and(leaf(a), child);

        RuleGroup pruned = rule.prune(id -> id.equals(a));

        assertEquals(2, pruned.operands().size());
        assertEquals(or().withMinXp(100L), pruned.operands().get(1));
    }

    @Test
    @DisplayName("si caen todas las hojas la raíz queda vacía y por lo tanto se cumple")
    void rootEndsUpEmptyWhenEverythingFalls() {
        RuleGroup rule = and(leaf(a), or(leaf(b), leaf(c)));

        assertTrue(rule.prune(id -> false).isEmpty());
    }

    @Test
    @DisplayName("se poda en todos los niveles")
    void prunesAtEveryLevel() {
        RuleGroup rule = and(or(and(leaf(a), leaf(d)), leaf(b)), leaf(c));

        RuleGroup pruned = rule.prune(id -> !id.equals(a) && !id.equals(b));

        assertEquals(and(or(and(leaf(d))), leaf(c)), pruned);
    }

    @Test
    @DisplayName("podar no modifica la regla original")
    void doesNotMutateTheOriginal() {
        RuleGroup rule = and(leaf(a), leaf(b));

        rule.prune(id -> id.equals(a));

        assertEquals(and(leaf(a), leaf(b)), rule);
    }
}
