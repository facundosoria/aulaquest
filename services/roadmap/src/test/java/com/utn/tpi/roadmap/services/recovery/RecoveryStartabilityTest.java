package com.utn.tpi.roadmap.services.recovery;

import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Condición única del disparador de recuperación. */
class RecoveryStartabilityTest {

    @Test
    @DisplayName("un desafío teórico o práctico iniciable dispara la recuperación")
    void isStartable_shouldBeTrue_whenChallengeIsAvailable() {
        assertTrue(RecoveryStartability.isStartable(node(NodeType.PRACTICAL_CHALLENGE, LivesPolicy.STANDARD, true)));
        assertTrue(RecoveryStartability.isStartable(node(NodeType.THEORETICAL_CHALLENGE, LivesPolicy.STANDARD, true)));
    }

    @Test
    @DisplayName("un examen, una recuperación o un nodo apagado no disparan")
    void isStartable_shouldBeFalse_whenNodeCannotSpendLives() {
        assertFalse(RecoveryStartability.isStartable(node(NodeType.EXAM, LivesPolicy.STANDARD, true)));
        assertFalse(RecoveryStartability.isStartable(node(NodeType.PRACTICAL_CHALLENGE, LivesPolicy.RECOVERY, true)));
        assertFalse(RecoveryStartability.isStartable(node(NodeType.PRACTICAL_CHALLENGE, LivesPolicy.STANDARD, false)));
    }

    @Test
    @DisplayName("un nodo sin desafío o dado de baja no dispara")
    void isStartable_shouldBeFalse_whenChallengeIsMissing() {
        NodeEntity withoutChallenge = node(NodeType.PRACTICAL_CHALLENGE, LivesPolicy.STANDARD, true);
        withoutChallenge.setChallengeId(null);
        assertFalse(RecoveryStartability.isStartable(withoutChallenge));

        NodeEntity unavailable = node(NodeType.PRACTICAL_CHALLENGE, LivesPolicy.STANDARD, true);
        unavailable.setChallengeUnavailable(true);
        assertFalse(RecoveryStartability.isStartable(unavailable));
    }

    @Test
    @DisplayName("un desafío cuyo Motor lo tiene en borrador no dispara hasta publicarse")
    void isStartable_shouldBeFalse_whenChallengeIsNotPublished() {
        NodeEntity draft = node(NodeType.PRACTICAL_CHALLENGE, LivesPolicy.STANDARD, true);
        draft.setChallengePublished(false);
        assertFalse(RecoveryStartability.isStartable(draft));

        draft.setChallengePublished(true);
        assertTrue(RecoveryStartability.isStartable(draft));
    }

    private static NodeEntity node(NodeType type, LivesPolicy policy, boolean available) {
        NodeEntity node = new NodeEntity();
        node.setType(type);
        node.setLivesPolicy(policy);
        node.setAvailable(available);
        node.setChallengeId(UUID.randomUUID());
        SectionEntity section = new SectionEntity();
        section.setRoadmap(new RoadmapEntity());
        node.setSection(section);
        return node;
    }
}
