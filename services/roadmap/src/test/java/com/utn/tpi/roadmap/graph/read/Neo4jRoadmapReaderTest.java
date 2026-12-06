package com.utn.tpi.roadmap.graph.read;

import com.utn.tpi.roadmap.dtos.GraphDtos.RoadmapResponse;
import com.utn.tpi.roadmap.graph.model.GraphNode;
import com.utn.tpi.roadmap.graph.model.GraphSection;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.models.PrerequisiteMode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/**
 * T-18.6: el orden de los nodos de una unidad no depende de cómo los devuelva
 * Neo4j. El inicio va primero y el fin último, como en Postgres.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("Roadmap leído de Neo4j")
class Neo4jRoadmapReaderTest {

    @Mock
    private Neo4jStructureLoader loader;

    @Test
    void putsTheStartFirstAndTheEndLastEvenIfNeo4jReturnsThemInAnotherOrder() {
        UUID roadmapId = UUID.randomUUID();
        GraphSection section = section();
        GraphNode end = node(NodeType.END, "Felicitaciones", 0);
        GraphNode content = node(NodeType.CONTENT, "Variables", 10);
        GraphNode start = node(NodeType.START, "Bienvenidos", 0);
        Neo4jStructure structure = new Neo4jStructure(
                new Neo4jStructure.RoadmapData(roadmapId, UUID.randomUUID(), false, List.of()),
                List.of(section),
                Map.of(section.getId(), List.of(end, content, start)),
                Map.of(),
                List.of(),
                Map.of());
        when(loader.load(roadmapId)).thenReturn(Optional.of(structure));

        RoadmapResponse response = new Neo4jRoadmapReader(loader).roadmap(roadmapId);

        assertThat(response.sections().get(0).nodes()).extracting(node -> node.data().type())
                .containsExactly(NodeType.START, NodeType.CONTENT, NodeType.END);
    }

    private static GraphSection section() {
        GraphSection section = new GraphSection();
        section.setId(UUID.randomUUID());
        section.setName("Fundamentos");
        section.setSortOrder(1);
        section.setPrerequisiteMode(PrerequisiteMode.AND);
        return section;
    }

    private static GraphNode node(NodeType type, String name, int sortOrder) {
        GraphNode node = new GraphNode();
        node.setId(UUID.randomUUID());
        node.setType(type);
        node.setName(name);
        node.setSortOrder(sortOrder);
        return node;
    }
}
