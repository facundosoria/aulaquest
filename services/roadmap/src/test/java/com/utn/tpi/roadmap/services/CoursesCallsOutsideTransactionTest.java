package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.clients.courses.CourseMaterial;
import com.utn.tpi.roadmap.clients.courses.CourseRestrictionsClient;
import com.utn.tpi.roadmap.clients.courses.CoursesMaterialClient;
import com.utn.tpi.roadmap.clients.courses.InMemoryCourseParticipantsClient;
import com.utn.tpi.roadmap.clients.courses.MaterialPublicationStatus;
import com.utn.tpi.roadmap.clients.courses.SectionGroupRestriction;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.NodeDetailDto;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.invocation.InvocationOnMock;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * Las restricciones y el material vienen de Courses por HTTP. Marcar una lectura
 * no puede esperarlos con la fila de la matrícula bloqueada, y el detalle no
 * puede retener una conexión de la base mientras responden.
 */
@SpringBootTest
class CoursesCallsOutsideTransactionTest {

    @Autowired
    private InMemoryCourseParticipantsClient participants;

    @Autowired
    private ProgressService progress;

    @Autowired
    private NodeDetailService nodeDetail;

    @Autowired
    private RoadmapRepository roadmaps;

    @Autowired
    private SectionRepository sections;

    @Autowired
    private NodeRepository nodes;

    /** Restricciones de Courses, simuladas para observar cada lectura. */
    @MockitoBean
    private CourseRestrictionsClient restrictions;

    /** Material de Courses, simulado para observar cada lectura. */
    @MockitoBean
    private CoursesMaterialClient materials;

    /** Cohorte nueva en cada escenario. */
    private final UUID cohort = UUID.randomUUID();

    /** Alumno del escenario. */
    private final UUID student = UUID.randomUUID();

    /** Sección de Courses que ancla la unidad. */
    private final UUID courseSection = UUID.randomUUID();

    /** Material vinculado al nodo. */
    private final UUID content = UUID.randomUUID();

    /** Lecturas de Courses observadas. */
    private final AtomicInteger reads = new AtomicInteger();

    /** Si alguna lectura de Courses ocurrió con una transacción abierta. */
    private final AtomicBoolean transactionDuringRead = new AtomicBoolean();

    @BeforeEach
    void observeTheReads() {
        participants.reset();
        when(restrictions.restrictionsOf(any())).thenAnswer(this::noRestrictions);
        when(restrictions.restrictionsOfActivities(any())).thenAnswer(this::noRestrictions);
        when(materials.materialOf(any(), any())).thenAnswer(invocation -> {
            observeTheRead();
            return List.of(new CourseMaterial(content, courseSection, "Guía", "PDF",
                    MaterialPublicationStatus.PUBLISHED, "https://material", null));
        });
    }

    @AfterEach
    void clearTheDouble() {
        participants.reset();
    }

    private Map<UUID, SectionGroupRestriction> noRestrictions(InvocationOnMock invocation) {
        observeTheRead();
        Collection<UUID> ids = invocation.getArgument(0);
        return ids.stream().collect(Collectors.toMap(Function.identity(), id -> SectionGroupRestriction.NONE));
    }

    private void observeTheRead() {
        reads.incrementAndGet();
        transactionDuringRead.compareAndSet(false, TransactionSynchronizationManager.isActualTransactionActive());
    }

    private NodeEntity contentNode(boolean hidden) {
        RoadmapEntity roadmap = new RoadmapEntity();
        roadmap.setCourseCohortId(cohort);
        roadmap.setPrimary(true);
        SectionEntity section = new SectionEntity();
        section.setRoadmap(roadmaps.save(roadmap));
        section.setName("Unidad");
        section.setCourseSectionId(courseSection);
        section.setVisible(!hidden);
        NodeEntity node = new NodeEntity();
        node.setSection(sections.save(section));
        node.setName("Lectura");
        node.setType(NodeType.CONTENT);
        node.setContentId(content);
        return nodes.save(node);
    }

    private RoadmapRef refOf(NodeEntity node) {
        return RoadmapRef.primaryOf(cohort, node.getSection().getRoadmap().getId());
    }

    private void enrollTheStudent() {
        participants.setValidatedStudents(cohort, Set.of(student));
    }

    @Test
    @DisplayName("marcar una lectura consulta las restricciones sin una transacción abierta")
    void markAsReadChecksTheRestrictionsOutsideATransaction() {
        NodeEntity node = contentNode(false);
        enrollTheStudent();

        assertThat(progress.markAsRead(node.getId(), student).nodeId()).isEqualTo(node.getId());
        assertThat(reads).hasPositiveValue();
        assertThat(transactionDuringRead).isFalse();
    }

    @Test
    @DisplayName("sin matrícula no se consultan las restricciones")
    void anUnenrolledStudentDoesNotReachTheRestrictions() {
        NodeEntity node = contentNode(false);

        ApiException forbidden = assertThrows(ApiException.class,
                () -> progress.markAsRead(node.getId(), student));

        assertThat(forbidden.getStatusCode().value()).isEqualTo(HttpStatus.FORBIDDEN.value());
        assertThat(reads).hasValue(0);
    }

    @Test
    @DisplayName("una unidad oculta sigue dando 404 antes de consultar las restricciones")
    void aHiddenUnitDoesNotReachTheRestrictions() {
        NodeEntity node = contentNode(true);
        enrollTheStudent();

        ApiException notFound = assertThrows(ApiException.class,
                () -> progress.markAsRead(node.getId(), student));

        assertThat(notFound.getStatusCode().value()).isEqualTo(HttpStatus.NOT_FOUND.value());
        assertThat(reads).hasValue(0);
    }

    @Test
    @DisplayName("el detalle del alumno pide el material sin una transacción abierta")
    void studentDetailReadsTheMaterialOutsideATransaction() {
        NodeEntity node = contentNode(false);
        enrollTheStudent();

        NodeDetailDto detail = nodeDetail.detail(refOf(node), node.getId(), student);

        assertThat(detail.material().contentId()).isEqualTo(content);
        assertThat(detail.title()).isEqualTo("Lectura");
        assertThat(reads).hasValue(1);
        assertThat(transactionDuringRead).isFalse();
    }

    @Test
    @DisplayName("el detalle de staff pide el material sin una transacción abierta")
    void staffDetailReadsTheMaterialOutsideATransaction() {
        NodeEntity node = contentNode(false);

        NodeDetailDto detail = nodeDetail.detail(refOf(node), node.getId(), student, true);

        assertThat(detail.material().contentId()).isEqualTo(content);
        assertThat(reads).hasValue(1);
        assertThat(transactionDuringRead).isFalse();
    }

    @Test
    @DisplayName("un nodo bloqueado no pide material")
    void aLockedDetailDoesNotReadTheMaterial() {
        NodeEntity node = contentNode(false);
        node.setAvailable(false);
        nodes.save(node);
        enrollTheStudent();

        NodeDetailDto detail = nodeDetail.detail(refOf(node), node.getId(), student);

        assertThat(detail.status()).isEqualTo(NodeDetailDto.LOCKED);
        assertThat(detail.material()).isNull();
        assertThat(reads).hasValue(0);
    }

    @Test
    @DisplayName("un detalle oculto por la unidad no pide material")
    void aHiddenDetailDoesNotReadTheMaterial() {
        NodeEntity node = contentNode(true);
        enrollTheStudent();

        assertThrows(ApiException.class, () -> nodeDetail.detail(refOf(node), node.getId(), student));

        assertThat(reads).hasValue(0);
    }
}
