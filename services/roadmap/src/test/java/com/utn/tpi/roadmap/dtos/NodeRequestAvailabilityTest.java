package com.utn.tpi.roadmap.dtos;

import com.utn.tpi.roadmap.dtos.GraphDtos.NodeRequest;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Disponibilidad inicial de un nodo: solo la intención del profesor. Que el desafío siga en
 * borrador no la cambia; lo frena {@code challenge_published}.
 */
class NodeRequestAvailabilityTest {

    @Test
    void challengeWithoutAvailableIsBornAvailable() {
        assertTrue(challengeRequest(null).availableOnCreate());
    }

    @Test
    void explicitTrueIsRespected() {
        assertTrue(challengeRequest(true).availableOnCreate());
    }

    @Test
    void explicitFalseIsRespected() {
        assertFalse(challengeRequest(false).availableOnCreate());
    }

    @Test
    void contentNodeWithoutAvailableAndWithoutMaterialIsBornUnavailable() {
        assertFalse(contentRequest(null).availableOnCreate());
    }

    @Test
    void contentNodeWithResourceUrlIsBornAvailable() {
        NodeRequest content = new NodeRequest(NodeType.CONTENT, "Lectura", 0, null, false,
                LivesPolicy.STANDARD, null, null, null, "https://example.com/guia",
                com.utn.tpi.roadmap.models.ResourceType.PDF, null, null, null, null, null, null, null,
                null, null, null, null, null, null);

        assertTrue(content.availableOnCreate());
    }

    @Test
    void explicitTrueOnAContentWithoutMaterialIsRespectedByTheDto() {
        assertTrue(contentRequest(true).availableOnCreate());
    }

    private NodeRequest contentRequest(Boolean available) {
        return new NodeRequest(NodeType.CONTENT, "Lectura", 0, null, false,
                LivesPolicy.STANDARD, null, null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, available, null);
    }

    private NodeRequest challengeRequest(Boolean available) {
        return new NodeRequest(NodeType.PRACTICAL_CHALLENGE, "Desafío", 0, UUID.randomUUID(), false,
                LivesPolicy.STANDARD, null, null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, available, null);
    }
}
