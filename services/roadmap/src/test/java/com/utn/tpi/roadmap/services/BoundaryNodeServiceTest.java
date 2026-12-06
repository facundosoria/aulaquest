package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static com.utn.tpi.roadmap.support.BoundaryNodeFixtures.node;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Alta del inicio y el fin de una unidad (HU-64, T-64.1): crea los que falten.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("BoundaryNodeService")
class BoundaryNodeServiceTest {

    @Mock
    private NodeRepository nodes;

    private SectionEntity section;

    @BeforeEach
    void setUp() {
        section = new SectionEntity();
        lenient().when(nodes.save(any(NodeEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Nested
    @DisplayName("alta de una unidad")
    class Enabled {

        private BoundaryNodeService service;

        @BeforeEach
        void setUp() {
            service = new BoundaryNodeService(nodes);
        }

        @Test
        void createsTheStartAndTheEndOfANewUnit() {
            when(nodes.findBySectionOrderBySortOrderAsc(section)).thenReturn(List.of());

            List<NodeEntity> created = service.addTo(section);

            assertThat(created).extracting(NodeEntity::getType).containsExactly(NodeType.START, NodeType.END);
            assertThat(created).extracting(NodeEntity::getName)
                    .containsExactly(BoundaryNodeService.START_NAME, BoundaryNodeService.END_NAME);
        }

        @Test
        void leavesThemOutsideTheNumberedPositionsOptionalAndWithoutChallenge() {
            when(nodes.findBySectionOrderBySortOrderAsc(section)).thenReturn(List.of());

            List<NodeEntity> created = service.addTo(section);

            assertThat(created).allSatisfy(node -> {
                assertThat(node.getSection()).isSameAs(section);
                assertThat(node.getSortOrder()).isEqualTo(BoundaryNodeService.BOUNDARY_SORT_ORDER);
                assertThat(node.isMandatory()).isFalse();
                assertThat(node.getChallengeId()).isNull();
                assertThat(node.getContentId()).isNull();
                assertThat(node.getLivesPolicy()).isEqualTo(LivesPolicy.STANDARD);
                assertThat(node.isAvailable()).isTrue();
            });
        }

        @Test
        void addsThemToTheUnitSoTheResponseAlreadyShowsThem() {
            when(nodes.findBySectionOrderBySortOrderAsc(section)).thenReturn(List.of());

            service.addTo(section);

            assertThat(section.getNodes()).extracting(NodeEntity::getType)
                    .containsExactly(NodeType.START, NodeType.END);
        }

        @Test
        void doesNotDuplicateWhenTheUnitAlreadyHasBoth() {
            when(nodes.findBySectionOrderBySortOrderAsc(section)).thenReturn(List.of(
                    node(NodeType.START, 0), node(NodeType.CONTENT, 1), node(NodeType.END, 0)));

            assertThat(service.addTo(section)).isEmpty();
            verify(nodes, never()).save(any());
        }

        @Test
        void createsOnlyTheMissingEnd() {
            when(nodes.findBySectionOrderBySortOrderAsc(section)).thenReturn(List.of(
                    node(NodeType.START, 0), node(NodeType.CONTENT, 1)));

            assertThat(service.addTo(section)).extracting(NodeEntity::getType).containsExactly(NodeType.END);
        }

        @Test
        void createsOnlyTheMissingStart() {
            when(nodes.findBySectionOrderBySortOrderAsc(section)).thenReturn(List.of(node(NodeType.END, 0)));

            assertThat(service.addTo(section)).extracting(NodeEntity::getType).containsExactly(NodeType.START);
        }
    }
}
