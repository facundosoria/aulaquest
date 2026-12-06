package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.clients.backoffice.ParCatalogClient;
import com.utn.tpi.roadmap.clients.backoffice.ParLevel;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.dtos.GraphDtos.NodePatch;
import com.utn.tpi.roadmap.dtos.GraphDtos.NodeRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionRequest;
import com.utn.tpi.roadmap.dtos.ProgressDtos.ChallengeResult;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.entities.XpMovementEntity;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.repositories.XpMovementRepository;
import com.utn.tpi.roadmap.services.GraphService;
import com.utn.tpi.roadmap.services.ProgressService;
import com.utn.tpi.roadmap.services.RoadmapRef;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/**
 * #471: el docente borra un nodo de desafío y crea otro con el mismo desafío.
 * El alumno conserva el aprobado y el XP no se paga dos veces. Sin rollback,
 * como ProgressScopeTest: el resultado lee el roadmap ya confirmado; cada caso
 * usa su propio curso.
 */
@SpringBootTest
class ChallengeApprovalInheritanceTest {

    @Autowired
    private GraphService graph;

    @Autowired
    private ProgressService progress;

    @Autowired
    private RoadmapRepository roadmaps;

    @Autowired
    private CompletedNodeRepository completed;

    @Autowired
    private StudentCourseRepository studentCourses;

    @Autowired
    private XpMovementRepository movements;

    @MockitoBean
    private CohortOwnershipClient ownership;

    @MockitoBean
    private ParCatalogClient pars;

    private final UUID course = UUID.randomUUID();

    private final UUID student = UUID.randomUUID();

    private final UUID challenge = UUID.randomUUID();

    private UUID sectionId;

    @BeforeEach
    void setUp() {
        RoadmapTestSupport.allowTestOrganization(ownership);
        when(pars.levelCurve()).thenReturn(List.of(new ParLevel(1, 0)));
        sectionId = graph.createSection(course, new SectionRequest("Unidad", 1)).id();
        StudentCourseEntity state = new StudentCourseEntity();
        state.setCourseCohortId(course);
        state.setStudentId(student);
        state.setActive(true);
        state.setLives(3);
        studentCourses.save(state);
    }

    @Test
    @DisplayName("el nodo recreado con el mismo desafío hereda el aprobado y no vuelve a pagar XP")
    void aRecreatedNodeKeepsTheApproval_andDoesNotPayTwice() {
        UUID first = createNode("Desafío", challenge);
        record(first, "APPROVED", 1);
        graph.deleteNode(first);

        UUID second = createNode("Desafío otra vez", challenge);

        assertThat(completed.existsByStudentIdAndNodeId(student, second)).isTrue();
        record(second, "APPROVED", 2);
        assertThat(totalXp()).isEqualTo(100);
        assertThat(movementsOn(second)).singleElement()
                .satisfies(movement -> assertThat(movement.getXp()).isZero());
    }

    @Test
    @DisplayName("un nodo creado antes del arreglo se completa al llegar otro aprobado, sin pagar XP")
    void aNodeWithoutTheInheritedApprovalIsCompletedByTheNextResult_withoutXp() {
        UUID first = createNode("Desafío", challenge);
        record(first, "APPROVED", 1);
        graph.deleteNode(first);
        UUID second = createNode("Desafío otra vez", challenge);
        // Como quedó en la plataforma: el nodo nuevo sin el aprobado heredado.
        completed.findByStudentIdAndNodeId(student, second).ifPresent(row -> {
            row.softDelete();
            completed.save(row);
        });
        assertThat(completed.existsByStudentIdAndNodeId(student, second)).isFalse();

        record(second, "APPROVED", 2);

        assertThat(completed.existsByStudentIdAndNodeId(student, second)).isTrue();
        assertThat(totalXp()).isEqualTo(100);
    }

    @Test
    @DisplayName("un intento no aprobado del nodo borrado no se hereda")
    void aFailedAttemptIsNotInherited() {
        UUID first = createNode("Desafío", challenge);
        record(first, "REJECTED", 1);
        graph.deleteNode(first);

        UUID second = createNode("Desafío otra vez", challenge);

        assertThat(completed.existsByStudentIdAndNodeId(student, second)).isFalse();
    }

    @Test
    @DisplayName("cambiar el desafío de un nodo trae los aprobados del desafío nuevo")
    void changingTheChallengeOfANodeInheritsItsApprovals() {
        UUID first = createNode("Desafío", challenge);
        record(first, "APPROVED", 1);
        graph.deleteNode(first);
        UUID other = createNode("Otro", UUID.randomUUID());

        graph.patchNode(other, new NodePatch(null, null, null, challenge, null, null, null, null, null, null, null,
                null, null, null, null, null, null));

        assertThat(completed.existsByStudentIdAndNodeId(student, other)).isTrue();
    }

    @Test
    @DisplayName("el aprobado de otro roadmap del curso no se hereda")
    void anApprovalInAnotherRoadmapIsNotInherited() {
        UUID first = createNode("Desafío", challenge);
        record(first, "APPROVED", 1);
        RoadmapEntity second = new RoadmapEntity();
        second.setCourseCohortId(course);
        second.setName("Repaso");
        second = roadmaps.saveAndFlush(second);
        UUID otherSection = graph.createSection(RoadmapRef.of(second), new SectionRequest("Repaso", 1)).id();

        UUID copy = createNodeIn(otherSection, "Desafío", challenge);

        assertThat(completed.existsByStudentIdAndNodeId(student, copy)).isFalse();
    }

    private UUID createNode(String name, UUID challengeId) {
        return createNodeIn(sectionId, name, challengeId);
    }

    private UUID createNodeIn(UUID section, String name, UUID challengeId) {
        return graph.createNode(section, new NodeRequest(NodeType.PRACTICAL_CHALLENGE, name, 1, challengeId, true,
                LivesPolicy.STANDARD, null, null, null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null)).id();
    }

    private void record(UUID nodeId, String status, int attemptNumber) {
        boolean approved = "APPROVED".equals(status);
        progress.recordResult(UUID.randomUUID(), new ChallengeResult(course, student, challenge, 100, !approved,
                approved, nodeId, approved ? 100 : 20, attemptNumber, UUID.randomUUID(), status));
    }

    private long totalXp() {
        return studentCourses.findByCourseCohortIdAndStudentId(course, student).orElseThrow().getTotalXp();
    }

    private List<XpMovementEntity> movementsOn(UUID nodeId) {
        return movements.findByStudentIdAndNodeId(student, nodeId);
    }
}
