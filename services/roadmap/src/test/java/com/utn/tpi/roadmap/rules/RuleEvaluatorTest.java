package com.utn.tpi.roadmap.rules;

import com.utn.tpi.roadmap.models.PrerequisiteMode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static com.utn.tpi.roadmap.rules.RuleGroup.and;
import static com.utn.tpi.roadmap.rules.RuleGroup.leaf;
import static com.utn.tpi.roadmap.rules.RuleGroup.or;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** HU-59 y HU-58, T-20.1 y T-20.2: cuándo un alumno cumple una regla combinada y qué le falta. */
class RuleEvaluatorTest {

    private final RuleEvaluator evaluator = new RuleEvaluator();

    private final UUID a = UUID.randomUUID();

    private final UUID b = UUID.randomUUID();

    private final UUID c = UUID.randomUUID();

    private final UUID d = UUID.randomUUID();

    private RuleContext student(long xp, UUID... passed) {
        Set<UUID> done = Set.of(passed);
        return new RuleContext(done::contains, xp);
    }

    @Test
    @DisplayName("una hoja se cumple si el alumno superó ese elemento")
    void leafMet() {
        assertTrue(evaluator.isSatisfied(leaf(a), student(0, a)));
    }

    @Test
    @DisplayName("una hoja no se cumple y el hueco es ese elemento")
    void leafUnmet() {
        RuleResult result = evaluator.evaluate(leaf(a), student(0, b));

        assertFalse(result.satisfied());
        assertEquals(List.of(a), result.gap().missingElements());
    }

    @Test
    @DisplayName("AND exige todos los operandos")
    void andRequiresAll() {
        RuleGroup rule = and(leaf(a), leaf(b));

        assertTrue(evaluator.isSatisfied(rule, student(0, a, b)));
        assertFalse(evaluator.isSatisfied(rule, student(0, a)));
        assertFalse(evaluator.isSatisfied(rule, student(0, b)));
        assertFalse(evaluator.isSatisfied(rule, student(0)));
    }

    @Test
    @DisplayName("OR alcanza con un operando")
    void orRequiresOne() {
        RuleGroup rule = or(leaf(a), leaf(b));

        assertTrue(evaluator.isSatisfied(rule, student(0, a)));
        assertTrue(evaluator.isSatisfied(rule, student(0, b)));
        assertTrue(evaluator.isSatisfied(rule, student(0, a, b)));
        assertFalse(evaluator.isSatisfied(rule, student(0)));
    }

    @ParameterizedTest(name = "A={0}, B={1}, C={2} -> {3}")
    @CsvSource({
        "false, false, false, false",
        "true,  false, false, false",
        "false, true,  false, false",
        "false, false, true,  false",
        "false, true,  true,  false",
        "true,  true,  false, true",
        "true,  false, true,  true",
        "true,  true,  true,  true"
    })
    @DisplayName("tabla de verdad de A y (B o C)")
    void truthTableAAndBOrC(boolean doneA, boolean doneB, boolean doneC, boolean expected) {
        RuleGroup rule = and(leaf(a), or(leaf(b), leaf(c)));
        RuleContext context = new RuleContext(id -> (id.equals(a) && doneA) || (id.equals(b) && doneB)
                || (id.equals(c) && doneC), 0);

        assertEquals(expected, evaluator.isSatisfied(rule, context));
    }

    @ParameterizedTest(name = "A={0}, B={1}, C={2} -> {3}")
    @CsvSource({
        "false, false, false, false",
        "true,  false, false, true",
        "false, true,  false, false",
        "false, true,  true,  true",
        "true,  true,  true,  true",
        "false, false, true,  false"
    })
    @DisplayName("tabla de verdad de A o (B y C)")
    void truthTableAOrBAndC(boolean doneA, boolean doneB, boolean doneC, boolean expected) {
        RuleGroup rule = or(leaf(a), and(leaf(b), leaf(c)));
        RuleContext context = new RuleContext(id -> (id.equals(a) && doneA) || (id.equals(b) && doneB)
                || (id.equals(c) && doneC), 0);

        assertEquals(expected, evaluator.isSatisfied(rule, context));
    }

    @Test
    @DisplayName("escenario 1 de HU-59: 3 requiere 1 y (2 o 4), el alumno completa 1 y 4 y se desbloquea")
    void scenarioUnlocksWithOneAndFour() {
        RuleGroup rule = and(leaf(a), or(leaf(b), leaf(d)));

        assertTrue(evaluator.isSatisfied(rule, student(0, a, d)));
    }

    @Test
    @DisplayName("escenario 2 de HU-59: completa solo 1 y le falta «2 o 4»")
    void scenarioMissingTwoOrFour() {
        RuleGroup rule = and(leaf(a), or(leaf(b), leaf(d)));

        RuleResult result = evaluator.evaluate(rule, student(0, a));

        assertFalse(result.satisfied());
        RuleGap gap = result.gap();
        assertEquals(PrerequisiteMode.AND, gap.op());
        assertTrue(gap.missingElements().isEmpty());
        assertEquals(1, gap.missingGroups().size());
        RuleGap inner = gap.missingGroups().get(0);
        assertEquals(PrerequisiteMode.OR, inner.op());
        assertEquals(List.of(b, d), inner.missingElements());
    }

    @Test
    @DisplayName("en un AND el hueco trae solo lo que falta, no lo que ya cumplió")
    void gapOmitsMetOperands() {
        RuleResult result = evaluator.evaluate(and(leaf(a), leaf(b), leaf(c)), student(0, b));

        assertEquals(List.of(a, c), result.gap().missingElements());
    }

    @Test
    @DisplayName("en un OR sin cumplir el hueco trae todas las alternativas")
    void gapOfOrListsEveryAlternative() {
        RuleResult result = evaluator.evaluate(or(leaf(a), leaf(b)), student(0));

        assertEquals(PrerequisiteMode.OR, result.gap().op());
        assertEquals(List.of(a, b), result.gap().missingElements());
    }

    @Test
    @DisplayName("una regla cumplida no tiene hueco")
    void metRuleHasNoGap() {
        RuleResult result = evaluator.evaluate(and(leaf(a)), student(0, a));

        assertTrue(result.satisfied());
        assertNull(result.gap());
    }

    @Test
    @DisplayName("un grupo sin operandos ni XP se cumple, como un nodo sin aristas")
    void emptyGroupIsMet() {
        assertTrue(evaluator.isSatisfied(and(), student(0)));
        assertTrue(evaluator.isSatisfied(or(), student(0)));
    }

    @Test
    @DisplayName("un grupo solo con XP exige ese XP")
    void onlyXpGroup() {
        RuleGroup rule = and().withMinXp(500L);

        assertTrue(evaluator.isSatisfied(rule, student(500)));
        assertTrue(evaluator.isSatisfied(rule, student(900)));
        assertFalse(evaluator.isSatisfied(rule, student(499)));
    }

    @Test
    @DisplayName("el XP justo en el mínimo alcanza")
    void xpExactlyAtMinimumIsEnough() {
        RuleGroup rule = and(leaf(a)).withMinXp(500L);

        assertTrue(evaluator.isSatisfied(rule, student(500, a)));
    }

    @Test
    @DisplayName("escenario 2 de HT-20: la sección 4 pide XP ≥ 500 y se desbloquea al llegar a 500")
    void scenarioUnlocksAtFiveHundredXp() {
        RuleGroup section4 = and(leaf(b)).withMinXp(500L);

        assertFalse(evaluator.isSatisfied(section4, student(499, b)));
        assertTrue(evaluator.isSatisfied(section4, student(500, b)));
    }

    @Test
    @DisplayName("escenario 2 de HU-58: completó la 2 con 300 XP y le faltan 200 XP")
    void scenarioMissingTwoHundredXp() {
        RuleGroup rule = and(leaf(b)).withMinXp(500L);

        RuleResult result = evaluator.evaluate(rule, student(300, b));

        assertFalse(result.satisfied());
        assertEquals(200L, result.gap().missingXp());
        assertTrue(result.gap().onlyXp());
    }

    @Test
    @DisplayName("con el XP justo pero sin completar el requisito falta el requisito, no el XP")
    void enoughXpButMissingElement() {
        RuleGroup rule = and(leaf(b)).withMinXp(500L);

        RuleResult result = evaluator.evaluate(rule, student(900));

        assertFalse(result.satisfied());
        assertEquals(0L, result.gap().missingXp());
        assertEquals(List.of(b), result.gap().missingElements());
        assertFalse(result.gap().onlyXp());
    }

    @Test
    @DisplayName("sin requisito completo y sin XP el hueco trae las dos cosas")
    void missingBothElementAndXp() {
        RuleGroup rule = and(leaf(b)).withMinXp(500L);

        RuleResult result = evaluator.evaluate(rule, student(100));

        assertEquals(400L, result.gap().missingXp());
        assertEquals(List.of(b), result.gap().missingElements());
    }

    @Test
    @DisplayName("un OR con XP exige que se cumpla una alternativa y además el XP")
    void orWithMinXpNeedsBoth() {
        RuleGroup rule = or(leaf(a), leaf(b)).withMinXp(100L);

        assertTrue(evaluator.isSatisfied(rule, student(100, a)));
        assertFalse(evaluator.isSatisfied(rule, student(99, a)));
        assertFalse(evaluator.isSatisfied(rule, student(100)));
    }

    @Test
    @DisplayName("el XP mínimo de un grupo hijo se evalúa en ese grupo")
    void nestedGroupMinXp() {
        RuleGroup rule = and(leaf(a), or(leaf(b)).withMinXp(300L));

        assertTrue(evaluator.isSatisfied(rule, student(300, a, b)));
        RuleResult result = evaluator.evaluate(rule, student(100, a, b));
        assertFalse(result.satisfied());
        assertEquals(200L, result.gap().missingGroups().get(0).missingXp());
    }

    @Test
    @DisplayName("un XP mínimo de 0 siempre se cumple")
    void zeroMinXpAlwaysMet() {
        assertTrue(evaluator.isSatisfied(and(leaf(a)).withMinXp(0L), student(0, a)));
    }

    @Test
    @DisplayName("un alumno con XP negativo no cumple ningún mínimo positivo")
    void negativeXpDoesNotMeetPositiveMinimum() {
        assertFalse(evaluator.isSatisfied(and().withMinXp(1L), student(-5)));
    }

    @Test
    @DisplayName("la regla de la sección 4 del ejemplo de los profes: depende de la 2 y de la 3")
    void professorExampleSectionFour() {
        RuleGroup section4 = and(leaf(b), leaf(c));

        assertFalse(evaluator.isSatisfied(section4, student(0, b)));
        assertTrue(evaluator.isSatisfied(section4, student(0, b, c)));
    }

    @Test
    @DisplayName("la evaluación no modifica la regla")
    void evaluationDoesNotMutateRule() {
        RuleGroup rule = and(leaf(a), or(leaf(b), leaf(c)));
        RuleGroup copy = and(leaf(a), or(leaf(b), leaf(c)));

        evaluator.evaluate(rule, student(0, a));

        assertEquals(copy, rule);
    }

    @Test
    @DisplayName("un grupo anidado a tres niveles se evalúa de adentro hacia afuera")
    void threeLevelNesting() {
        RuleGroup rule = and(or(and(leaf(a), leaf(b)), leaf(c)), leaf(d));

        assertTrue(evaluator.isSatisfied(rule, student(0, a, b, d)));
        assertTrue(evaluator.isSatisfied(rule, student(0, c, d)));
        assertFalse(evaluator.isSatisfied(rule, student(0, a, d)));
        assertFalse(evaluator.isSatisfied(rule, student(0, a, b, c)));
    }

    @Test
    @DisplayName("un AND mixto exige el nodo y la sección de otras unidades")
    void mixedAndRequiresNodeAndSection() {
        RuleGroup rule = and(new RuleLeaf(a, RuleElementType.NODE), new RuleLeaf(b, RuleElementType.SECTION));
        RuleContext context = new RuleContext(id -> id.equals(a), id -> id.equals(b), 0, null);

        assertTrue(evaluator.isSatisfied(rule, context));
        assertFalse(evaluator.isSatisfied(rule, new RuleContext(id -> id.equals(a), id -> false, 0, null)));
        assertFalse(evaluator.isSatisfied(rule, new RuleContext(id -> false, id -> id.equals(b), 0, null)));
    }

    @Test
    @DisplayName("un OR mixto alcanza con el nodo o con la sección")
    void mixedOrAcceptsEitherElementType() {
        RuleGroup rule = or(new RuleLeaf(a, RuleElementType.NODE), new RuleLeaf(b, RuleElementType.SECTION));

        assertTrue(evaluator.isSatisfied(rule, new RuleContext(id -> id.equals(a), id -> false, 0, null)));
        assertTrue(evaluator.isSatisfied(rule, new RuleContext(id -> false, id -> id.equals(b), 0, null)));
        assertFalse(evaluator.isSatisfied(rule, new RuleContext(id -> false, id -> false, 0, null)));
    }

    @Test
    @DisplayName("una hoja heredada sin tipo usa el tipo del dueño")
    void legacyLeafUsesOwnerType() {
        RuleContext sectionOwner = new RuleContext(id -> false, id -> id.equals(a), 0, RuleElementType.SECTION);
        RuleContext nodeOwner = new RuleContext(id -> id.equals(a), id -> true, 0, RuleElementType.NODE);

        assertTrue(evaluator.isSatisfied(leaf(a), sectionOwner));
        assertTrue(evaluator.isSatisfied(leaf(a), nodeOwner));
        assertFalse(evaluator.isSatisfied(leaf(a),
                new RuleContext(id -> false, id -> true, 0, RuleElementType.NODE)));
    }

    @Test
    @DisplayName("una hoja con tipo explícito no depende del tipo del dueño")
    void explicitLeafTypeWinsOverOwner() {
        RuleContext context = new RuleContext(id -> false, id -> id.equals(a), 0, RuleElementType.NODE);

        assertTrue(evaluator.isSatisfied(new RuleLeaf(a, RuleElementType.SECTION), context));
        assertFalse(evaluator.isSatisfied(new RuleLeaf(a, RuleElementType.NODE), context));
    }

    @Test
    @DisplayName("el contexto exige un predicado de elementos superados")
    void contextRequiresPredicate() {
        assertThrows(NullPointerException.class, () -> new RuleContext(null, 0));
    }

    @Test
    @DisplayName("el hueco copia sus listas: no se puede modificar desde afuera")
    void gapIsImmutable() {
        RuleGap gap = evaluator.evaluate(and(leaf(a)), student(0)).gap();

        assertThrows(UnsupportedOperationException.class,
                () -> gap.missingElements().add(b));
    }
}
