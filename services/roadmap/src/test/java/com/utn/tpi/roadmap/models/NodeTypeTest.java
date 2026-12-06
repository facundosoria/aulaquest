package com.utn.tpi.roadmap.models;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tipos de nodo con el inicio y el fin de HU-64 (T-64.1): qué es inicio o fin,
 * qué es desafío y qué acepta ícono de desafío.
 */
@DisplayName("NodeType")
class NodeTypeTest {

    @Nested
    @DisplayName("isBoundary")
    class IsBoundary {

        @ParameterizedTest(name = "{0} es inicio o fin")
        @EnumSource(value = NodeType.class, names = {"START", "END"})
        void isTrueForStartAndEnd(NodeType type) {
            assertThat(type.isBoundary()).isTrue();
        }

        @ParameterizedTest(name = "{0} no es inicio ni fin")
        @EnumSource(value = NodeType.class, names = {"START", "END"}, mode = EnumSource.Mode.EXCLUDE)
        void isFalseForEveryOtherType(NodeType type) {
            assertThat(type.isBoundary()).isFalse();
        }
    }

    @Nested
    @DisplayName("inicio y fin frente al resto del catálogo")
    class BoundaryAgainstTheCatalog {

        @ParameterizedTest(name = "{0} no es un desafío")
        @EnumSource(value = NodeType.class, names = {"START", "END"})
        void isNotAChallenge(NodeType type) {
            assertThat(type.isChallenge()).isFalse();
        }

        @ParameterizedTest(name = "{0} no lleva ícono de desafío")
        @EnumSource(value = NodeType.class, names = {"START", "END"})
        void doesNotAcceptAChallengeIcon(NodeType type) {
            assertThat(type.acceptsIcon()).isFalse();
        }

        @ParameterizedTest(name = "{0} sigue siendo desafío")
        @EnumSource(value = NodeType.class, names = {"THEORETICAL_CHALLENGE", "PRACTICAL_CHALLENGE"})
        void keepsTheChallengesAsTheyWere(NodeType type) {
            assertThat(type.isChallenge()).isTrue();
            assertThat(type.acceptsIcon()).isTrue();
        }
    }
}
