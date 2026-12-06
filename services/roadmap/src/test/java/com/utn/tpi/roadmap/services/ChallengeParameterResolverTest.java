package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.dtos.ChallengeParameters;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.models.NodeType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * HU-41, T-41.2: parámetros efectivos del nodo con precedencia override del nodo
 * sobre la versión anclada del desafío, acotados por el tope PAR-13 de la cohorte.
 * El XP base no viaja: lo resuelve Motor con PAR-01.
 */
class ChallengeParameterResolverTest {

    private final ChallengeParameterResolver resolver = new ChallengeParameterResolver();

    @Test
    @DisplayName("el override del nodo gana a la versión anclada del desafío")
    void resolve_should_preferNodeOverrides_when_nodeHasValues() {
        NodeEntity node = node(NodeType.PRACTICAL_CHALLENGE);
        node.setAllowedRetries(1);
        node.setTimeLimitMinutes(10);

        assertEquals(new ChallengeParameters(1, 10, null, false), resolver.resolve(node));
    }

    @Test
    @DisplayName("sin override el nodo hereda el desafío: los parámetros viajan null")
    void resolve_should_inheritChallenge_when_nodeHasNoOverride() {
        NodeEntity node = node(NodeType.THEORETICAL_CHALLENGE);

        ChallengeParameters parameters = resolver.resolve(node);

        assertNull(parameters.allowedRetries());
        assertNull(parameters.timeLimitMinutes());
        assertNull(parameters.allowedItemTypes());
        assertNull(parameters.usesAi());
        assertNull(parameters.aiRoles());
        assertNull(parameters.itemsAllowed());
        assertFalse(parameters.isExam());
    }

    @Test
    @DisplayName("precedencia por campo: un override no arrastra a los demás")
    void resolve_should_applyPrecedencePerField_when_onlyOneOverrideExists() {
        NodeEntity node = node(NodeType.THEORETICAL_CHALLENGE);
        node.setAllowedRetries(0);

        ChallengeParameters parameters = resolver.resolve(node);

        assertEquals(0, parameters.allowedRetries());
        assertNull(parameters.timeLimitMinutes());
        assertNull(parameters.allowedItemTypes());
    }

    @Test
    @DisplayName("PAR-13 acota el override del nodo cuando supera el tope de la cohorte")
    void resolve_should_capNodeOverride_when_cohortCeilingIsLower() {
        NodeEntity node = node(NodeType.PRACTICAL_CHALLENGE);
        node.setAllowedRetries(10);

        ChallengeParameters parameters = resolver.resolve(node, 3);

        assertEquals(3, parameters.allowedRetries());
    }

    @Test
    @DisplayName("sin override del nodo, los reintentos viajan null aunque se conozca PAR-13")
    void resolve_should_sendNullRetries_when_thereIsNoRetriesOverride() {
        NodeEntity node = node(NodeType.PRACTICAL_CHALLENGE);

        ChallengeParameters parameters = resolver.resolve(node, 3);

        // El techo lo aplica Motor sobre la versión anclada; si viajara como valor del nodo,
        // un desafío con 1 reintento abriría con 3.
        assertNull(parameters.allowedRetries());
        assertNull(parameters.timeLimitMinutes());
    }

    @Test
    @DisplayName("sin techo PAR-13 se conserva el valor del nodo")
    void resolve_should_keepNodeRetries_when_cohortCeilingIsUnknown() {
        NodeEntity node = node(NodeType.PRACTICAL_CHALLENGE);
        node.setAllowedRetries(10);

        ChallengeParameters parameters = resolver.resolve(node, null);

        assertEquals(10, parameters.allowedRetries());
    }

    @Test
    @DisplayName("un override menor al tope PAR-13 viaja tal cual")
    void resolve_should_keepNodeRetries_when_theyAreBelowTheCohortCeiling() {
        NodeEntity node = node(NodeType.PRACTICAL_CHALLENGE);
        node.setAllowedRetries(1);

        assertEquals(1, resolver.resolve(node, 3).allowedRetries());
    }

    @Test
    @DisplayName("la marca de IA y sus asistentes del nodo viajan en custom_parameters")
    void resolve_should_sendAiOverride_when_nodeHasOwnValues() {
        NodeEntity node = node(NodeType.PRACTICAL_CHALLENGE);
        node.setUsesAi(true);
        node.setAiRoles("TUTOR,CORRECTOR");

        ChallengeParameters parameters = resolver.resolve(node);

        assertTrue(parameters.usesAi());
        assertEquals(List.of("TUTOR", "CORRECTOR"), parameters.aiRoles());
    }

    @Test
    @DisplayName("el nodo que apaga la IA viaja false, no null")
    void resolve_should_sendAiOff_when_nodeDisablesIt() {
        NodeEntity node = node(NodeType.PRACTICAL_CHALLENGE);
        node.setUsesAi(false);

        ChallengeParameters parameters = resolver.resolve(node);

        assertFalse(parameters.usesAi());
        assertNull(parameters.aiRoles());
    }

    @Test
    @DisplayName("asistentes vacíos viajan como lista vacía, distinta de heredar")
    void resolve_should_sendEmptyRoles_when_nodeExplicitlyHasNone() {
        NodeEntity node = node(NodeType.PRACTICAL_CHALLENGE);
        node.setAiRoles("");

        assertEquals(List.of(), resolver.resolve(node).aiRoles());
    }

    @Test
    @DisplayName("los efectos de ítem del nodo siguen viajando en allowed_item_types")
    void resolve_should_keepItemEffectsOverride() {
        NodeEntity node = node(NodeType.PRACTICAL_CHALLENGE);
        node.setAllowedItemEffects("ABSORB_FAILURE");

        assertEquals(List.of("ABSORB_FAILURE"), resolver.resolve(node).allowedItemTypes());
    }

    @Test
    @DisplayName("items_allowed: sin override no viaja, [] apaga y una lista no vacía habilita")
    void resolve_should_reportExplicitItemsDecision() {
        NodeEntity node = node(NodeType.PRACTICAL_CHALLENGE);
        assertNull(resolver.resolve(node).itemsAllowed());

        node.setAllowedItemEffects("");
        assertEquals(Boolean.FALSE, resolver.resolve(node).itemsAllowed());
        assertEquals(List.of(), resolver.resolve(node).allowedItemTypes());

        node.setAllowedItemEffects("ABSORB_FAILURE");
        node.setItemEffectsDecided(true);
        assertEquals(Boolean.TRUE, resolver.resolve(node).itemsAllowed());
    }

    @Test
    @DisplayName("una lista no vacía anterior al contrato de reemplazo no viaja: el Motor sigue intersectando")
    void resolve_should_notWidenWithAListSavedBeforeTheReplacementContract() {
        NodeEntity node = node(NodeType.PRACTICAL_CHALLENGE);
        node.setAllowedItemEffects("ABSORB_FAILURE");

        assertNull(resolver.resolve(node).itemsAllowed());
        assertEquals(List.of("ABSORB_FAILURE"), resolver.resolve(node).allowedItemTypes());
    }

    @Test
    @DisplayName("un examen nunca manda items_allowed=true, aunque guarde efectos")
    void resolve_should_neverEnableItemsOnAnExam() {
        NodeEntity node = node(NodeType.EXAM);
        node.setAllowedItemEffects("ABSORB_FAILURE");

        assertEquals(Boolean.FALSE, resolver.resolve(node).itemsAllowed());
    }

    @ParameterizedTest
    @EnumSource(NodeType.class)
    @DisplayName("is_exam solo es true para NodeType.EXAM, sin columna propia")
    void resolve_should_deriveExamFlag_when_nodeTypeIsKnown(NodeType type) {
        NodeEntity node = node(type);

        assertEquals(type == NodeType.EXAM, resolver.resolve(node).isExam());
    }

    @Test
    @DisplayName("exam: is_exam true y parámetros del nodo resueltos igual")
    void resolve_should_reportExam_when_nodeIsExam() {
        NodeEntity node = node(NodeType.EXAM);
        node.setAllowedRetries(2);
        node.setTimeLimitMinutes(90);

        ChallengeParameters parameters = resolver.resolve(node);

        assertTrue(parameters.isExam());
        assertEquals(2, parameters.allowedRetries());
        assertEquals(90, parameters.timeLimitMinutes());
        assertNull(parameters.allowedItemTypes());
    }

    private static NodeEntity node(NodeType type) {
        NodeEntity node = new NodeEntity();
        node.setType(type);
        return node;
    }
}
