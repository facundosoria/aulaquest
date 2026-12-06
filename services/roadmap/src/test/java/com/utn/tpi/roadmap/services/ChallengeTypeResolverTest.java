package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogUnavailableException;
import com.utn.tpi.roadmap.clients.motor.MotorChallengeDetail;
import com.utn.tpi.roadmap.dtos.GateDtos.ChallengeType;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.models.NodeType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** #377: la modalidad del desafío del nodo sale de su tipo, y la de un examen del Motor. */
@ExtendWith(MockitoExtension.class)
class ChallengeTypeResolverTest {

    @Mock
    private MotorCatalogClient motorCatalog;

    private ChallengeTypeResolver resolver;

    private final UUID challengeId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        resolver = new ChallengeTypeResolver(motorCatalog);
    }

    @Test
    @DisplayName("un nodo de desafío toma la modalidad de su tipo, sin consultar al Motor")
    void typeOf_should_useTheNodeType_when_nodeIsAChallenge() {
        assertEquals(ChallengeType.THEORETICAL, resolver.typeOf(node(NodeType.THEORETICAL_CHALLENGE, challengeId)));
        assertEquals(ChallengeType.PRACTICAL, resolver.typeOf(node(NodeType.PRACTICAL_CHALLENGE, challengeId)));
        verifyNoInteractions(motorCatalog);
    }

    @Test
    @DisplayName("un nodo de desafío sin vínculo igual informa la modalidad de su tipo")
    void typeOf_should_useTheNodeType_when_aChallengeNodeHasNoLink() {
        assertEquals(ChallengeType.THEORETICAL, resolver.typeOf(node(NodeType.THEORETICAL_CHALLENGE, null)));
        verifyNoInteractions(motorCatalog);
    }

    @Test
    @DisplayName("una lectura o un examen sin desafío no tienen modalidad")
    void typeOf_should_beNull_when_nodeHasNoChallenge() {
        assertNull(resolver.typeOf(node(NodeType.CONTENT, null)));
        assertNull(resolver.typeOf(node(NodeType.EXAM, null)));
        verifyNoInteractions(motorCatalog);
    }

    @Test
    @DisplayName("un examen toma la modalidad del desafío que informa el Motor")
    void typeOf_should_askTheMotor_when_nodeIsAnExam() {
        when(motorCatalog.findChallenge(challengeId)).thenReturn(Optional.of(
                new MotorChallengeDetail(challengeId, "PUBLISHED", NodeType.PRACTICAL_CHALLENGE, null)));

        assertEquals(ChallengeType.PRACTICAL, resolver.typeOf(node(NodeType.EXAM, challengeId)));
    }

    @Test
    @DisplayName("un examen cuyo desafío el Motor no conoce queda sin modalidad")
    void typeOf_should_beNull_when_theMotorDoesNotKnowTheChallenge() {
        when(motorCatalog.findChallenge(challengeId)).thenReturn(Optional.empty());

        assertNull(resolver.typeOf(node(NodeType.EXAM, challengeId)));
    }

    @Test
    @DisplayName("un examen con un desafío de tipo desconocido queda sin modalidad")
    void typeOf_should_beNull_when_theMotorReportsNoType() {
        when(motorCatalog.findChallenge(challengeId)).thenReturn(Optional.of(
                new MotorChallengeDetail(challengeId, "PUBLISHED", null, null)));

        assertNull(resolver.typeOf(node(NodeType.EXAM, challengeId)));
    }

    @Test
    @DisplayName("con el Motor caído el examen queda sin modalidad y no lanza")
    void typeOf_should_beNull_when_theMotorIsUnavailable() {
        when(motorCatalog.findChallenge(challengeId))
                .thenThrow(new MotorCatalogUnavailableException(new IllegalStateException("caído")));

        assertNull(resolver.typeOf(node(NodeType.EXAM, challengeId)));
    }

    @Test
    @DisplayName("una respuesta mal formada del Motor deja al examen sin modalidad y no lanza")
    void typeOf_should_beNull_when_theMotorAnswersSomethingUnexpected() {
        when(motorCatalog.findChallenge(challengeId))
                .thenThrow(new IllegalArgumentException("El desafío necesita id"));

        assertNull(resolver.typeOf(node(NodeType.EXAM, challengeId)));
    }

    private static NodeEntity node(NodeType type, UUID challenge) {
        NodeEntity node = new NodeEntity();
        ReflectionTestUtils.setField(node, "id", UUID.randomUUID());
        node.setType(type);
        node.setChallengeId(challenge);
        return node;
    }
}
