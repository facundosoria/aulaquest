package com.utn.tpi.roadmap.layout;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.GraphDtos.RoadmapResponse;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionPrerequisites;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionResponse;
import com.utn.tpi.roadmap.dtos.GraphViewDtos.GraphLayout;
import com.utn.tpi.roadmap.dtos.GraphViewDtos.GraphView;
import com.utn.tpi.roadmap.dtos.GraphViewDtos.GraphViewSection;
import com.utn.tpi.roadmap.dtos.RelationDtos.HiddenTypesResponse;
import com.utn.tpi.roadmap.dtos.RelationDtos.RelationElement;
import com.utn.tpi.roadmap.dtos.RelationDtos.RelationResponse;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.graph.model.RelationType;
import com.utn.tpi.roadmap.graph.view.GraphViewService;
import com.utn.tpi.roadmap.layout.LayoutDocument.Basis;
import com.utn.tpi.roadmap.layout.LayoutDocument.Edge;
import com.utn.tpi.roadmap.layout.LayoutDocument.Point;
import com.utn.tpi.roadmap.layout.LayoutDocument.Rectangle;
import com.utn.tpi.roadmap.layout.LayoutDocument.Region;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.security.PlatformAccess;
import com.utn.tpi.roadmap.services.GraphService;
import com.utn.tpi.roadmap.services.RoadmapRef;
import com.utn.tpi.roadmap.services.TypedRelationService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RoadmapLayoutServiceTest {
    @Test
    void studentReceivesOnlyVisibleRegionsAndRepresentationSpecificTag() throws Exception {
        UUID id = UUID.randomUUID();
        UUID student = UUID.randomUUID();
        UUID shown = UUID.randomUUID();
        UUID hidden = UUID.randomUUID();
        RoadmapRef ref = new RoadmapRef(UUID.randomUUID(), id, true);
        RoadmapLayoutStore store = mock(RoadmapLayoutStore.class);
        GraphService graph = mock(GraphService.class);
        GraphViewService views = mock(GraphViewService.class);
        TypedRelationService relations = mock(TypedRelationService.class);
        ObjectMapper mapper = new ObjectMapper();
        LayoutDocument doc = new LayoutDocument(List.of(new Region(shown, 1d, 2d), new Region(hidden, 3d, 4d)),
                List.of());
        when(store.read(ref)).thenReturn(new RoadmapLayoutStore.Snapshot(mapper.writeValueAsString(doc), "\"v\""));
        RoadmapResponse roadmap = mock(RoadmapResponse.class);
        SectionResponse shownSection = section(shown);
        SectionResponse hiddenSection = section(hidden);
        when(roadmap.sections()).thenReturn(List.of(shownSection, hiddenSection));
        when(graph.getRoadmap(ref)).thenReturn(roadmap);
        when(relations.list(id)).thenReturn(List.of());
        when(relations.hiddenTypes(id)).thenReturn(new HiddenTypesResponse(id, List.of()));
        GraphView visible = new GraphView(id, ref.courseCohortId(), List.of(), List.of(),
                new GraphLayout(List.of(new GraphViewSection(shown, "visible", 1, true, null, null)), List.of()));
        when(views.studentView(ref, student, null)).thenReturn(visible);
        var auth = new UsernamePasswordAuthenticationToken(student, null,
                List.of(new SimpleGrantedAuthority("ROLE_STUDENT")));
        var staff = new UsernamePasswordAuthenticationToken(UUID.randomUUID(), null,
                List.of(new SimpleGrantedAuthority("ROLE_ADMIN")));
        PlatformAccess access = mock(PlatformAccess.class);
        when(access.isStudentSelf()).thenReturn(true);
        RoadmapLayoutService service = new RoadmapLayoutService(store, graph, views, relations,
                mock(RoadmapRepository.class), new LayoutDocumentValidator(), mapper, access);

        RoadmapLayoutService.View studentView = service.read(ref, auth, null);
        assertThat(studentView.document().regions()).extracting(Region::regionId).containsExactly(shown);
        when(access.isStudentSelf()).thenReturn(false);
        assertThat(studentView.etag()).isNotEqualTo(service.read(ref, staff, null).etag());
    }

    @Test
    void replacePreservesOrphansAndLoadsGraphOnlyOnce() throws Exception {
        UUID id = UUID.randomUUID();
        RoadmapRef ref = new RoadmapRef(UUID.randomUUID(), id, true);
        RoadmapLayoutStore store = mock(RoadmapLayoutStore.class);
        GraphService graph = mock(GraphService.class);
        GraphViewService views = mock(GraphViewService.class);
        TypedRelationService relations = mock(TypedRelationService.class);
        RoadmapRepository roadmaps = mock(RoadmapRepository.class);
        when(roadmaps.findByIdForUpdate(id)).thenReturn(Optional.of(new RoadmapEntity()));

        ObjectMapper mapper = new ObjectMapper();
        PlatformAccess access = mock(PlatformAccess.class);
        RoadmapLayoutService service = new RoadmapLayoutService(store, graph, views, relations,
                roadmaps, new LayoutDocumentValidator(), mapper, access);

        UUID activeSection = UUID.randomUUID();
        UUID orphanedSection = UUID.randomUUID();
        Region activeRegion = new Region(activeSection, 10d, 20d);
        Region orphanedRegion = new Region(orphanedSection, 50d, 60d);

        LayoutDocument previousDoc = new LayoutDocument(List.of(activeRegion, orphanedRegion), List.of());
        when(store.read(ref)).thenReturn(new RoadmapLayoutStore.Snapshot(
                mapper.writeValueAsString(previousDoc), "\"tag-1\""));

        RoadmapResponse roadmap = mock(RoadmapResponse.class);
        SectionResponse section = section(activeSection);
        when(roadmap.sections()).thenReturn(List.of(section));
        when(graph.getRoadmap(ref)).thenReturn(roadmap);
        when(relations.list(id)).thenReturn(List.of());

        when(store.replace(eq(ref), anyString(), anyString(), any())).thenReturn(
                new RoadmapLayoutStore.Snapshot("{}", "\"tag-2\""));

        var staff = new UsernamePasswordAuthenticationToken(UUID.randomUUID(), null,
                List.of(new SimpleGrantedAuthority("ROLE_ADMIN")));

        Region updatedActiveRegion = new Region(activeSection, 30d, 40d);
        LayoutDocument incomingDoc = new LayoutDocument(List.of(updatedActiveRegion), List.of());

        String realEtag = service.tag("\"tag-1\"", new LayoutDocument(List.of(activeRegion), List.of()));
        RoadmapLayoutService.View result = service.replace(ref, realEtag, incomingDoc, staff);

        assertThat(result.document().regions()).extracting(Region::regionId).containsExactly(activeSection);

        ArgumentCaptor<String> captor = ArgumentCaptor.forClass(String.class);
        verify(store).replace(eq(ref), eq("\"tag-1\""), captor.capture(), any());
        LayoutDocument persisted = mapper.readValue(captor.getValue(), LayoutDocument.class);
        // La región huérfana de una sección que ya no existe en el roadmap se purga
        assertThat(persisted.regions()).extracting(Region::regionId)
                .containsExactly(activeSection);

        verify(graph, times(1)).getRoadmap(ref);
        verify(store, times(1)).read(ref);
    }

    @Test
    void replaceRejectsWildcardIfMatch() throws Exception {
        UUID id = UUID.randomUUID();
        RoadmapRef ref = new RoadmapRef(UUID.randomUUID(), id, true);
        RoadmapLayoutStore store = mock(RoadmapLayoutStore.class);
        RoadmapRepository roadmaps = mock(RoadmapRepository.class);
        when(roadmaps.findByIdForUpdate(id)).thenReturn(Optional.of(new RoadmapEntity()));
        GraphService graph = mock(GraphService.class);
        when(graph.getRoadmap(ref)).thenReturn(mock(RoadmapResponse.class));
        TypedRelationService relations = mock(TypedRelationService.class);
        when(relations.list(id)).thenReturn(List.of());
        ObjectMapper mapper = new ObjectMapper();
        PlatformAccess access = mock(PlatformAccess.class);
        when(store.read(ref)).thenReturn(new RoadmapLayoutStore.Snapshot("{\"regions\":[],\"edges\":[]}", "\"tag-1\""));

        RoadmapLayoutService service = new RoadmapLayoutService(store, graph, mock(GraphViewService.class), relations,
                roadmaps, new LayoutDocumentValidator(), mapper, access);
        var staff = new UsernamePasswordAuthenticationToken(UUID.randomUUID(), null,
                List.of(new SimpleGrantedAuthority("ROLE_ADMIN")));
        LayoutDocument incoming = new LayoutDocument(List.of(), List.of());

        ApiException ex = org.junit.jupiter.api.Assertions.assertThrows(ApiException.class,
                () -> service.replace(ref, "*", incoming, staff));
        assertThat(ex.getStatusCode().value()).isEqualTo(412);
        assertThat(ex.getMessageKey()).isEqualTo("layout.precondition-failed");
    }

    @Test
    void orphanedEdgesPurgeDeletedElementsAndRespectMaxEdgesCap() throws Exception {
        UUID id = UUID.randomUUID();
        RoadmapRef ref = new RoadmapRef(UUID.randomUUID(), id, true);
        RoadmapLayoutStore store = mock(RoadmapLayoutStore.class);
        GraphService graph = mock(GraphService.class);
        GraphViewService views = mock(GraphViewService.class);
        TypedRelationService relations = mock(TypedRelationService.class);
        RoadmapRepository roadmaps = mock(RoadmapRepository.class);
        when(roadmaps.findByIdForUpdate(id)).thenReturn(Optional.of(new RoadmapEntity()));

        ObjectMapper mapper = new ObjectMapper();
        PlatformAccess access = mock(PlatformAccess.class);
        RoadmapLayoutService service = new RoadmapLayoutService(store, graph, views, relations,
                roadmaps, new LayoutDocumentValidator(), mapper, access);

        UUID activeSectionA = UUID.randomUUID();
        UUID activeSectionB = UUID.randomUUID();
        UUID deletedSection = UUID.randomUUID();

        SectionResponse sA = section(activeSectionA);
        SectionResponse sB = section(activeSectionB);
        RoadmapResponse roadmap = mock(RoadmapResponse.class);
        when(roadmap.sections()).thenReturn(List.of(sA, sB));
        when(graph.getRoadmap(ref)).thenReturn(roadmap);

        UUID incomingRelId = UUID.randomUUID();
        RelationResponse activeRel = new RelationResponse(incomingRelId, RelationElement.SECTION,
                activeSectionA, activeSectionB, RelationType.RELATED_TO, "Rel", true, false);
        when(relations.list(id)).thenReturn(List.of(activeRel));

        Rectangle rect = new Rectangle(0d, 0d, 10d, 10d);
        Basis basis = new Basis(rect, rect);

        Edge incomingEdge = new Edge(LayoutKeys.relation("RELATED_TO", incomingRelId), "RELATED_TO",
                "section", activeSectionA, "section", activeSectionB, incomingRelId,
                "right", "left", List.of(new Point(10d, 0d)), new Point(0d, 0d), new Point(10d, 10d), basis);

        // Arista huérfana cuyo destino fue eliminado del roadmap
        Edge deletedEdge = new Edge(LayoutKeys.relation("RECOMMENDS", UUID.randomUUID()), "RECOMMENDS",
                "section", activeSectionA, "section", deletedSection, UUID.randomUUID(),
                "right", "left", List.of(new Point(10d, 0d)), new Point(0d, 0d), new Point(10d, 10d), basis);

        // 550 aristas huérfanas cuyos extremos existen en el roadmap
        List<Edge> validOrphanEdges = new ArrayList<>(550);
        for (int i = 0; i < 550; i++) {
            UUID relId = UUID.randomUUID();
            validOrphanEdges.add(new Edge(LayoutKeys.relation("RECOMMENDS", relId), "RECOMMENDS",
                    "section", activeSectionA, "section", activeSectionB, relId,
                    "right", "left", List.of(new Point(10d, 0d)), new Point(0d, 0d), new Point(10d, 10d), basis));
        }

        List<Edge> previousEdges = new ArrayList<>(551);
        previousEdges.add(deletedEdge);
        previousEdges.addAll(validOrphanEdges);

        LayoutDocument previousDoc = new LayoutDocument(List.of(), previousEdges);
        when(store.read(ref)).thenReturn(new RoadmapLayoutStore.Snapshot(
                mapper.writeValueAsString(previousDoc), "\"tag-1\""));
        when(store.replace(eq(ref), anyString(), anyString(), any())).thenReturn(
                new RoadmapLayoutStore.Snapshot("{}", "\"tag-2\""));

        var staff = new UsernamePasswordAuthenticationToken(UUID.randomUUID(), null,
                List.of(new SimpleGrantedAuthority("ROLE_ADMIN")));

        LayoutDocument incomingDoc = new LayoutDocument(List.of(), List.of(incomingEdge));
        String realTag = service.tag("\"tag-1\"", new LayoutDocument(List.of(), List.of()));

        RoadmapLayoutService.View result = service.replace(ref, realTag, incomingDoc, staff);
        assertThat(result.document().edges()).hasSize(1);

        ArgumentCaptor<String> captor = ArgumentCaptor.forClass(String.class);
        verify(store).replace(eq(ref), eq("\"tag-1\""), captor.capture(), any());
        LayoutDocument persisted = mapper.readValue(captor.getValue(), LayoutDocument.class);

        // El total de aristas persistidas (entrantes + huérfanas) no debe superar MAX_EDGES (500)
        assertThat(persisted.edges()).hasSize(LayoutDocumentValidator.MAX_EDGES);
        assertThat(persisted.edges().get(0).key()).isEqualTo(incomingEdge.key());
        // La arista hacia deletedSection fue purgada
        assertThat(persisted.edges()).noneMatch(e -> deletedSection.equals(e.targetId()));
    }

    private SectionResponse section(UUID id) {
        SectionResponse section = mock(SectionResponse.class);
        when(section.id()).thenReturn(id);
        when(section.nodes()).thenReturn(List.of());
        when(section.subsections()).thenReturn(List.of());
        when(section.rules()).thenReturn(new SectionPrerequisites(null, List.of(), null));
        return section;
    }
}
