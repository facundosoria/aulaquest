package com.utn.tpi.roadmap.rules;

import com.utn.tpi.roadmap.models.PrerequisiteMode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static com.utn.tpi.roadmap.rules.RuleGroup.and;
import static com.utn.tpi.roadmap.rules.RuleGroup.leaf;
import static com.utn.tpi.roadmap.rules.RuleGroup.or;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** HU-59, T-59.1: el árbol de reglas como estructura de dominio. */
class RuleGroupTest {

    private final UUID a = UUID.randomUUID();

    private final UUID b = UUID.randomUUID();

    private final UUID c = UUID.randomUUID();

    @Test
    @DisplayName("un grupo sin operador explícito es AND, como los nodos de hoy")
    void defaultsToAnd() {
        RuleGroup group = new RuleGroup(null, null, List.of(leaf(a)));

        assertEquals(PrerequisiteMode.AND, group.op());
    }

    @Test
    @DisplayName("los operandos se copian: cambiar la lista original no cambia el grupo")
    void copiesOperands() {
        List<RuleNode> source = new ArrayList<>(List.of(leaf(a)));
        RuleGroup group = new RuleGroup(PrerequisiteMode.AND, null, source);

        source.add(leaf(b));

        assertEquals(1, group.operands().size());
    }

    @Test
    @DisplayName("la lista de operandos del grupo no se puede modificar desde afuera")
    void operandsAreImmutable() {
        RuleGroup group = and(leaf(a));

        assertThrows(UnsupportedOperationException.class, () -> group.operands().add(leaf(b)));
    }

    @Test
    @DisplayName("un grupo sin lista de operandos no es válido")
    void nullOperandsAreRejected() {
        assertThrows(NullPointerException.class, () -> new RuleGroup(PrerequisiteMode.AND, null, null));
    }

    @Test
    @DisplayName("un operando nulo se rechaza al crear el grupo")
    void nullOperandIsRejected() {
        List<RuleNode> operands = new ArrayList<>();
        operands.add(null);

        assertThrows(NullPointerException.class, () -> new RuleGroup(PrerequisiteMode.OR, null, operands));
    }

    @Test
    @DisplayName("una hoja exige un elemento")
    void leafRequiresElement() {
        assertThrows(NullPointerException.class, () -> new RuleLeaf(null));
    }

    @Test
    @DisplayName("las hojas de A y (B o C) son A, B y C, en orden")
    void leavesOfNestedRule() {
        RuleGroup rule = and(leaf(a), or(leaf(b), leaf(c)));

        assertEquals(List.of(a, b, c), List.copyOf(rule.leaves()));
    }

    @Test
    @DisplayName("una hoja repetida en distintos grupos cuenta una sola vez")
    void leavesAreDeduplicated() {
        RuleGroup rule = and(leaf(a), or(leaf(a), leaf(b)));

        assertEquals(Set.of(a, b), rule.leaves());
    }

    @Test
    @DisplayName("la hoja se devuelve a sí misma como única hoja")
    void leafLeaves() {
        assertEquals(Set.of(a), leaf(a).leaves());
    }

    @Test
    @DisplayName("un grupo sin operandos no tiene hojas")
    void emptyGroupHasNoLeaves() {
        assertTrue(and().leaves().isEmpty());
    }

    @Test
    @DisplayName("la profundidad cuenta solo los grupos: hoja 0, grupo plano 1, A y (B o C) 2")
    void depth() {
        assertEquals(0, leaf(a).depth());
        assertEquals(1, and().depth());
        assertEquals(1, and(leaf(a), leaf(b)).depth());
        assertEquals(2, and(leaf(a), or(leaf(b), leaf(c))).depth());
        assertEquals(3, and(or(and(leaf(a)))).depth());
    }

    @Test
    @DisplayName("la profundidad la marca la rama más honda")
    void depthTakesDeepestBranch() {
        RuleGroup rule = and(leaf(a), or(leaf(b)), or(and(leaf(c))));

        assertEquals(3, rule.depth());
    }

    @Test
    @DisplayName("sin operandos ni XP el grupo está vacío")
    void emptyWithoutOperandsNorXp() {
        assertTrue(and().isEmpty());
        assertTrue(new RuleGroup(PrerequisiteMode.OR, null, List.of()).isEmpty());
    }

    @Test
    @DisplayName("con solo XP mínimo el grupo no está vacío")
    void notEmptyWithOnlyXp() {
        assertFalse(and().withMinXp(100L).isEmpty());
    }

    @Test
    @DisplayName("con operandos el grupo no está vacío")
    void notEmptyWithOperands() {
        assertFalse(or(leaf(a)).isEmpty());
    }

    @Test
    @DisplayName("withMinXp devuelve otro grupo y no toca el original")
    void withMinXpReturnsCopy() {
        RuleGroup original = or(leaf(a), leaf(b));

        RuleGroup withXp = original.withMinXp(500L);

        assertNull(original.minXp());
        assertEquals(500L, withXp.minXp());
        assertEquals(original.op(), withXp.op());
        assertEquals(original.operands(), withXp.operands());
    }

    @Test
    @DisplayName("withMinXp(null) quita el mínimo")
    void withMinXpNullClears() {
        assertNull(and(leaf(a)).withMinXp(10L).withMinXp(null).minXp());
    }

    @Test
    @DisplayName("ofLegacy convierte el modo y la lista plana en un grupo de un nivel")
    void ofLegacyBuildsSingleGroup() {
        RuleGroup group = RuleGroup.ofLegacy(PrerequisiteMode.OR, List.of(a, b, c));

        assertEquals(PrerequisiteMode.OR, group.op());
        assertNull(group.minXp());
        assertEquals(1, group.depth());
        assertEquals(List.of(leaf(a), leaf(b), leaf(c)), group.operands());
    }

    @Test
    @DisplayName("ofLegacy sin modo toma AND")
    void ofLegacyNullModeIsAnd() {
        assertEquals(PrerequisiteMode.AND, RuleGroup.ofLegacy(null, List.of(a)).op());
    }

    @Test
    @DisplayName("ofLegacy descarta prerrequisitos repetidos y conserva el orden")
    void ofLegacyDeduplicates() {
        RuleGroup group = RuleGroup.ofLegacy(PrerequisiteMode.AND, List.of(a, b, a, c, b));

        assertEquals(List.of(leaf(a), leaf(b), leaf(c)), group.operands());
    }

    @Test
    @DisplayName("ofLegacy sin prerrequisitos da un grupo vacío")
    void ofLegacyWithoutPrerequisitesIsEmpty() {
        assertTrue(RuleGroup.ofLegacy(PrerequisiteMode.AND, List.of()).isEmpty());
    }

    @Test
    @DisplayName("requiresXp es falso cuando ningún grupo del árbol tiene XP mínimo")
    void requiresXpIsFalseWithoutAMinimum() {
        assertFalse(and(leaf(a), or(leaf(b), leaf(c))).requiresXp());
    }

    @Test
    @DisplayName("requiresXp ve el XP mínimo de la raíz, incluso de 0")
    void requiresXpSeesTheRootMinimum() {
        assertTrue(and(leaf(a)).withMinXp(500L).requiresXp());
        assertTrue(and(leaf(a)).withMinXp(0L).requiresXp());
    }

    @Test
    @DisplayName("requiresXp ve el XP mínimo de un grupo anidado a cualquier profundidad")
    void requiresXpSeesANestedMinimum() {
        assertTrue(and(leaf(a), or(leaf(b), and(leaf(c)).withMinXp(10L))).requiresXp());
    }

    @Test
    @DisplayName("podar hojas conserva el XP mínimo del grupo y de los hijos")
    void pruningKeepsTheMinimum() {
        RuleGroup rule = and(leaf(a), or(leaf(b), leaf(c)).withMinXp(10L)).withMinXp(500L);

        RuleGroup pruned = rule.prune(id -> !id.equals(b));

        assertEquals(500L, pruned.minXp());
        assertEquals(or(leaf(c)).withMinXp(10L), pruned.operands().get(1));
    }

    @Test
    @DisplayName("podar todas las hojas de una regla con XP mínimo deja una regla que solo exige XP")
    void pruningEveryLeafLeavesAnXpOnlyRule() {
        RuleGroup pruned = and(leaf(a)).withMinXp(500L).prune(id -> false);

        assertTrue(pruned.operands().isEmpty());
        assertEquals(500L, pruned.minXp());
        assertFalse(pruned.isEmpty());
    }

    @Test
    @DisplayName("la hoja heredada no informa tipo de elemento")
    void legacyLeafHasNoElementType() {
        assertNull(new RuleLeaf(a).elementType());
    }

    @Test
    @DisplayName("la hoja conserva el tipo de elemento informado")
    void leafKeepsElementType() {
        assertEquals(RuleElementType.NODE, new RuleLeaf(a, RuleElementType.NODE).elementType());
    }

    @Test
    @DisplayName("una hoja con tipo sigue exigiendo un elemento")
    void typedLeafRequiresElement() {
        assertThrows(NullPointerException.class, () -> new RuleLeaf(null, RuleElementType.SECTION));
    }

    @Test
    @DisplayName("el tipo de elemento distingue dos hojas del mismo id")
    void elementTypeTakesPartInEquality() {
        assertEquals(new RuleLeaf(a, RuleElementType.NODE), new RuleLeaf(a, RuleElementType.NODE));
        assertNotEquals(new RuleLeaf(a, RuleElementType.NODE), new RuleLeaf(a, RuleElementType.SECTION));
    }

    @Test
    @DisplayName("ofLegacy con tipo marca todas sus hojas")
    void ofLegacyWithElementTypeMarksEveryLeaf() {
        RuleGroup group = RuleGroup.ofLegacy(PrerequisiteMode.OR, List.of(a, b), RuleElementType.SECTION);

        assertEquals(List.of(new RuleLeaf(a, RuleElementType.SECTION),
                new RuleLeaf(b, RuleElementType.SECTION)), group.operands());
    }

    @Test
    @DisplayName("ofLegacy sin tipo mantiene las hojas heredadas")
    void ofLegacyWithoutElementTypeKeepsLegacyLeaves() {
        RuleGroup group = RuleGroup.ofLegacy(PrerequisiteMode.AND, List.of(a));

        assertEquals(List.of(new RuleLeaf(a)), group.operands());
        assertNull(((RuleLeaf) group.operands().get(0)).elementType());
    }

    @Test
    @DisplayName("dos grupos con lo mismo son iguales")
    void valueEquality() {
        assertEquals(and(leaf(a), or(leaf(b))), and(leaf(a), or(leaf(b))));
        assertEquals(and(leaf(a)).hashCode(), and(leaf(a)).hashCode());
    }
}
