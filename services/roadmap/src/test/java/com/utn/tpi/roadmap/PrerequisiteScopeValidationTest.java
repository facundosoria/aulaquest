package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.clients.courses.CourseRestrictionsClient;
import com.utn.tpi.roadmap.clients.courses.InMemoryCourseRestrictionsClient;
import com.utn.tpi.roadmap.clients.courses.SectionGroupRestriction.Operator;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.GraphDtos.RulesRequest;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.NodePrerequisiteEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.models.PrerequisiteMode;
import com.utn.tpi.roadmap.repositories.NodePrerequisiteRepository;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import com.utn.tpi.roadmap.services.GraphService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * Regla (c) en el editor: un prerrequisito no puede quedar fuera del alcance
 * de visibilidad del nodo que lo exige. {@code DATE} no restringe el alcance;
 * las restricciones por comisión de la sección y de la actividad sí. Con
 * Courses caído no se persiste una arista sin validar (fail closed).
 */
@SpringBootTest
class PrerequisiteScopeValidationTest {

    private static final UUID G1 = UUID.randomUUID();

    private static final UUID G2 = UUID.randomUUID();

    @Autowired
    private GraphService graph;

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

    private InMemoryCourseRestrictionsClient restrictions;

    private UUID courseId;

    @BeforeEach
    void setUp() {
        restrictions = (InMemoryCourseRestrictionsClient) restrictionsClient;
        restrictions.reset();
        courseId = UUID.randomUUID();
    }

    @Test
    @DisplayName("rechaza un prerrequisito de otra comisión y no deja la arista")
    void rejectsAPrerequisiteFromAnotherGroup() {
        UUID node = nodeIn(section(UUID.randomUUID(), G1), null);
        UUID prerequisite = nodeIn(section(UUID.randomUUID(), G2), null);

        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> saveRules(node, prerequisite))
                .satisfies(exception -> {
                    assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(exception.getDetailMessageCode())
                            .isEqualTo("error.node.prerequisite-out-of-scope");
                });
        assertThat(activeEdges(node)).isEmpty();
    }

    @Test
    @DisplayName("acepta un prerrequisito general para un nodo restringido")
    void acceptsAGeneralPrerequisite() {
        UUID node = nodeIn(section(UUID.randomUUID(), G1), null);
        UUID prerequisite = nodeIn(section(null), null);

        assertThatCode(() -> saveRules(node, prerequisite)).doesNotThrowAnyException();
        assertThat(activeEdges(node)).containsExactly(prerequisite);
    }

    @Test
    @DisplayName("acepta un prerrequisito con el mismo alcance por comisión")
    void acceptsTheSameGroupScope() {
        UUID node = nodeIn(section(UUID.randomUUID(), G1, G2), null);
        UUID prerequisite = nodeIn(section(UUID.randomUUID(), G1, G2), null);

        assertThatCode(() -> saveRules(node, prerequisite)).doesNotThrowAnyException();
        assertThat(activeEdges(node)).containsExactly(prerequisite);
    }

    @Test
    @DisplayName("el content_id del nodo no se usa como actividad: su restricción no afecta el alcance")
    void contentIdActivityRestrictionIsIgnored() {
        SectionEntity section = section(UUID.randomUUID());
        UUID node = nodeIn(section, UUID.randomUUID(), G1);
        UUID prerequisite = nodeIn(section, UUID.randomUUID(), G2);

        // La sección es general; la restricción registrada sobre el content_id (que no es un
        // course_activity_id) no cuenta, así que el prerrequisito entra.
        assertThatCode(() -> saveRules(node, prerequisite)).doesNotThrowAnyException();
        assertThat(activeEdges(node)).containsExactly(prerequisite);
    }

    @Test
    @DisplayName("una restricción solo con DATE (sin GROUP) no restringe el alcance")
    void dateOnlyRestrictionDoesNotRestrictTheScope() {
        UUID node = nodeIn(section(UUID.randomUUID(), G1), null);
        UUID prerequisite = nodeIn(section(UUID.randomUUID()), null);

        assertThatCode(() -> saveRules(node, prerequisite)).doesNotThrowAnyException();
        assertThat(activeEdges(node)).containsExactly(prerequisite);
    }

    @Test
    @DisplayName("valida transitivamente: un prerrequisito del prerrequisito fuera de alcance")
    void rejectsATransitivePrerequisiteOutsideTheScope() {
        UUID node = nodeIn(section(UUID.randomUUID(), G1), null);
        UUID prerequisite = nodeIn(section(UUID.randomUUID(), G1), null);
        UUID transitive = nodeIn(section(UUID.randomUUID(), G2), null);
        edges.save(edge(prerequisite, transitive));

        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> saveRules(node, prerequisite))
                .satisfies(exception -> assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
        assertThat(activeEdges(node)).isEmpty();
    }

    @Test
    @DisplayName("el alta suelta de una arista usa la misma regla")
    void addPrerequisiteAlsoValidatesTheScope() {
        UUID node = nodeIn(section(UUID.randomUUID(), G1), null);
        UUID prerequisite = nodeIn(section(UUID.randomUUID(), G2), null);

        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> graph.addPrerequisite(node, prerequisite))
                .satisfies(exception -> assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
        assertThat(activeEdges(node)).isEmpty();
    }

    @Test
    @DisplayName("si Courses no responde no se guarda la arista: falla cerrado con 503")
    void coursesOutageFailsClosed() {
        UUID node = nodeIn(section(UUID.randomUUID(), G1), null);
        UUID prerequisite = nodeIn(section(UUID.randomUUID(), G1), null);
        restrictions.setUnavailable(true);

        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> saveRules(node, prerequisite))
                .satisfies(exception -> assertThat(exception.getStatusCode())
                        .isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
        assertThat(activeEdges(node)).isEmpty();
    }

    private void saveRules(UUID node, UUID... prerequisiteIds) {
        graph.updateRules(node, new RulesRequest(PrerequisiteMode.AND, List.of(prerequisiteIds)));
    }

    private SectionEntity section(UUID courseSectionId, UUID... restrictedTo) {
        RoadmapEntity roadmap = roadmaps.findByCourseCohortIdAndPrimaryTrue(courseId).orElseGet(() -> {
            RoadmapEntity created = new RoadmapEntity();
            created.setCourseCohortId(courseId);
            created.setPrimary(true);
            return roadmaps.save(created);
        });
        SectionEntity section = new SectionEntity();
        section.setRoadmap(roadmap);
        section.setName("U-" + UUID.randomUUID());
        section.setSortOrder(sections.findByRoadmapOrderBySortOrderAsc(roadmap).size() + 1);
        section.setCourseSectionId(courseSectionId);
        SectionEntity saved = sections.save(section);
        if (courseSectionId != null) {
            restrictions.restrict(courseSectionId, Operator.ANY, restrictedTo);
        }
        return saved;
    }

    private UUID nodeIn(SectionEntity section, UUID activityId, UUID... restrictedTo) {
        NodeEntity node = new NodeEntity();
        node.setSection(section);
        node.setType(NodeType.CONTENT);
        node.setName("n-" + UUID.randomUUID());
        node.setSortOrder(1);
        node.setContentId(activityId);
        node.setMandatory(true);
        UUID nodeId = nodes.save(node).getId();
        if (activityId != null) {
            restrictions.restrictActivity(activityId, Operator.ANY, restrictedTo);
        }
        return nodeId;
    }

    private static NodePrerequisiteEntity edge(UUID nodeId, UUID prerequisiteNodeId) {
        NodePrerequisiteEntity edge = new NodePrerequisiteEntity();
        edge.setNodeId(nodeId);
        edge.setPrerequisiteNodeId(prerequisiteNodeId);
        return edge;
    }

    private List<UUID> activeEdges(UUID nodeId) {
        return edges.findByNodeId(nodeId).stream().map(NodePrerequisiteEntity::getPrerequisiteNodeId).toList();
    }
}
