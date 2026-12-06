package com.utn.tpi.roadmap.layout;

import com.utn.tpi.roadmap.dtos.GraphDtos.NodeResponse;
import com.utn.tpi.roadmap.dtos.GraphDtos.RoadmapResponse;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionPrerequisites;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionResponse;
import com.utn.tpi.roadmap.dtos.RelationDtos.RelationElement;
import com.utn.tpi.roadmap.dtos.RelationDtos.RelationResponse;
import com.utn.tpi.roadmap.dtos.RuleDto;
import com.utn.tpi.roadmap.graph.model.RelationType;
import com.utn.tpi.roadmap.layout.LayoutDocument.Edge;
import com.utn.tpi.roadmap.rules.RuleElementType;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class LayoutGraphIndexTest {
    @Test
    void includesNestedMixedRulesAndExcludesUnknownElements() {
        UUID sectionId = UUID.randomUUID();
        UUID sourceId = UUID.randomUUID();
        UUID targetId = UUID.randomUUID();
        RuleDto leaf = new RuleDto(null, null, null, sourceId, RuleElementType.NODE);
        RuleDto tree = new RuleDto(null, null, List.of(leaf), null, null);
        NodeResponse source = mock(NodeResponse.class);
        NodeResponse target = mock(NodeResponse.class);
        when(source.id()).thenReturn(sourceId);
        when(target.id()).thenReturn(targetId);
        SectionResponse section = mock(SectionResponse.class);
        when(section.id()).thenReturn(sectionId);
        when(section.nodes()).thenReturn(List.of(source, target));
        when(section.subsections()).thenReturn(List.of());
        when(section.rules()).thenReturn(new SectionPrerequisites(null, List.of(), tree));
        RoadmapResponse roadmap = mock(RoadmapResponse.class);
        when(roadmap.sections()).thenReturn(List.of(section));

        LayoutGraphIndex index = LayoutGraphIndex.of(roadmap, List.of());
        Edge valid = new Edge("REQUIRES:" + sourceId + "->" + sectionId + ":node->section", "REQUIRES",
                "node", sourceId, "section", sectionId, null, null, null, null, null, null, null);
        Edge invalid = new Edge(valid.key(), "REQUIRES", "node", targetId, "section", sectionId,
                null, null, null, null, null, null, null);
        assertTrue(index.containsRegion(sectionId));
        assertTrue(index.containsEdge(valid));
        assertFalse(index.containsEdge(invalid));
        assertFalse(index.containsRegion(UUID.randomUUID()));
    }

    @Test
    void collectsTypedRelationsForNodesAndSections() {
        UUID sectionA = UUID.randomUUID();
        UUID sectionB = UUID.randomUUID();
        UUID nodeA = UUID.randomUUID();
        UUID nodeB = UUID.randomUUID();
        UUID unknown = UUID.randomUUID();

        NodeResponse nA = mock(NodeResponse.class);
        NodeResponse nB = mock(NodeResponse.class);
        when(nA.id()).thenReturn(nodeA);
        when(nB.id()).thenReturn(nodeB);

        SectionResponse sA = mock(SectionResponse.class);
        SectionResponse sB = mock(SectionResponse.class);
        when(sA.id()).thenReturn(sectionA);
        when(sB.id()).thenReturn(sectionB);
        when(sA.nodes()).thenReturn(List.of(nA));
        when(sB.nodes()).thenReturn(List.of(nB));
        when(sA.subsections()).thenReturn(List.of());
        when(sB.subsections()).thenReturn(List.of());
        when(sA.rules()).thenReturn(new SectionPrerequisites(null, List.of(), null));
        when(sB.rules()).thenReturn(new SectionPrerequisites(null, List.of(), null));

        RoadmapResponse roadmap = mock(RoadmapResponse.class);
        when(roadmap.sections()).thenReturn(List.of(sA, sB));

        UUID nodeRelId = UUID.randomUUID();
        UUID sectionRelId = UUID.randomUUID();
        UUID unknownRelId = UUID.randomUUID();

        RelationResponse nodeRel = new RelationResponse(nodeRelId, RelationElement.NODE, nodeA, nodeB,
                RelationType.RECOMMENDS, "Recomienda", true, false);
        RelationResponse sectionRel = new RelationResponse(sectionRelId, RelationElement.SECTION, sectionA, sectionB,
                RelationType.RELATED_TO, "Relacionada", true, false);
        RelationResponse unknownRel = new RelationResponse(unknownRelId, RelationElement.NODE, nodeA, unknown,
                RelationType.RECOMMENDS, "Invalida", true, false);

        LayoutGraphIndex index = LayoutGraphIndex.of(roadmap, List.of(nodeRel, sectionRel, unknownRel));

        Edge validNodeEdge = new Edge(LayoutKeys.relation("RECOMMENDS", nodeRelId), "RECOMMENDS",
                "node", nodeA, "node", nodeB, nodeRelId, null, null, null, null, null, null);
        Edge validSectionEdge = new Edge(LayoutKeys.relation("RELATED_TO", sectionRelId), "RELATED_TO",
                "section", sectionA, "section", sectionB, sectionRelId, null, null, null, null, null, null);
        Edge invalidEdge = new Edge(LayoutKeys.relation("RECOMMENDS", unknownRelId), "RECOMMENDS",
                "node", nodeA, "node", unknown, unknownRelId, null, null, null, null, null, null);

        assertTrue(index.containsEdge(validNodeEdge));
        assertTrue(index.containsEdge(validSectionEdge));
        assertFalse(index.containsEdge(invalidEdge));
    }

    @Test
    void hasElementReportsTrueForActiveElementsAndFalseForUnknown() {
        UUID sectionId = UUID.randomUUID();
        UUID nodeId = UUID.randomUUID();
        NodeResponse node = mock(NodeResponse.class);
        when(node.id()).thenReturn(nodeId);
        SectionResponse section = mock(SectionResponse.class);
        when(section.id()).thenReturn(sectionId);
        when(section.nodes()).thenReturn(List.of(node));
        when(section.subsections()).thenReturn(List.of());
        when(section.rules()).thenReturn(new SectionPrerequisites(null, List.of(), null));
        RoadmapResponse roadmap = mock(RoadmapResponse.class);
        when(roadmap.sections()).thenReturn(List.of(section));

        LayoutGraphIndex index = LayoutGraphIndex.of(roadmap, List.of());
        assertTrue(index.hasElement("node", nodeId));
        assertTrue(index.hasElement("section", sectionId));
        assertFalse(index.hasElement("node", UUID.randomUUID()));
        assertFalse(index.hasElement("section", UUID.randomUUID()));
    }
}
