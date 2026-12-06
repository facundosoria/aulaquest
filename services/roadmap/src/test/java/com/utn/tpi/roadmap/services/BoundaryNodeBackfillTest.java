package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.dtos.BoundaryNodeDtos.BackfillReport;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.UUID;

import static com.utn.tpi.roadmap.support.BoundaryNodeFixtures.node;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * T-64.3: completar el inicio y el fin recorre las unidades de los roadmaps vigentes
 * y reporta las que completó.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("BoundaryNodeBackfill")
class BoundaryNodeBackfillTest {

    @Mock
    private RoadmapRepository roadmaps;

    @Mock
    private BoundaryNodeService boundaryNodes;

    private static SectionEntity unit() {
        SectionEntity section = new SectionEntity();
        ReflectionTestUtils.setField(section, "id", UUID.randomUUID());
        return section;
    }

    private static RoadmapEntity roadmapWith(SectionEntity... units) {
        RoadmapEntity roadmap = new RoadmapEntity();
        roadmap.getSections().addAll(List.of(units));
        return roadmap;
    }

    private BoundaryNodeBackfill backfill() {
        return new BoundaryNodeBackfill(roadmaps, boundaryNodes);
    }

    @Test
    void reportsTheUnitsItCompletedAndTheNodesItCreated() {
        SectionEntity old = unit();
        SectionEntity halfDone = unit();
        SectionEntity complete = unit();
        when(roadmaps.findAll()).thenReturn(List.of(roadmapWith(old, halfDone), roadmapWith(complete)));
        when(boundaryNodes.addTo(old)).thenReturn(List.of(node(NodeType.START, 0), node(NodeType.END, 0)));
        when(boundaryNodes.addTo(halfDone)).thenReturn(List.of(node(NodeType.END, 0)));
        when(boundaryNodes.addTo(complete)).thenReturn(List.of());

        BackfillReport report = backfill().backfill();

        assertThat(report.checkedUnits()).isEqualTo(3);
        assertThat(report.completedUnits()).containsExactly(old.getId(), halfDone.getId());
        assertThat(report.createdNodes()).isEqualTo(3);
    }

    @Test
    void withoutUnitsReportsNothing() {
        when(roadmaps.findAll()).thenReturn(List.of(roadmapWith()));

        BackfillReport report = backfill().backfill();

        assertThat(report.checkedUnits()).isZero();
        assertThat(report.completedUnits()).isEmpty();
        assertThat(report.createdNodes()).isZero();
    }

    @Test
    void theReportCannotBeChangedAfterwards() {
        when(roadmaps.findAll()).thenReturn(List.of(roadmapWith(unit())));
        when(boundaryNodes.addTo(any())).thenReturn(List.of(new NodeEntity()));

        BackfillReport report = backfill().backfill();

        assertThatThrownBy(() -> report.completedUnits().add(UUID.randomUUID()))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
