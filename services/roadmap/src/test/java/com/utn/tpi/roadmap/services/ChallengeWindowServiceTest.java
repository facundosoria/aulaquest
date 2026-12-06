package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.clients.courses.CourseRestrictionsClient;
import com.utn.tpi.roadmap.clients.courses.CourseRestrictionsProperties;
import com.utn.tpi.roadmap.clients.courses.SectionGroupRestriction;
import com.utn.tpi.roadmap.clients.courses.SectionGroupRestriction.Operator;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.ChallengeWindowResponse;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** #269: la ventana del desafío sale de la ventana efectiva del roadmap. */
@ExtendWith(MockitoExtension.class)
class ChallengeWindowServiceTest {

    @Mock
    private NodeRepository nodes;

    @Mock
    private CourseRestrictionsClient restrictions;

    @Mock
    private CourseRestrictionsProperties restrictionProperties;

    private ChallengeWindowService windowService;

    private final UUID courseCohortId = UUID.randomUUID();
    private final UUID challengeId = UUID.randomUUID();
    private final UUID courseSectionId = UUID.randomUUID();
    private final Instant sectionFrom = Instant.parse("2026-10-08T11:00:00Z");
    private final Instant sectionUntil = Instant.parse("2026-10-25T02:59:00Z");
    private final Instant nodeFrom = Instant.parse("2026-10-12T13:00:00Z");
    private final Instant nodeUntil = Instant.parse("2026-10-20T21:00:00Z");

    private NodeEntity node;

    @BeforeEach
    void setUp() {
        windowService = new ChallengeWindowService(nodes, restrictions, restrictionProperties);
        RoadmapEntity roadmap = new RoadmapEntity();
        roadmap.setCourseCohortId(courseCohortId);
        SectionEntity section = new SectionEntity();
        section.setCourseSectionId(courseSectionId);
        section.setRoadmap(roadmap);
        node = new NodeEntity();
        node.setChallengeId(challengeId);
        node.setSection(section);
    }

    @Test
    @DisplayName("lanza 404 si el desafío no existe en ningún nodo de la cohorte")
    void resolveWindow_should_throwNotFound_when_noNodeExists() {
        when(nodes.findByCourseCohortIdAndChallengeId(courseCohortId, challengeId)).thenReturn(List.of());

        assertThrows(ApiException.class, () -> windowService.resolveWindow(courseCohortId, challengeId, null));
    }

    @Test
    @DisplayName("devuelve ventana abierta si la sección y el nodo no tienen límites")
    void resolveWindow_should_returnOpenWindow_when_noWindows() {
        when(nodes.findByCourseCohortIdAndChallengeId(courseCohortId, challengeId)).thenReturn(List.of(node));

        ChallengeWindowResponse response = windowService.resolveWindow(courseCohortId, challengeId, null);

        assertNull(response.from());
        assertNull(response.until());
    }

    @Test
    @DisplayName("intersecta la ventana de la sección con la del nodo")
    void resolveWindow_should_intersectSectionAndNodeWindows() {
        node.getSection().setAvailableFrom(sectionFrom);
        node.getSection().setAvailableUntil(sectionUntil);
        node.setAvailableFrom(nodeFrom);
        node.setAvailableUntil(nodeUntil);
        when(nodes.findByCourseCohortIdAndChallengeId(courseCohortId, challengeId)).thenReturn(List.of(node));

        ChallengeWindowResponse response = windowService.resolveWindow(courseCohortId, challengeId, null);

        assertEquals(toOffset(nodeFrom), response.from());
        assertEquals(toOffset(nodeUntil), response.until());
    }

    @Test
    @DisplayName("un extremo nulo del nodo deja abierto ese lado de la ventana efectiva")
    void resolveWindow_should_keepOpenSide_when_nodeSideIsNull() {
        node.getSection().setAvailableFrom(sectionFrom);
        node.setAvailableUntil(nodeUntil);
        when(nodes.findByCourseCohortIdAndChallengeId(courseCohortId, challengeId)).thenReturn(List.of(node));

        ChallengeWindowResponse response = windowService.resolveWindow(courseCohortId, challengeId, null);

        assertEquals(toOffset(sectionFrom), response.from());
        assertEquals(toOffset(nodeUntil), response.until());
    }

    @Test
    @DisplayName("una sección restringida por comisión conserva el cierre global de sección y nodo")
    void resolveWindow_should_keepGlobalUntil_when_theUnitIsGroupRestricted() {
        node.getSection().setAvailableFrom(sectionFrom);
        node.getSection().setAvailableUntil(sectionUntil);
        when(nodes.findByCourseCohortIdAndChallengeId(courseCohortId, challengeId)).thenReturn(List.of(node));
        SectionGroupRestriction restriction = new SectionGroupRestriction(Operator.ANY,
                List.of(UUID.randomUUID()), List.of());
        when(restrictions.restrictionsOf(any())).thenReturn(Map.of(courseSectionId, restriction));

        ChallengeWindowResponse response = windowService.resolveWindow(courseCohortId, challengeId, null);

        assertEquals(toOffset(sectionFrom), response.from());
        assertEquals(toOffset(sectionUntil), response.until());
    }

    @Test
    @DisplayName("una condición ANY con comisión y fechas no impone un cierre global")
    void resolveWindow_should_returnNullUntil_whenAnyGroupMakesDatesAlternatives() {
        when(nodes.findByCourseCohortIdAndChallengeId(courseCohortId, challengeId)).thenReturn(List.of(node));
        SectionGroupRestriction restriction = new SectionGroupRestriction(Operator.ANY,
                List.of(UUID.randomUUID()), List.of(new SectionGroupRestriction.DateWindow(
                        LocalDateTime.parse("2026-10-12T13:00:00"),
                        LocalDateTime.parse("2026-10-20T21:00:00"))));
        when(restrictions.restrictionsOf(any())).thenReturn(Map.of(courseSectionId, restriction));

        ChallengeWindowResponse response = windowService.resolveWindow(courseCohortId, challengeId, null);

        assertNull(response.from());
        assertNull(response.until());
    }

    @Test
    @DisplayName("una condición ANY con comisión y fechas conserva el cierre propio de la sección")
    void resolveWindow_should_keepSectionUntil_whenAnyGroupMakesCoursesDatesAlternatives() {
        node.getSection().setAvailableFrom(sectionFrom);
        node.getSection().setAvailableUntil(sectionUntil);
        when(nodes.findByCourseCohortIdAndChallengeId(courseCohortId, challengeId)).thenReturn(List.of(node));
        SectionGroupRestriction restriction = new SectionGroupRestriction(Operator.ANY,
                List.of(UUID.randomUUID()), List.of(new SectionGroupRestriction.DateWindow(
                        LocalDateTime.parse("2026-10-12T13:00:00"),
                        LocalDateTime.parse("2026-10-20T21:00:00"))));
        when(restrictions.restrictionsOf(any())).thenReturn(Map.of(courseSectionId, restriction));

        ChallengeWindowResponse response = windowService.resolveWindow(courseCohortId, challengeId, null);

        assertEquals(toOffset(sectionFrom), response.from());
        assertEquals(toOffset(sectionUntil), response.until());
    }

    @Test
    @DisplayName("intersecta la ventana del roadmap con las condiciones DATE de Courses")
    void resolveWindow_should_intersectRoadmapWithCoursesDates() {
        node.getSection().setAvailableFrom(sectionFrom);
        node.getSection().setAvailableUntil(sectionUntil);
        when(nodes.findByCourseCohortIdAndChallengeId(courseCohortId, challengeId)).thenReturn(List.of(node));
        when(restrictionProperties.zone()).thenReturn(ZoneOffset.UTC);
        SectionGroupRestriction restriction = new SectionGroupRestriction(Operator.ALL, List.of(),
                List.of(new SectionGroupRestriction.DateWindow(
                        LocalDateTime.parse("2026-10-12T13:00:00"),
                        LocalDateTime.parse("2026-10-20T21:00:00"))));
        when(restrictions.restrictionsOf(any())).thenReturn(Map.of(courseSectionId, restriction));

        ChallengeWindowResponse response = windowService.resolveWindow(courseCohortId, challengeId, null);

        assertEquals(toOffset(nodeFrom), response.from());
        assertEquals(toOffset(nodeUntil), response.until());
    }

    @Test
    @DisplayName("usa el nodo pedido cuando el desafío está en varias unidades")
    void resolveWindow_should_useTheRequestedNode_whenTheChallengeIsOnSeveralNodes() {
        UUID requestedNodeId = UUID.randomUUID();
        NodeEntity requested = nodeOf(nodeFrom, nodeUntil);
        when(nodes.findById(requestedNodeId)).thenReturn(Optional.of(requested));

        ChallengeWindowResponse response = windowService.resolveWindow(courseCohortId, challengeId, requestedNodeId);

        assertEquals(toOffset(nodeFrom), response.from());
        assertEquals(toOffset(nodeUntil), response.until());
        verify(nodes, never()).findByCourseCohortIdAndChallengeId(any(), any());
    }

    @Test
    @DisplayName("rechaza el nodo pedido si no tiene el desafío consultado")
    void resolveWindow_should_rejectRequestedNode_whenItHasAnotherChallenge() {
        UUID requestedNodeId = UUID.randomUUID();
        NodeEntity requested = nodeOf(nodeFrom, nodeUntil);
        requested.setChallengeId(UUID.randomUUID());
        when(nodes.findById(requestedNodeId)).thenReturn(Optional.of(requested));

        assertThrows(ApiException.class,
                () -> windowService.resolveWindow(courseCohortId, challengeId, requestedNodeId));
    }

    @Test
    @DisplayName("un nodo de recuperación acepta un desafío vinculado a otro nodo de la cohorte")
    void resolveWindow_should_acceptRotatedChallenge_whenNodeIsRecovery() {
        UUID requestedNodeId = UUID.randomUUID();
        NodeEntity requested = nodeOf(nodeFrom, nodeUntil);
        requested.setChallengeId(UUID.randomUUID());
        requested.setLivesPolicy(LivesPolicy.RECOVERY);
        requested.setType(NodeType.PRACTICAL_CHALLENGE);
        node.setType(NodeType.PRACTICAL_CHALLENGE);
        when(nodes.findById(requestedNodeId)).thenReturn(Optional.of(requested));
        when(nodes.findChallengeNodesByCourseCohortIdAndType(courseCohortId, NodeType.PRACTICAL_CHALLENGE))
                .thenReturn(List.of(node));

        ChallengeWindowResponse response = windowService.resolveWindow(courseCohortId, challengeId, requestedNodeId);

        assertEquals(toOffset(nodeFrom), response.from());
        assertEquals(toOffset(nodeUntil), response.until());
    }

    @Test
    @DisplayName("un nodo de recuperación rechaza un desafío que no está en el pool del gate")
    void resolveWindow_should_rejectRotatedChallenge_whenItIsNotInThePool() {
        UUID requestedNodeId = UUID.randomUUID();
        NodeEntity requested = nodeOf(nodeFrom, nodeUntil);
        requested.setChallengeId(UUID.randomUUID());
        requested.setLivesPolicy(LivesPolicy.RECOVERY);
        requested.setType(NodeType.PRACTICAL_CHALLENGE);
        when(nodes.findById(requestedNodeId)).thenReturn(Optional.of(requested));
        when(nodes.findChallengeNodesByCourseCohortIdAndType(courseCohortId, NodeType.PRACTICAL_CHALLENGE))
                .thenReturn(List.of());

        assertThrows(ApiException.class,
                () -> windowService.resolveWindow(courseCohortId, challengeId, requestedNodeId));
    }

    @Test
    @DisplayName("rechaza el nodo pedido si pertenece a otra cohorte")
    void resolveWindow_should_rejectRequestedNode_whenItBelongsToAnotherCohort() {
        UUID requestedNodeId = UUID.randomUUID();
        NodeEntity requested = nodeOf(nodeFrom, nodeUntil);
        requested.getSection().getRoadmap().setCourseCohortId(UUID.randomUUID());
        when(nodes.findById(requestedNodeId)).thenReturn(Optional.of(requested));

        assertThrows(ApiException.class,
                () -> windowService.resolveWindow(courseCohortId, challengeId, requestedNodeId));
    }

    @Test
    void anyDatesUseTheOuterBoundsRegardlessOfInputOrder() {
        ChallengeWindowResponse response = resolveDates(Operator.ANY, ZoneOffset.UTC, List.of(
                new SectionGroupRestriction.DateWindow(LocalDateTime.parse("2026-10-15T09:00:00"),
                        LocalDateTime.parse("2026-10-16T18:00:00")),
                new SectionGroupRestriction.DateWindow(LocalDateTime.parse("2026-10-10T09:00:00"),
                        LocalDateTime.parse("2026-10-20T18:00:00"))));

        assertEquals(OffsetDateTime.parse("2026-10-10T09:00:00Z"), response.from());
        assertEquals(OffsetDateTime.parse("2026-10-20T18:00:00Z"), response.until());
    }

    @Test
    void allDatesUseTheTightestBoundsRegardlessOfInputOrder() {
        ChallengeWindowResponse response = resolveDates(Operator.ALL, ZoneOffset.UTC, List.of(
                new SectionGroupRestriction.DateWindow(LocalDateTime.parse("2026-10-10T09:00:00"),
                        LocalDateTime.parse("2026-10-20T18:00:00")),
                new SectionGroupRestriction.DateWindow(LocalDateTime.parse("2026-10-15T09:00:00"),
                        LocalDateTime.parse("2026-10-16T18:00:00"))));

        assertEquals(OffsetDateTime.parse("2026-10-15T09:00:00Z"), response.from());
        assertEquals(OffsetDateTime.parse("2026-10-16T18:00:00Z"), response.until());
    }

    @Test
    void anyDatesKeepAnUnboundedSideFromEitherAlternative() {
        ChallengeWindowResponse response = resolveDates(Operator.ANY, ZoneOffset.UTC, List.of(
                new SectionGroupRestriction.DateWindow(null, LocalDateTime.parse("2026-10-16T18:00:00")),
                new SectionGroupRestriction.DateWindow(LocalDateTime.parse("2026-10-15T09:00:00"), null)));

        assertNull(response.from());
        assertNull(response.until());
    }

    @Test
    void allDatesKeepBoundsFromOtherConditionsWhenOneSideIsOpen() {
        ChallengeWindowResponse response = resolveDates(Operator.ALL, ZoneOffset.UTC, List.of(
                new SectionGroupRestriction.DateWindow(null, LocalDateTime.parse("2026-10-16T18:00:00")),
                new SectionGroupRestriction.DateWindow(LocalDateTime.parse("2026-10-15T09:00:00"), null)));

        assertEquals(OffsetDateTime.parse("2026-10-15T09:00:00Z"), response.from());
        assertEquals(OffsetDateTime.parse("2026-10-16T18:00:00Z"), response.until());
    }

    @Test
    void coursesDatesUseTheConfiguredZoneBeforeReturningUtc() {
        ChallengeWindowResponse response = resolveDates(Operator.ALL, ZoneId.of("America/Argentina/Buenos_Aires"),
                List.of(new SectionGroupRestriction.DateWindow(LocalDateTime.parse("2026-10-15T09:00:00"),
                        LocalDateTime.parse("2026-10-16T18:00:00"))));

        assertEquals(OffsetDateTime.parse("2026-10-15T12:00:00Z"), response.from());
        assertEquals(OffsetDateTime.parse("2026-10-16T21:00:00Z"), response.until());
    }

    @Test
    void anUnlinkedSectionDoesNotRequestCoursesRestrictions() {
        node.getSection().setCourseSectionId(null);
        node.setAvailableFrom(nodeFrom);
        node.setAvailableUntil(nodeUntil);
        when(nodes.findByCourseCohortIdAndChallengeId(courseCohortId, challengeId)).thenReturn(List.of(node));

        ChallengeWindowResponse response = windowService.resolveWindow(courseCohortId, challengeId, null);

        assertEquals(toOffset(nodeFrom), response.from());
        assertEquals(toOffset(nodeUntil), response.until());
        verify(restrictions, never()).restrictionsOf(any());
    }

    private ChallengeWindowResponse resolveDates(Operator operator, ZoneId zone,
            List<SectionGroupRestriction.DateWindow> dates) {
        when(nodes.findByCourseCohortIdAndChallengeId(courseCohortId, challengeId)).thenReturn(List.of(node));
        when(restrictionProperties.zone()).thenReturn(zone);
        when(restrictions.restrictionsOf(any()))
                .thenReturn(Map.of(courseSectionId, new SectionGroupRestriction(operator, List.of(), dates)));
        return windowService.resolveWindow(courseCohortId, challengeId, null);
    }

    private NodeEntity nodeOf(Instant from, Instant until) {
        RoadmapEntity requestedRoadmap = new RoadmapEntity();
        requestedRoadmap.setCourseCohortId(courseCohortId);
        SectionEntity requestedSection = new SectionEntity();
        requestedSection.setCourseSectionId(courseSectionId);
        requestedSection.setRoadmap(requestedRoadmap);
        requestedSection.setAvailableFrom(from);
        requestedSection.setAvailableUntil(until);
        NodeEntity requested = new NodeEntity();
        requested.setChallengeId(challengeId);
        requested.setSection(requestedSection);
        return requested;
    }

    private static OffsetDateTime toOffset(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }
}
