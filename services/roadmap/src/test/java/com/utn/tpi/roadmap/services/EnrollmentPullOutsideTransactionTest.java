package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.clients.courses.InMemoryCourseParticipantsClient;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.graph.view.GraphViewService;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import com.utn.tpi.roadmap.services.groups.GroupSelectionService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * El pull de matrículas espera a Courses: si el llamador tiene una transacción
 * abierta, retiene una conexión de la base durante toda la lectura. Cada servicio
 * se llama con un usuario sin matrícula para forzar el pull.
 */
@SpringBootTest
class EnrollmentPullOutsideTransactionTest {

    @Autowired
    private InMemoryCourseParticipantsClient participants;

    @Autowired
    private LevelService levels;

    @Autowired
    private StudentAvatarService avatars;

    @Autowired
    private StudentBadgeService badges;

    @Autowired
    private UnitMaterialService materials;

    @Autowired
    private GroupSelectionService groupSelection;

    @Autowired
    private GraphViewService graphView;

    @Autowired
    private NodeProgressService nodeProgress;

    @Autowired
    private NodeDetailService nodeDetail;

    @Autowired
    private SectionReadingProgressService sectionReading;

    @Autowired
    private ProgressService progress;

    @Autowired
    private RoadmapRepository roadmaps;

    @Autowired
    private SectionRepository sections;

    @Autowired
    private NodeRepository nodes;

    /** Cohorte nueva en cada escenario: no reutiliza la foto de otro. */
    private final UUID cohort = UUID.randomUUID();

    /** Usuario que Courses no reporta. */
    private final UUID student = UUID.randomUUID();

    /** Roadmap de la ruta. */
    private final RoadmapRef ref = RoadmapRef.primaryOf(cohort, UUID.randomUUID());

    /** Lecturas de Courses observadas. */
    private final AtomicInteger reads = new AtomicInteger();

    /** Si alguna lectura de Courses ocurrió con una transacción abierta. */
    private final AtomicBoolean transactionDuringRead = new AtomicBoolean();

    @BeforeEach
    void observeTheRead() {
        participants.reset();
        participants.onRead(() -> {
            reads.incrementAndGet();
            transactionDuringRead.compareAndSet(false, TransactionSynchronizationManager.isActualTransactionActive());
        });
    }

    @AfterEach
    void clearTheDouble() {
        participants.reset();
    }

    /** Nodo de contenido real: estos servicios validan la ruta antes que la matrícula. */
    private NodeEntity contentNode() {
        RoadmapEntity roadmap = new RoadmapEntity();
        roadmap.setCourseCohortId(cohort);
        roadmap.setPrimary(true);
        SectionEntity section = new SectionEntity();
        section.setRoadmap(roadmaps.save(roadmap));
        section.setName("Unidad");
        NodeEntity node = new NodeEntity();
        node.setSection(sections.save(section));
        node.setName("Lectura");
        node.setType(NodeType.CONTENT);
        return nodes.save(node);
    }

    private RoadmapRef refOf(NodeEntity node) {
        return RoadmapRef.primaryOf(cohort, node.getSection().getRoadmap().getId());
    }

    private void assertPullsOutsideATransaction(Executable call) {
        ApiException forbidden = assertThrows(ApiException.class, call);

        assertThat(forbidden.getStatusCode().value()).isEqualTo(HttpStatus.FORBIDDEN.value());
        assertThat(reads).hasValue(1);
        assertThat(transactionDuringRead).isFalse();
    }

    @Test
    @DisplayName("nivel del alumno")
    void level() {
        assertPullsOutsideATransaction(() -> levels.levelOf(cohort, student));
    }

    @Test
    @DisplayName("avatar en el curso")
    void avatar() {
        assertPullsOutsideATransaction(() -> avatars.avatarOf(cohort, student));
    }

    @Test
    @DisplayName("guardar el avatar en el curso")
    void saveAvatar() {
        assertPullsOutsideATransaction(() -> avatars.save(cohort, student, Map.of()));
    }

    @Test
    @DisplayName("insignias del alumno")
    void studentBadges() {
        assertPullsOutsideATransaction(() -> badges.badgesOf(cohort, student));
    }

    @Test
    @DisplayName("material de las unidades")
    void unitMaterials() {
        assertPullsOutsideATransaction(() -> materials.materialsOf(ref, student));
    }

    @Test
    @DisplayName("selección de comisión")
    void selection() {
        assertPullsOutsideATransaction(() -> groupSelection.selectionFor(ref, student, null));
    }

    @Test
    @DisplayName("vista del grafo del alumno")
    void graph() {
        assertPullsOutsideATransaction(() -> graphView.studentView(ref, student, null));
    }

    @Test
    @DisplayName("progreso del alumno en el roadmap")
    void nodeProgress() {
        RoadmapRef route = refOf(contentNode());

        assertPullsOutsideATransaction(() -> nodeProgress.progressFor(route, student));
    }

    @Test
    @DisplayName("progreso limitado a unidades")
    void nodeProgressOfSomeUnits() {
        RoadmapRef route = refOf(contentNode());

        assertPullsOutsideATransaction(() -> nodeProgress.progressFor(route, student, null));
    }

    @Test
    @DisplayName("progreso en la vista del alumno")
    void nodeProgressStudentView() {
        RoadmapRef route = refOf(contentNode());

        assertPullsOutsideATransaction(() -> nodeProgress.progressForStudentView(route, student, null));
    }

    @Test
    @DisplayName("detalle de un nodo")
    void detail() {
        NodeEntity node = contentNode();

        assertPullsOutsideATransaction(() -> nodeDetail.detail(refOf(node), node.getId(), student));
    }

    @Test
    @DisplayName("avance de lectura de la unidad")
    void sectionReading() {
        NodeEntity node = contentNode();

        assertPullsOutsideATransaction(() -> sectionReading.progressForStudent(refOf(node),
                node.getSection().getId(), student));
    }

    @Test
    @DisplayName("marcar un contenido como leído")
    void markAsRead() {
        NodeEntity node = contentNode();

        assertPullsOutsideATransaction(() -> progress.markAsRead(node.getId(), student));
    }

    @Test
    @DisplayName("con matrícula, el avance de lectura no necesita una transacción propia")
    void sectionReadingOfAnEnrolledStudent() {
        NodeEntity node = contentNode();
        node.setMandatory(true);
        nodes.save(node);
        participants.setValidatedStudents(cohort, Set.of(student));

        assertThat(sectionReading.progressForStudent(refOf(node), node.getSection().getId(), student)
                .getMandatoryTotal()).isEqualTo(1);
        assertThat(transactionDuringRead).isFalse();
    }

    @Test
    @DisplayName("con matrícula, el detalle se arma después de leer Courses")
    void detailOfAnEnrolledStudent() {
        NodeEntity node = contentNode();
        participants.setValidatedStudents(cohort, Set.of(student));

        assertThat(nodeDetail.detail(refOf(node), node.getId(), student).id()).isEqualTo(node.getId());
        assertThat(transactionDuringRead).isFalse();
    }
}
