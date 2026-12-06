package com.utn.tpi.roadmap.rules;

import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.models.PrerequisiteMode;
import com.utn.tpi.roadmap.parameters.DynamicParameterCache;
import com.utn.tpi.roadmap.parameters.ParameterCatalog;
import com.utn.tpi.roadmap.parameters.ParameterDiagnostics;
import com.fasterxml.jackson.databind.node.IntNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import java.util.List;
import java.util.UUID;

import static com.utn.tpi.roadmap.rules.RuleGroup.and;
import static com.utn.tpi.roadmap.rules.RuleGroup.leaf;
import static com.utn.tpi.roadmap.rules.RuleGroup.or;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** HU-58 y HU-59, T-58.2 y T-59.1: lo que se rechaza al guardar una regla por su forma. */
class RuleTreeValidatorTest {

    private static final int DEFAULT_DEPTH = 5;

    private static final String EMPTY_GROUP = "error.rule.empty-group";

    private static final String NEGATIVE_XP = "error.rule.min-xp-negative";

    private static final String DUPLICATE = "error.rule.duplicate-operand";

    private static final String TOO_DEEP = "error.rule.too-deep";

    private final DynamicParameterCache parameters = new DynamicParameterCache(new ParameterCatalog(),
            org.mockito.Mockito.mock(ParameterDiagnostics.class));

    private final RuleTreeValidator validator = new RuleTreeValidator(new RuleProperties(DEFAULT_DEPTH), parameters);

    private final UUID a = UUID.randomUUID();

    private final UUID b = UUID.randomUUID();

    private final UUID c = UUID.randomUUID();

    /** Exige que la acción falle con 400 y esa clave de mensaje. */
    private static void assertRejected(String code, Executable action) {
        ApiException error = assertThrows(ApiException.class, action);
        assertEquals(400, error.getStatusCode().value());
        assertEquals(code, error.getDetailMessageCode());
    }

    private static RuleGroup chain(int levels, UUID element) {
        RuleGroup group = and(leaf(element));
        for (int i = 1; i < levels; i++) {
            group = i % 2 == 0 ? and(group) : or(group);
        }
        return group;
    }

    @Test
    @DisplayName("una regla plana válida se acepta")
    void acceptsFlatRule() {
        assertDoesNotThrow(() -> validator.validateShape(and(leaf(a), leaf(b))));
    }

    @Test
    void appliesDynamicDepthToTheNextWriteWithoutMutatingTheSavedTree() {
        RuleGroup saved = chain(3, a);
        assertDoesNotThrow(() -> validator.validateShape(saved));
        parameters.apply(ParameterCatalog.MAX_DEPTH, IntNode.valueOf(2), 1, true);
        assertRejected(TOO_DEEP, () -> validator.validateShape(saved));
        assertEquals(3, saved.depth());
        org.junit.jupiter.api.Assertions.assertTrue(new RuleEvaluator().isSatisfied(saved,
                new RuleContext(ignored -> true, 0L)));
        parameters.apply(ParameterCatalog.MAX_DEPTH, IntNode.valueOf(3), 2, true);
        assertDoesNotThrow(() -> validator.validateShape(saved));
    }

    @Test
    @DisplayName("A y (B o C) se acepta")
    void acceptsNestedRule() {
        assertDoesNotThrow(() -> validator.validateShape(and(leaf(a), or(leaf(b), leaf(c)))));
    }

    @Test
    @DisplayName("un grupo vacío sin XP se rechaza con 400")
    void rejectsEmptyGroup() {
        assertRejected(EMPTY_GROUP, () -> validator.validateShape(and()));
    }

    @Test
    @DisplayName("un grupo vacío anidado también se rechaza")
    void rejectsNestedEmptyGroup() {
        assertRejected(EMPTY_GROUP, () -> validator.validateShape(and(leaf(a), or())));
    }

    @Test
    @DisplayName("un grupo vacío en un nivel más hondo se rechaza")
    void rejectsDeeplyNestedEmptyGroup() {
        assertRejected(EMPTY_GROUP, () -> validator.validateShape(and(or(and(leaf(a)), or(and())))));
    }

    @Test
    @DisplayName("un grupo vacío se rechaza en los dos modos, AND y OR")
    void emptyGroupIsRejectedInBothModes() {
        for (PrerequisiteMode mode : PrerequisiteMode.values()) {
            RuleGroup empty = new RuleGroup(mode, null, List.of());

            assertRejected(EMPTY_GROUP, () -> validator.validateShape(empty));
        }
    }

    @Test
    @DisplayName("un grupo sin operandos pero con XP mínimo se acepta")
    void acceptsGroupWithOnlyMinXp() {
        assertDoesNotThrow(() -> validator.validateShape(and().withMinXp(200L)));
    }

    @Test
    @DisplayName("un XP mínimo de 0 se acepta")
    void acceptsZeroMinXp() {
        assertDoesNotThrow(() -> validator.validateShape(and(leaf(a)).withMinXp(0L)));
    }

    @Test
    @DisplayName("un XP mínimo negativo se rechaza con 400")
    void rejectsNegativeMinXp() {
        assertRejected(NEGATIVE_XP, () -> validator.validateShape(and(leaf(a)).withMinXp(-1L)));
    }

    @Test
    @DisplayName("un XP mínimo negativo en un grupo hijo también se rechaza")
    void rejectsNegativeMinXpInChild() {
        assertRejected(NEGATIVE_XP,
                () -> validator.validateShape(and(leaf(a), or(leaf(b)).withMinXp(-50L))));
    }

    @Test
    @DisplayName("repetir un elemento en el mismo grupo se rechaza con 400")
    void rejectsDuplicateOperandInGroup() {
        assertRejected(DUPLICATE, () -> validator.validateShape(and(leaf(a), leaf(a))));
    }

    @Test
    @DisplayName("un elemento repetido dentro de un grupo hijo se rechaza")
    void rejectsDuplicateInsideChild() {
        assertRejected(DUPLICATE, () -> validator.validateShape(and(leaf(a), or(leaf(b), leaf(b)))));
    }

    @Test
    @DisplayName("el mismo elemento en grupos distintos es válido: A y (A o B)")
    void acceptsSameElementInDifferentGroups() {
        assertDoesNotThrow(() -> validator.validateShape(and(leaf(a), or(leaf(a), leaf(b)))));
    }

    @Test
    @DisplayName("el tope de anidamiento por defecto se acepta")
    void acceptsDefaultMaxDepth() {
        assertDoesNotThrow(() -> validator.validateShape(chain(DEFAULT_DEPTH, a)));
    }

    @Test
    @DisplayName("pasarse del tope de anidamiento por defecto se rechaza con 400")
    void rejectsTooDeep() {
        assertRejected(TOO_DEEP, () -> validator.validateShape(chain(DEFAULT_DEPTH + 1, a)));
    }

    @Test
    @DisplayName("el tope sale de la configuración: con 2 niveles, A y (B o C) pasa y tres niveles no")
    void depthLimitComesFromConfiguration() {
        RuleTreeValidator strict = new RuleTreeValidator(new RuleProperties(2), parameters);

        assertDoesNotThrow(() -> strict.validateShape(and(leaf(a), or(leaf(b), leaf(c)))));
        assertRejected(TOO_DEEP, () -> strict.validateShape(chain(3, a)));
    }

    @Test
    @DisplayName("con tope 1 solo se aceptan reglas planas")
    void depthLimitOfOneAllowsOnlyFlatRules() {
        RuleTreeValidator flatOnly = new RuleTreeValidator(new RuleProperties(1), parameters);

        assertDoesNotThrow(() -> flatOnly.validateShape(or(leaf(a), leaf(b))));
        assertRejected(TOO_DEEP, () -> flatOnly.validateShape(and(leaf(a), or(leaf(b)))));
    }

    @Test
    @DisplayName("el mensaje de profundidad lleva el tope configurado")
    void tooDeepMessageCarriesTheConfiguredLimit() {
        RuleTreeValidator strict = new RuleTreeValidator(new RuleProperties(3), parameters);

        ApiException error = assertThrows(ApiException.class, () -> strict.validateShape(chain(4, a)));

        assertEquals(3, error.getDetailMessageArguments()[0]);
    }

    @Test
    @DisplayName("un tope de 0 o negativo no es una configuración válida")
    void rejectsAnInvalidDepthLimit() {
        assertThrows(IllegalArgumentException.class, () -> new RuleProperties(0));
        assertThrows(IllegalArgumentException.class, () -> new RuleProperties(-3));
    }
}
