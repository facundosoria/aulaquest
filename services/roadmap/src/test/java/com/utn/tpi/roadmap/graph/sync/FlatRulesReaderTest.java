package com.utn.tpi.roadmap.graph.sync;

import com.utn.tpi.roadmap.entities.NodePrerequisiteEntity;
import com.utn.tpi.roadmap.entities.SectionPrerequisiteEntity;
import com.utn.tpi.roadmap.graph.sync.RoadmapSnapshot.FlatRules;
import com.utn.tpi.roadmap.repositories.NodePrerequisiteRepository;
import com.utn.tpi.roadmap.repositories.SectionPrerequisiteRepository;
import com.utn.tpi.roadmap.rules.RuleGroup;
import com.utn.tpi.roadmap.rules.RuleOwnerType;
import com.utn.tpi.roadmap.rules.RuleTreeStore;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * T-18.6: la forma plana de las reglas de un roadmap sale en lote (una
 * consulta por tipo de dato) y deja la lista cruda separada de las aristas.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("FlatRulesReader")
class FlatRulesReaderTest {

    @Mock
    private RuleTreeStore ruleStore;

    @Mock
    private NodePrerequisiteRepository nodePrerequisites;

    @Mock
    private SectionPrerequisiteRepository sectionPrerequisites;

    @InjectMocks
    private FlatRulesReader reader;

    private final UUID variables = UUID.randomUUID();

    private final UUID loops = UUID.randomUUID();

    private final UUID removed = UUID.randomUUID();

    private static NodePrerequisiteEntity nodeEdge(UUID nodeId, UUID requiredId) {
        NodePrerequisiteEntity edge = new NodePrerequisiteEntity();
        edge.setNodeId(nodeId);
        edge.setPrerequisiteNodeId(requiredId);
        ReflectionTestUtils.setField(edge, "id", UUID.randomUUID());
        ReflectionTestUtils.setField(edge, "createdAt", Instant.now());
        return edge;
    }

    private static SectionPrerequisiteEntity sectionEdge(UUID sectionId, UUID requiredId) {
        SectionPrerequisiteEntity edge = new SectionPrerequisiteEntity();
        edge.setSectionId(sectionId);
        edge.setPrerequisiteSectionId(requiredId);
        ReflectionTestUtils.setField(edge, "id", UUID.randomUUID());
        ReflectionTestUtils.setField(edge, "createdAt", Instant.now());
        return edge;
    }

    @Nested
    @DisplayName("nodos")
    class Nodes {

        @Test
        void keepsTheRawListAndLinksOnlyTheActiveRequirement() {
            NodePrerequisiteEntity toVariables = nodeEdge(loops, variables);
            NodePrerequisiteEntity toRemoved = nodeEdge(loops, removed);
            when(nodePrerequisites.findByNodeIdIn(anyCollection())).thenReturn(List.of(toVariables, toRemoved));

            FlatRules flat = reader.ofNodes(List.of(variables, loops)).get(loops);

            assertThat(flat.requirementIds()).containsExactly(variables, removed);
            assertThat(flat.edges()).singleElement().satisfies(edge -> {
                assertThat(edge.id()).isEqualTo(toVariables.getId());
                assertThat(edge.targetId()).isEqualTo(variables);
                assertThat(edge.createdAt()).isEqualTo(toVariables.getCreatedAt());
            });
        }

        @Test
        void marksOnlyTheNodesThatHaveAStoredTree() {
            when(ruleStore.findAll(anyCollection(), eq(RuleOwnerType.NODE)))
                    .thenReturn(Map.of(loops, RuleGroup.and(RuleGroup.leaf(variables))));

            Map<UUID, FlatRules> flat = reader.ofNodes(List.of(variables, loops));

            assertThat(flat.get(loops).storedRule()).isTrue();
            assertThat(flat.get(variables).storedRule()).isFalse();
        }

        @Test
        void aNodeWithoutEdgesHasAnEmptyFlatForm() {
            FlatRules flat = reader.ofNodes(List.of(variables)).get(variables);

            assertThat(flat.requirementIds()).isEmpty();
            assertThat(flat.edges()).isEmpty();
        }

        @Test
        void readsEverythingInOneQueryPerKindOfData() {
            reader.ofNodes(List.of(variables, loops, UUID.randomUUID()));

            verify(ruleStore, times(1)).findAll(anyCollection(), eq(RuleOwnerType.NODE));
            verify(nodePrerequisites, times(1)).findByNodeIdIn(anyCollection());
        }

        @Test
        void withoutNodesDoesNotQuery() {
            assertThat(reader.ofNodes(List.of())).isEmpty();

            verifyNoInteractions(ruleStore, nodePrerequisites);
        }
    }

    @Nested
    @DisplayName("unidades")
    class Sections {

        private final UUID basics = UUID.randomUUID();

        private final UUID structures = UUID.randomUUID();

        @Test
        void linksAUnitToTheActiveUnitItRequires() {
            SectionPrerequisiteEntity toBasics = sectionEdge(structures, basics);
            when(sectionPrerequisites.findBySectionIdIn(anyCollection()))
                    .thenReturn(List.of(toBasics, sectionEdge(structures, removed)));

            FlatRules flat = reader.ofSections(List.of(basics, structures)).get(structures);

            assertThat(flat.requirementIds()).containsExactly(basics, removed);
            assertThat(flat.edges()).singleElement()
                    .satisfies(edge -> assertThat(edge.id()).isEqualTo(toBasics.getId()));
        }

        @Test
        void marksAUnitWithAStoredTree() {
            when(ruleStore.findAll(anyCollection(), eq(RuleOwnerType.SECTION)))
                    .thenReturn(Map.of(structures, RuleGroup.and().withMinXp(100L)));

            assertThat(reader.ofSections(List.of(structures)).get(structures).storedRule()).isTrue();
        }

        @Test
        void withoutUnitsDoesNotQuery() {
            assertThat(reader.ofSections(List.of())).isEmpty();

            verifyNoInteractions(ruleStore, sectionPrerequisites);
        }
    }
}
