package com.utn.tpi.roadmap.graph.read;

import com.utn.tpi.roadmap.graph.model.GraphNode;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.rules.RuleElementType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * T-18.6: un nodo sin unidad en la copia de Neo4j no debe romper la lectura.
 */
class Neo4jStructureLoaderTest {

    @Test
    @DisplayName("Omite el nodo sin unidad y conserva los que sí la tienen")
    void groupBySection_omitsOrphanNode() {
        UUID sectionId = UUID.randomUUID();
        GraphNode attached = node();
        GraphNode orphan = node();

        Map<UUID, List<GraphNode>> grouped = Neo4jStructureLoader.groupBySection(
                List.of(attached, orphan), Map.of(attached.getId(), sectionId));

        assertThat(grouped).containsOnlyKeys(sectionId);
        assertThat(grouped.get(sectionId)).containsExactly(attached);
    }

    @Test
    @DisplayName("Lee el tipo explícito de la hoja y deja nulo el de las reglas heredadas")
    void elementTypeOf_readsTheStoredTypeAndKeepsLegacyNull() {
        assertThat(Neo4jStructureLoader.elementTypeOf("SECTION")).isEqualTo(RuleElementType.SECTION);
        assertThat(Neo4jStructureLoader.elementTypeOf(RuleElementType.NODE)).isEqualTo(RuleElementType.NODE);
        assertThat(Neo4jStructureLoader.elementTypeOf(null)).isNull();
    }

    @Test
    @DisplayName("La consulta de aristas lee el label opcional sin nombrarlo en forma estática")
    void linksQueryReadsTheOptionalLabelWithoutAnUnknownPropertyWarning() {
        assertThat(Neo4jStructureLoader.LINKS)
                .contains("properties(link)['label'] AS label")
                .doesNotContain("link.label");
    }

    private static GraphNode node() {
        GraphNode node = new GraphNode();
        node.setId(UUID.randomUUID());
        node.setType(NodeType.CONTENT);
        node.setName("Nodo");
        node.setSortOrder(1);
        return node;
    }
}
