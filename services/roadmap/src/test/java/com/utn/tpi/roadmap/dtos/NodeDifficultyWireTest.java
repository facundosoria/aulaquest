package com.utn.tpi.roadmap.dtos;

import com.utn.tpi.roadmap.dtos.GraphDtos.NodeResponse;
import com.utn.tpi.roadmap.models.DifficultyKey;
import com.utn.tpi.roadmap.models.Node;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.models.PrerequisiteMode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * La respuesta de un nodo conserva la representación histórica del enum para las
 * dificultades base, así un consumidor vigente puede reabrir y volver a guardar el
 * nodo sin perder el valor. Las claves custom viajan con su identificador opaco.
 */
class NodeDifficultyWireTest {

    @Test
    @DisplayName("un nodo histórico MEDIUM vuelve a viajar como MEDIUM")
    void aLegacyMediumNodeRoundTripsAsMedium() {
        assertThat(wireOf("medium")).isEqualTo("MEDIUM");
        assertThat(DifficultyKey.normalize("MEDIUM")).isEqualTo("medium");
    }

    @Test
    @DisplayName("las dificultades base vuelven a su nombre histórico")
    void baseDifficultiesUseTheirLegacyNames() {
        assertThat(wireOf("easy")).isEqualTo("BASIC");
        assertThat(wireOf("hard")).isEqualTo("ADVANCED");
    }

    @Test
    @DisplayName("una clave custom viaja tal cual la publica PAR-01")
    void aCustomKeyKeepsItsOpaqueIdentifier() {
        assertThat(wireOf("very_hard")).isEqualTo("very_hard");
        assertThat(DifficultyKey.normalize("very_hard")).isEqualTo("very_hard");
    }

    @Test
    @DisplayName("un nodo sin dificultad sigue sin dificultad en el wire")
    void aNodeWithoutDifficultyKeepsNull() {
        assertThat(wireOf(null)).isNull();
    }

    private static String wireOf(String storedDifficulty) {
        Node node = Node.builder()
                .id(UUID.randomUUID())
                .type(NodeType.CONTENT)
                .name("Lectura")
                .sortOrder(1)
                .prerequisiteMode(PrerequisiteMode.AND)
                .difficulty(storedDifficulty)
                .build();
        return NodeResponse.from(node, List.of()).data().difficulty();
    }
}
