package com.utn.tpi.roadmap.services.groups;

import com.utn.tpi.roadmap.clients.courses.CourseGroup;
import com.utn.tpi.roadmap.clients.courses.InMemoryCourseGroupsClient;
import com.utn.tpi.roadmap.dtos.GraphDtos.NodeRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionRequest;
import com.utn.tpi.roadmap.dtos.GroupProgressDtos.GroupProgressView;
import com.utn.tpi.roadmap.dtos.GroupProgressDtos.StudentRow;
import com.utn.tpi.roadmap.entities.CompletedNodeEntity;
import com.utn.tpi.roadmap.entities.ContentReadingEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.models.ResourceType;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.ContentReadingRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.services.GraphService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HU-45 (T-45.2): avance de una comisión sobre la base real (H2 con Flyway) y
 * el doble de comisiones de Courses. Cubre las consultas agrupadas por unidad
 * y que los nodos no disponibles no cuentan, ni en el total ni en lo superado.
 */
@SpringBootTest
class GroupProgressQueriesTest {

    /** Comisión 2W1 de la cohorte. */
    private static final CourseGroup GROUP_2W1 = new CourseGroup(UUID.randomUUID(), "2W1");

    /** Servicio bajo prueba. */
    @Autowired
    private GroupProgressService groupProgress;

    /** Alta de unidades y nodos. */
    @Autowired
    private GraphService graph;

    /** Matrículas reales. */
    @Autowired
    private StudentCourseRepository studentCourses;

    /** Nodos superados reales. */
    @Autowired
    private CompletedNodeRepository completedNodes;

    /** Contenidos leídos reales. */
    @Autowired
    private ContentReadingRepository readings;

    /** Doble de las comisiones de Courses (mode=stub en los tests). */
    @Autowired
    private InMemoryCourseGroupsClient courses;

    /** Cohorte del escenario, distinta en cada test. */
    private final UUID cohort = UUID.randomUUID();

    @AfterEach
    void resetGroups() {
        courses.reset();
    }

    @Test
    @DisplayName("cuenta por unidad los nodos disponibles y los que superó cada alumno")
    void countsAvailableNodesPerStudent() {
        List<UUID> first = createUnit(3);
        List<UUID> second = createUnit(2);
        UUID ana = enroll(900);
        UUID beto = enroll(400);
        courses.assign(cohort, ana, GROUP_2W1);
        courses.assign(cohort, beto, GROUP_2W1);
        complete(ana, first.get(0));
        complete(ana, first.get(1));
        complete(ana, second.get(0));
        complete(beto, second.get(1));

        GroupProgressView view = groupProgress.progressOf(cohort, GROUP_2W1.id());

        assertThat(view.students()).containsExactly(
                new StudentRow(ana, 900, 3, 5), new StudentRow(beto, 400, 1, 5));
    }

    @Test
    @DisplayName("un nodo no disponible no cuenta en el total ni en lo superado")
    void unavailableNodesDoNotCount() {
        List<UUID> unit = createUnit(3);
        UUID ana = enroll(900);
        courses.assign(cohort, ana, GROUP_2W1);
        complete(ana, unit.get(0));
        complete(ana, unit.get(1));
        graph.updateAvailability(unit.get(1), false);

        assertThat(groupProgress.progressOf(cohort, GROUP_2W1.id()).students())
                .containsExactly(new StudentRow(ana, 900, 1, 2));
    }

    @Test
    @DisplayName("un contenido leído y un desafío superado completan la unidad al 100%")
    void contentReadingsCompleteTheUnit() {
        UUID section = graph.createSection(cohort, new SectionRequest("Unidad " + UUID.randomUUID(), 1)).id();
        UUID content = node(section, 1, NodeType.CONTENT);
        UUID challenge = node(section, 2, NodeType.PRACTICAL_CHALLENGE);
        UUID ana = enroll(900);
        courses.assign(cohort, ana, GROUP_2W1);
        complete(ana, challenge);
        read(ana, content);

        assertThat(groupProgress.progressOf(cohort, GROUP_2W1.id()).students())
                .containsExactly(new StudentRow(ana, 900, 2, 2));
    }

    @Test
    @DisplayName("un CONTENT con completado y lectura no se cuenta dos veces")
    void contentReadAndCompletedCountsOnce() {
        UUID section = graph.createSection(cohort, new SectionRequest("Unidad " + UUID.randomUUID(), 1)).id();
        UUID content = node(section, 1, NodeType.CONTENT);
        UUID challenge = node(section, 2, NodeType.PRACTICAL_CHALLENGE);
        UUID ana = enroll(900);
        courses.assign(cohort, ana, GROUP_2W1);
        complete(ana, content);
        read(ana, content);
        complete(ana, challenge);

        assertThat(groupProgress.progressOf(cohort, GROUP_2W1.id()).students())
                .containsExactly(new StudentRow(ana, 900, 2, 2));
    }

    @Test
    @DisplayName("el avance de otra cohorte no se mezcla")
    void anotherCohortIsNotMixed() {
        createUnit(2);
        UUID ana = enroll(900);
        courses.assign(cohort, ana, GROUP_2W1);
        UUID otherCohort = UUID.randomUUID();
        UUID otherSection = graph.createSection(otherCohort, new SectionRequest("Otra " + UUID.randomUUID(), 1)).id();
        complete(ana, node(otherSection, 1));

        assertThat(groupProgress.progressOf(cohort, GROUP_2W1.id()).students())
                .containsExactly(new StudentRow(ana, 900, 0, 2));
    }

    private List<UUID> createUnit(int nodes) {
        UUID section = graph.createSection(cohort, new SectionRequest("Unidad " + UUID.randomUUID(), 1)).id();
        List<UUID> created = new ArrayList<>();
        for (int order = 1; order <= nodes; order++) {
            created.add(node(section, order));
        }
        return created;
    }

    private UUID node(UUID section, int order) {
        return node(section, order, NodeType.PRACTICAL_CHALLENGE);
    }

    private UUID node(UUID section, int order, NodeType type) {
        UUID challengeId = type.isChallenge() ? UUID.randomUUID() : null;
        String resourceUrl = type == NodeType.CONTENT ? "https://example.com/guia" : null;
        ResourceType resourceType = type == NodeType.CONTENT ? ResourceType.PDF : null;
        return graph.createNode(section, new NodeRequest(type, "Desafío " + order, order, challengeId, false,
                LivesPolicy.STANDARD, null, null, null, resourceUrl, resourceType, null, null,
                null, null, null, null, null, null, null, null, null, null, null)).id();
    }

    private UUID enroll(long totalXp) {
        StudentCourseEntity enrollment = new StudentCourseEntity();
        enrollment.setCourseCohortId(cohort);
        enrollment.setStudentId(UUID.randomUUID());
        enrollment.setActive(true);
        enrollment.setTotalXp(totalXp);
        studentCourses.saveAndFlush(enrollment);
        return enrollment.getStudentId();
    }

    private void complete(UUID studentId, UUID nodeId) {
        completedNodes.saveAndFlush(CompletedNodeEntity.builder().studentId(studentId).nodeId(nodeId).build());
    }

    private void read(UUID studentId, UUID nodeId) {
        readings.saveAndFlush(ContentReadingEntity.builder().studentId(studentId).nodeId(nodeId).build());
    }
}
