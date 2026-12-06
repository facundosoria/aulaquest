package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.clients.courses.CourseRestrictionsClient;
import com.utn.tpi.roadmap.clients.courses.CourseSection;
import com.utn.tpi.roadmap.clients.courses.CourseSectionsClient;
import com.utn.tpi.roadmap.clients.courses.CoursesMaterialClient;
import com.utn.tpi.roadmap.clients.courses.InMemoryCourseRestrictionsClient;
import com.utn.tpi.roadmap.clients.courses.SectionGroupRestriction.Operator;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.NodePrerequisiteEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.NodePrerequisiteRepository;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import com.utn.tpi.roadmap.services.CourseSectionSyncService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.when;

/**
 * Regla (c) en el sync: al reconciliar, las aristas vigentes que quedaron
 * fuera del alcance de visibilidad de su nodo se dan de baja lógica y el sync
 * no falla; si Courses no responde las restricciones, no se toca ninguna
 * arista (best-effort).
 */
@SpringBootTest
class PrerequisiteScopeSyncTest {

    private static final UUID G1 = UUID.randomUUID();

    private static final UUID G2 = UUID.randomUUID();

    @Autowired
    private CourseSectionSyncService syncService;

    @Autowired
    private RoadmapRepository roadmaps;

    @Autowired
    private SectionRepository sections;

    @Autowired
    private NodeRepository nodes;

    @Autowired
    private NodePrerequisiteRepository edges;

    @Autowired
    private CourseRestrictionsClient restrictionsClient;

    @MockitoBean
    private CourseSectionsClient courseSections;

    @MockitoBean
    private CoursesMaterialClient courseActivities;

    private InMemoryCourseRestrictionsClient restrictions;

    @BeforeEach
    void setUp() {
        restrictions = (InMemoryCourseRestrictionsClient) restrictionsClient;
        restrictions.reset();
    }

    @Test
    @DisplayName("da de baja lógica la arista fuera de alcance y no falla el sync")
    void givesUpTheEdgeOutsideTheScope() {
        UUID courseId = UUID.randomUUID();
        UUID sectionG2 = UUID.randomUUID();
        UUID sectionG1 = UUID.randomUUID();
        when(courseSections.sectionsOf(courseId))
                .thenReturn(List.of(new CourseSection(sectionG2, "Unidad 2W2", 0),
                        new CourseSection(sectionG1, "Unidad 2W1", 1)));
        syncService.sync(courseId);
        restrictions.restrict(sectionG2, Operator.ANY, G2);
        restrictions.restrict(sectionG1, Operator.ANY, G1);

        SectionEntity dependentSection = sectionByCourseSection(courseId, sectionG2);
        SectionEntity prerequisiteSection = sectionByCourseSection(courseId, sectionG1);
        UUID dependent = node(dependentSection, null);
        UUID prerequisite = node(prerequisiteSection, null);
        UUID edgeId = edges.save(edge(dependent, prerequisite)).getId();

        syncService.sync(courseId);

        assertThat(edges.findByNodeId(dependent)).isEmpty();
        assertThat(edges.findAllIncludingDeletedByNodeId(dependent).get(0).getDeletedAt()).isNotNull();
        assertThat(edgeId).isNotNull();
    }

    @Test
    @DisplayName("conserva la arista que sí está dentro del alcance")
    void keepsTheEdgeInsideTheScope() {
        UUID courseId = UUID.randomUUID();
        UUID courseSectionId = UUID.randomUUID();
        when(courseSections.sectionsOf(courseId))
                .thenReturn(List.of(new CourseSection(courseSectionId, "Unidad", 0)));
        syncService.sync(courseId);

        SectionEntity section = sectionOf(courseId);
        UUID dependent = node(section, null);
        UUID prerequisite = node(section, null);
        edges.save(edge(dependent, prerequisite));

        syncService.sync(courseId);

        assertThat(edges.findByNodeId(dependent)).hasSize(1);
    }

    @Test
    @DisplayName("si Courses no responde las restricciones, el sync no falla ni toca aristas")
    void restrictionsOutageDoesNotFailTheSync() {
        UUID courseId = UUID.randomUUID();
        UUID courseSectionId = UUID.randomUUID();
        when(courseSections.sectionsOf(courseId))
                .thenReturn(List.of(new CourseSection(courseSectionId, "Unidad", 0)));
        syncService.sync(courseId);

        SectionEntity section = sectionOf(courseId);
        UUID dependent = node(section, UUID.randomUUID());
        UUID prerequisite = node(section, UUID.randomUUID());
        edges.save(edge(dependent, prerequisite));
        restrictions.setUnavailable(true);

        assertThatCode(() -> syncService.sync(courseId)).doesNotThrowAnyException();
        assertThat(edges.findByNodeId(dependent)).hasSize(1);
    }

    private SectionEntity sectionOf(UUID courseId) {
        RoadmapEntity roadmap = roadmaps.findByCourseCohortIdAndPrimaryTrue(courseId).orElseThrow();
        return sections.findByRoadmapOrderBySortOrderAsc(roadmap).get(0);
    }

    private SectionEntity sectionByCourseSection(UUID courseId, UUID courseSectionId) {
        RoadmapEntity roadmap = roadmaps.findByCourseCohortIdAndPrimaryTrue(courseId).orElseThrow();
        return sections.findByRoadmapOrderBySortOrderAsc(roadmap).stream()
                .filter(section -> courseSectionId.equals(section.getCourseSectionId()))
                .findFirst().orElseThrow();
    }

    private UUID node(SectionEntity section, UUID activityId) {
        NodeEntity node = new NodeEntity();
        node.setSection(section);
        node.setType(NodeType.CONTENT);
        node.setName("n-" + UUID.randomUUID());
        node.setSortOrder(1);
        node.setContentId(activityId);
        return nodes.save(node).getId();
    }

    private static NodePrerequisiteEntity edge(UUID nodeId, UUID prerequisiteNodeId) {
        NodePrerequisiteEntity edge = new NodePrerequisiteEntity();
        edge.setNodeId(nodeId);
        edge.setPrerequisiteNodeId(prerequisiteNodeId);
        return edge;
    }
}
