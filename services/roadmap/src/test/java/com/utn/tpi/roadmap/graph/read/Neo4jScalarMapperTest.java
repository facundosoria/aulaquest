package com.utn.tpi.roadmap.graph.read;

import com.utn.tpi.roadmap.graph.model.GraphNode;
import com.utn.tpi.roadmap.graph.model.GraphSection;
import com.utn.tpi.roadmap.models.Biome;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.models.PrerequisiteMode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Propiedades escalares del grafo")
class Neo4jScalarMapperTest {

    @Test
    @DisplayName("Convierte las propiedades de una unidad y deja las relaciones vacías")
    void mapsSectionScalarsWithoutRelationships() {
        UUID id = UUID.randomUUID();
        UUID courseSectionId = UUID.randomUUID();
        UUID requirementId = UUID.randomUUID();
        Instant availableFrom = Instant.parse("2026-03-01T00:00:00Z");
        Map<String, Object> props = new HashMap<>();
        props.put("id", id.toString());
        props.put("name", "Módulo 1");
        props.put("sortOrder", 1L);
        props.put("courseSectionId", courseSectionId.toString());
        props.put("biome", Biome.MEADOW.name());
        props.put("visible", false);
        props.put("availableFrom", ZonedDateTime.ofInstant(availableFrom, ZoneOffset.UTC));
        props.put("prerequisiteMode", PrerequisiteMode.OR.name());
        props.put("storedRule", true);
        props.put("storedRuleJson", "{}");
        props.put("gateRulesVersion", 1L);
        props.put("requirementIds", List.of(requirementId.toString()));

        GraphSection section = Neo4jScalarMapper.section(props);

        assertThat(section.getId()).isEqualTo(id);
        assertThat(section.getName()).isEqualTo("Módulo 1");
        assertThat(section.getSortOrder()).isEqualTo(1);
        assertThat(section.getCourseSectionId()).isEqualTo(courseSectionId);
        assertThat(section.getBiome()).isEqualTo(Biome.MEADOW);
        assertThat(section.isVisible()).isFalse();
        assertThat(section.getAvailableFrom()).isEqualTo(availableFrom);
        assertThat(section.getPrerequisiteMode()).isEqualTo(PrerequisiteMode.OR);
        assertThat(section.isStoredRule()).isTrue();
        assertThat(section.getStoredRuleJson()).isEqualTo("{}");
        assertThat(section.getGateRulesVersion()).isEqualTo(1);
        assertThat(section.getRequirementIds()).containsExactly(requirementId);
        assertThat(section.getNodes()).isEmpty();
        assertThat(section.getSubsections()).isEmpty();
        assertThat(section.getUnlockedBy()).isNull();
    }

    @Test
    @DisplayName("Convierte las propiedades de un nodo y aplica los valores por defecto")
    void mapsNodeScalarsWithDefaults() {
        UUID id = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        Map<String, Object> props = new HashMap<>();
        props.put("id", id.toString());
        props.put("type", NodeType.THEORETICAL_CHALLENGE.name());
        props.put("name", "Desafío");
        props.put("sortOrder", 2L);
        props.put("mandatory", true);
        props.put("challengeId", challengeId.toString());
        props.put("usesAi", true);
        props.put("requirementIds", List.of());

        GraphNode node = Neo4jScalarMapper.node(props);

        assertThat(node.getId()).isEqualTo(id);
        assertThat(node.getType()).isEqualTo(NodeType.THEORETICAL_CHALLENGE);
        assertThat(node.getName()).isEqualTo("Desafío");
        assertThat(node.getSortOrder()).isEqualTo(2);
        assertThat(node.isMandatory()).isTrue();
        assertThat(node.getChallengeId()).isEqualTo(challengeId);
        assertThat(node.getUsesAi()).isTrue();
        assertThat(node.isAvailable()).isTrue();
        assertThat(node.getPrerequisiteMode()).isEqualTo(PrerequisiteMode.AND);
        assertThat(node.getRequirementIds()).isEmpty();
        assertThat(node.getFlatPrerequisites()).isEmpty();
        assertThat(node.getUnlockedBy()).isNull();
    }

    @Test
    @DisplayName("La lectura pide propiedades y nunca devuelve entidades con relaciones")
    void readsScalarsInsteadOfEntities() {
        assertThat(Neo4jStructureLoader.SECTION_PROPERTIES)
                .contains("properties(section) AS props")
                .doesNotContain("RETURN section");
        assertThat(Neo4jStructureLoader.NODE_PROPERTIES)
                .contains("properties(node) AS props")
                .doesNotContain("RETURN DISTINCT node");
    }
}
