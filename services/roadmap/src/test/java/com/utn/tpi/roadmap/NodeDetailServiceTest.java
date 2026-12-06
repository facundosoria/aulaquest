package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.clients.courses.CourseMaterial;
import com.utn.tpi.roadmap.clients.courses.CoursesMaterialClient;
import com.utn.tpi.roadmap.clients.courses.MaterialPublicationStatus;
import com.utn.tpi.roadmap.clients.courses.MaterialUnavailableException;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.NodeDetailDto;
import com.utn.tpi.roadmap.entities.ContentReadingEntity;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.ContentReadingRepository;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.services.EnrollmentResolver;
import com.utn.tpi.roadmap.services.GateEvaluator;
import com.utn.tpi.roadmap.services.NodeDetailService;
import com.utn.tpi.roadmap.services.PrerequisiteService;
import com.utn.tpi.roadmap.services.RoadmapRef;
import com.utn.tpi.roadmap.services.SectionPrerequisiteService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * HU-05 (T-05.1): detalle de nodo con visibilidad por desbloqueo.
 * Unitario con Mockito: desbloqueado, bloqueado, nodo de otro curso,
 * inscripción inactiva y orden inscripción-antes-que-tipo.
 */
@ExtendWith(MockitoExtension.class)
class NodeDetailServiceTest {

    /** Nodos vigentes. */
    @Mock
    private NodeRepository nodes;

    /** Matrícula activa con fallback, simulada. */
    @Mock
    private EnrollmentResolver enrollmentResolver;

    /** Lecturas de contenido registradas. */
    @Mock
    private ContentReadingRepository contentReadings;

    /** Desbloqueo por prerrequisitos (D-01). */
    @Mock
    private PrerequisiteService prerequisites;

    /** Material de Courses por lote (HU-42). */
    @Mock
    private CoursesMaterialClient materials;

    /** Servicio bajo prueba. */
    /** Requisitos de unidad: abiertos salvo que el test diga lo contrario. */
    @Mock
    private SectionPrerequisiteService sectionPrerequisites;

    /**
     * Sin requisitos de unidad pendientes: cada test decide solo lo que prueba.
     */
    @BeforeEach
    void unitsOpen() {
        lenient().when(sectionPrerequisites.isSatisfied(any(), any())).thenReturn(true);
        GateEvaluator gate = new GateEvaluator(prerequisites, sectionPrerequisites);
        service = new NodeDetailService(nodes, enrollmentResolver, contentReadings, gate, materials,
                new TransactionTemplate(mock(PlatformTransactionManager.class)));
    }

    private NodeDetailService service;

    /** Cohorte de la URL. */
    private final UUID courseCohortId = UUID.randomUUID();

    /** Roadmap principal de la cohorte. */
    private final UUID roadmapId = UUID.randomUUID();

    /** Roadmap que resolvió la ruta por curso. */
    private final RoadmapRef primary = RoadmapRef.primaryOf(courseCohortId, roadmapId);

    /** Nodo consultado. */
    private final UUID nodeId = UUID.randomUUID();

    /** Alumno autenticado. */
    private final UUID studentId = UUID.randomUUID();

    /**
     * Nodo desbloqueado: viaja el detalle completo.
     */
    @Test
    void unlockedReturnsFullDetail() {
        when(nodes.findById(nodeId))
                .thenReturn(Optional.of(contentNode(courseCohortId, "Material de lectura", true)));
        when(enrollmentResolver.requireEnrolled(courseCohortId, studentId))
                .thenReturn(enrollment(true));
        when(prerequisites.isSatisfied(nodeId, studentId)).thenReturn(true);
        when(contentReadings.findByStudentIdAndNodeId(studentId, nodeId))
                .thenReturn(Optional.of(ContentReadingEntity.builder()
                        .studentId(studentId).nodeId(nodeId).build()));

        NodeDetailDto result = service.detail(primary, nodeId, studentId);

        assertEquals(nodeId, result.id());
        assertEquals("Material de lectura", result.title());
        assertEquals(NodeType.CONTENT.name(), result.type());
        assertEquals(Boolean.TRUE, result.mandatory());
        assertEquals(Boolean.TRUE, result.readByMe());
        assertEquals(NodeDetailDto.UNLOCKED, result.status());
        assertNull(result.material());
    }

    /**
     * Nodo bloqueado: solo id y estado, sin título, tipo ni obligatoriedad.
     */
    @Test
    void lockedHidesTitleTypeAndMandatory() {
        when(nodes.findById(nodeId))
                .thenReturn(Optional.of(contentNode(courseCohortId, "Material de lectura", true)));
        when(enrollmentResolver.requireEnrolled(courseCohortId, studentId))
                .thenReturn(enrollment(true));
        when(prerequisites.isSatisfied(nodeId, studentId)).thenReturn(false);

        NodeDetailDto result = service.detail(primary, nodeId, studentId);

        assertEquals(nodeId, result.id());
        assertEquals(NodeDetailDto.LOCKED, result.status());
        assertNull(result.title());
        assertNull(result.type());
        assertNull(result.mandatory());
        assertNull(result.readByMe());
    }

    /**
     * La unidad exige otra que el alumno no completó: el nodo se ve
     * bloqueado aunque sus prerrequisitos propios estén cumplidos.
     */
    @Test
    void pendingUnitPrerequisiteLocksTheNode() {
        when(nodes.findById(nodeId))
                .thenReturn(Optional.of(contentNode(courseCohortId, "Material de lectura", true)));
        when(enrollmentResolver.requireEnrolled(courseCohortId, studentId))
                .thenReturn(enrollment(true));
        when(sectionPrerequisites.isSatisfied(any(), any())).thenReturn(false);

        NodeDetailDto result = service.detail(primary, nodeId, studentId);

        assertEquals(NodeDetailDto.LOCKED, result.status());
        assertNull(result.title());
        verify(prerequisites, never()).isSatisfied(any(), any());
    }

    /**
     * Regresión (Copilot): las condiciones de inicio no bloquean la vista.
     * Un alumno sin vidas y sin lectura recibe UNLOCKED si el nodo está
     * desbloqueado por prerrequisitos.
     */
    @Test
    void contentIsUnlockedEvenIfChallengeConditionsFail() {
        when(nodes.findById(nodeId))
                .thenReturn(Optional.of(contentNode(courseCohortId, "Material de lectura", true)));
        when(enrollmentResolver.requireEnrolled(courseCohortId, studentId))
                .thenReturn(enrollmentWithoutLives());
        when(prerequisites.isSatisfied(nodeId, studentId)).thenReturn(true);
        when(contentReadings.findByStudentIdAndNodeId(studentId, nodeId)).thenReturn(Optional.empty());

        NodeDetailDto result = service.detail(primary, nodeId, studentId);

        assertEquals(NodeDetailDto.UNLOCKED, result.status());
        assertEquals("Material de lectura", result.title());
        assertEquals(Boolean.FALSE, result.readByMe());
    }

    /**
     * Nodo de otra cohorte: 403 sin mirar inscripción ni desbloqueo.
     */
    @Test
    void nodeFromAnotherCourseIsForbidden() {
        when(nodes.findById(nodeId)).thenReturn(Optional.of(contentNode(UUID.randomUUID(), "Ajeno", false)));

        ApiException ex = assertThrows(ApiException.class,
                () -> service.detail(primary, nodeId, studentId));

        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
    }

    /**
     * Inscripción inactiva: 403 aunque el nodo sea de la cohorte.
     */
    @Test
    void inactiveEnrollmentIsForbidden() {
        when(nodes.findById(nodeId))
                .thenReturn(Optional.of(contentNode(courseCohortId, "Material de lectura", true)));
        when(enrollmentResolver.requireEnrolled(courseCohortId, studentId))
                .thenThrow(new ApiException(HttpStatus.FORBIDDEN, "student.not-enrolled", courseCohortId));

        ApiException ex = assertThrows(ApiException.class,
                () -> service.detail(primary, nodeId, studentId));

        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
    }

    /**
     * Nodo no disponible manualmente: se oculta sin 403 ni gate.
     */
    @Test
    void unavailableNodeIsLocked() {
        NodeEntity node = contentNode(courseCohortId, "Material de lectura", true);
        node.setAvailable(false);
        when(nodes.findById(nodeId)).thenReturn(Optional.of(node));
        when(enrollmentResolver.requireEnrolled(courseCohortId, studentId))
                .thenReturn(enrollment(true));

        NodeDetailDto result = service.detail(primary, nodeId, studentId);

        assertEquals(nodeId, result.id());
        assertEquals(NodeDetailDto.LOCKED, result.status());
        assertNull(result.title());
        assertNull(result.type());
        assertNull(result.mandatory());
        assertNull(result.readByMe());
    }

    /**
     * Ventana del nodo cerrada: el alumno no puede ver el contenido como
     * desbloqueado, aunque sus prerrequisitos estén cumplidos.
     */
    @Test
    void closedNodeWindowIsForbiddenForStudents() {
        NodeEntity node = contentNode(courseCohortId, "Material de lectura", true);
        node.setAvailableFrom(Instant.now().plusSeconds(3600));
        when(nodes.findById(nodeId)).thenReturn(Optional.of(node));
        when(enrollmentResolver.requireEnrolled(courseCohortId, studentId))
                .thenReturn(enrollment(true));

        ApiException ex = assertThrows(ApiException.class,
                () -> service.detail(primary, nodeId, studentId));

        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
        assertEquals("date.restricted", ex.getMessageKey());
        verify(contentReadings, never()).findByStudentIdAndNodeId(any(), any());
    }

    /**
     * Ventana de la sección cerrada: la ventana efectiva también bloquea la vista.
     */
    @Test
    void closedSectionWindowIsForbiddenForStudents() {
        NodeEntity node = contentNode(courseCohortId, "Material de lectura", true);
        node.getSection().setAvailableUntil(Instant.now().minusSeconds(3600));
        when(nodes.findById(nodeId)).thenReturn(Optional.of(node));
        when(enrollmentResolver.requireEnrolled(courseCohortId, studentId))
                .thenReturn(enrollment(true));

        ApiException ex = assertThrows(ApiException.class,
                () -> service.detail(primary, nodeId, studentId));

        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
        assertEquals("date.restricted", ex.getMessageKey());
    }

    /**
     * Unidad padre oculta: el nodo se comporta como inexistente para el alumno.
     */
    @Test
    void hiddenParentSectionReturnsNotFound() {
        NodeEntity node = contentNode(courseCohortId, "Material de lectura", true);
        SectionEntity parent = new SectionEntity();
        parent.setVisible(false);
        node.getSection().setParentSection(parent);
        when(nodes.findById(nodeId)).thenReturn(Optional.of(node));
        when(enrollmentResolver.requireEnrolled(courseCohortId, studentId))
                .thenReturn(enrollment(true));

        ApiException ex = assertThrows(ApiException.class,
                () -> service.detail(primary, nodeId, studentId));

        assertEquals(HttpStatus.NOT_FOUND, ex.getStatusCode());
        assertEquals("node.not-found", ex.getMessageKey());
    }

    /**
     * Staff no cambia: ve el detalle aunque la ventana esté cerrada y la unidad oculta.
     */
    @Test
    void staffIgnoresWindowAndVisibility() {
        NodeEntity node = contentNode(courseCohortId, "Material de lectura", true);
        node.setAvailableFrom(Instant.now().plusSeconds(3600));
        SectionEntity parent = new SectionEntity();
        parent.setVisible(false);
        node.getSection().setParentSection(parent);
        when(nodes.findById(nodeId)).thenReturn(Optional.of(node));

        NodeDetailDto result = service.detail(primary, nodeId, studentId, true);

        assertEquals(NodeDetailDto.UNLOCKED, result.status());
        assertEquals("Material de lectura", result.title());
        verify(enrollmentResolver, never()).requireEnrolled(any(), any());
    }

    /**
     * La inscripción se valida antes que el tipo: un no inscripto ante un
     * nodo que ni siquiera es contenido recibe 403, no 409.
     */
    @Test
    void enrollmentCheckedBeforeContentType() {
        NodeEntity unit = contentNode(courseCohortId, "Unidad", false);
        unit.setType(NodeType.UNIT);
        when(nodes.findById(nodeId)).thenReturn(Optional.of(unit));
        when(enrollmentResolver.requireEnrolled(courseCohortId, studentId))
                .thenThrow(new ApiException(HttpStatus.FORBIDDEN, "student.not-enrolled", courseCohortId));

        ApiException ex = assertThrows(ApiException.class,
                () -> service.detail(primary, nodeId, studentId));

        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
    }

    /**
     * Nodo de contenido desbloqueado con material publicado: viaja la URL de
     * acceso de Courses (HU-42).
     */
    @Test
    void unlockedContentExposesPublishedMaterialWithUrl() {
        UUID contentId = UUID.randomUUID();
        UUID sectionId = UUID.randomUUID();
        NodeEntity node = linkedContentNode(contentId, sectionId);
        mockUnlocked(node);
        when(materials.materialOf(courseCohortId, List.of(sectionId))).thenReturn(List.of(
                new CourseMaterial(contentId, sectionId, "Guía", "FILE",
                        MaterialPublicationStatus.PUBLISHED, "https://cdn/x",
                        Instant.parse("2026-12-31T23:59:59Z"))));

        NodeDetailDto result = service.detail(primary, nodeId, studentId);

        assertNotNull(result.material());
        assertEquals(contentId, result.material().contentId());
        assertEquals("Guía", result.material().title());
        assertEquals("FILE", result.material().type());
        assertEquals(MaterialPublicationStatus.PUBLISHED.name(), result.material().status());
        assertEquals("https://cdn/x", result.material().accessUrl());
        assertEquals(Instant.parse("2026-12-31T23:59:59Z"), result.material().accessUrlExpiresAt());
    }

    /**
     * Material despublicado por Courses: "no disponible" sin URL, y la lectura
     * ya registrada queda intacta (HU-42).
     */
    @Test
    void unpublishedMaterialIsNotAvailableButReadingStays() {
        UUID contentId = UUID.randomUUID();
        UUID sectionId = UUID.randomUUID();
        NodeEntity node = linkedContentNode(contentId, sectionId);
        mockUnlocked(node);
        when(contentReadings.findByStudentIdAndNodeId(studentId, nodeId))
                .thenReturn(Optional.of(ContentReadingEntity.builder()
                        .studentId(studentId).nodeId(nodeId).build()));
        when(materials.materialOf(courseCohortId, List.of(sectionId))).thenReturn(List.of(
                new CourseMaterial(contentId, sectionId, "Guía", "FILE",
                        MaterialPublicationStatus.NOT_AVAILABLE, null, null)));

        NodeDetailDto result = service.detail(primary, nodeId, studentId);

        assertEquals(Boolean.TRUE, result.readByMe());
        assertEquals(MaterialPublicationStatus.NOT_AVAILABLE.name(), result.material().status());
        assertNull(result.material().accessUrl());
    }

    /**
     * Courses ya no devuelve el material vinculado: se informa no disponible
     * conservando el contentId, sin romper la vista.
     */
    @Test
    void missingMaterialInBatchIsNotAvailable() {
        UUID contentId = UUID.randomUUID();
        UUID sectionId = UUID.randomUUID();
        NodeEntity node = linkedContentNode(contentId, sectionId);
        mockUnlocked(node);
        when(materials.materialOf(courseCohortId, List.of(sectionId))).thenReturn(List.of());

        NodeDetailDto result = service.detail(primary, nodeId, studentId);

        assertEquals(contentId, result.material().contentId());
        assertEquals(MaterialPublicationStatus.NOT_AVAILABLE.name(), result.material().status());
        assertNull(result.material().accessUrl());
    }

    /**
     * Courses rechaza o no responde: el detalle del nodo sigue disponible y el
     * material viaja no disponible, sin 503 (HU-42).
     */
    @Test
    void unavailableMaterialKeepsTheNodeDetail() {
        UUID contentId = UUID.randomUUID();
        UUID sectionId = UUID.randomUUID();
        NodeEntity node = linkedContentNode(contentId, sectionId);
        mockUnlocked(node);
        when(materials.materialOf(courseCohortId, List.of(sectionId)))
                .thenThrow(new MaterialUnavailableException(new IllegalStateException("Courses 403")));

        NodeDetailDto result = service.detail(primary, nodeId, studentId);

        assertEquals(NodeDetailDto.UNLOCKED, result.status());
        assertEquals("Lectura", result.title());
        assertEquals(contentId, result.material().contentId());
        assertEquals(MaterialPublicationStatus.NOT_AVAILABLE.name(), result.material().status());
        assertNull(result.material().accessUrl());
    }

    /**
     * Unidad sin anclaje en Courses: no se pide material y el detalle no lo expone.
     */
    @Test
    void nodeWithoutSectionAnchorHasNoMaterial() {
        NodeEntity node = contentNode(courseCohortId, "Lectura", true);
        node.setContentId(UUID.randomUUID());
        mockUnlocked(node);

        NodeDetailDto result = service.detail(primary, nodeId, studentId);

        assertNull(result.material());
        verify(materials, never()).materialOf(any(), any());
    }

    /**
     * Staff (#202): revisa un desafío sin matrícula ni desbloqueo, con su challenge_id.
     */
    @Test
    void staffSeesChallengeWithoutEnrollment() {
        NodeEntity node = contentNode(courseCohortId, "Desafío", true);
        UUID challengeId = UUID.randomUUID();
        node.setType(NodeType.THEORETICAL_CHALLENGE);
        node.setChallengeId(challengeId);
        node.setAvailable(false);
        when(nodes.findById(nodeId)).thenReturn(Optional.of(node));

        NodeDetailDto result = service.detail(primary, nodeId, studentId, true);

        assertEquals(NodeDetailDto.UNLOCKED, result.status());
        assertEquals(NodeType.THEORETICAL_CHALLENGE.name(), result.type());
        assertEquals(challengeId, result.challengeId());
        assertNull(result.material());
        verify(enrollmentResolver, never()).requireEnrolled(any(), any());
        verify(prerequisites, never()).isSatisfied(any(), any());
    }

    /**
     * Staff (#202): un nodo de contenido conserva su material y no expone challenge_id.
     */
    @Test
    void staffSeesContentWithMaterialAndNoChallenge() {
        UUID contentId = UUID.randomUUID();
        UUID sectionId = UUID.randomUUID();
        NodeEntity node = linkedContentNode(contentId, sectionId);
        when(nodes.findById(nodeId)).thenReturn(Optional.of(node));
        when(materials.materialOf(courseCohortId, List.of(sectionId))).thenReturn(List.of(
                new CourseMaterial(contentId, sectionId, "Guía", "FILE",
                        MaterialPublicationStatus.PUBLISHED, "https://cdn/x", null)));

        NodeDetailDto result = service.detail(primary, nodeId, studentId, true);

        assertEquals(NodeDetailDto.UNLOCKED, result.status());
        assertNotNull(result.material());
        assertNull(result.challengeId());
        verify(enrollmentResolver, never()).requireEnrolled(any(), any());
    }

    /**
     * Configura un nodo de contenido anclado a una sección de Courses.
     * @param contentId material vinculado
     * @param sectionId sección de Courses
     * @return el nodo
     */
    private NodeEntity linkedContentNode(UUID contentId, UUID sectionId) {
        NodeEntity node = contentNode(courseCohortId, "Lectura", true);
        node.setContentId(contentId);
        node.getSection().setCourseSectionId(sectionId);
        return node;
    }

    /**
     * Stubs comunes de un nodo desbloqueado y del alumno matriculado.
     * @param node nodo consultado
     */
    private void mockUnlocked(NodeEntity node) {
        when(nodes.findById(nodeId)).thenReturn(Optional.of(node));
        when(enrollmentResolver.requireEnrolled(courseCohortId, studentId))
                .thenReturn(enrollment(true));
        when(prerequisites.isSatisfied(nodeId, studentId)).thenReturn(true);
        when(contentReadings.findByStudentIdAndNodeId(studentId, nodeId)).thenReturn(Optional.empty());
    }

    /**
     * Arma un nodo de contenido colgado del roadmap principal de la cohorte dada.
     * @param course cohorte del roadmap
     * @param name nombre visible
     * @param mandatory obligatorio para promocionar
     * @return el nodo
     */
    private NodeEntity contentNode(UUID course, String name, boolean mandatory) {
        RoadmapEntity roadmap = new RoadmapEntity();
        ReflectionTestUtils.setField(roadmap, "id", roadmapId);
        roadmap.setCourseCohortId(course);
        SectionEntity section = new SectionEntity();
        section.setRoadmap(roadmap);
        NodeEntity node = new NodeEntity();
        ReflectionTestUtils.setField(node, "id", nodeId);
        node.setSection(section);
        node.setType(NodeType.CONTENT);
        node.setName(name);
        node.setMandatory(mandatory);
        return node;
    }

    /**
     * Arma la inscripción del alumno en la cohorte.
     * @param active si está activa
     * @return el estado
     */
    private StudentCourseEntity enrollment(boolean active) {
        StudentCourseEntity entity = new StudentCourseEntity();
        entity.setCourseCohortId(courseCohortId);
        entity.setStudentId(studentId);
        entity.setActive(active);
        return entity;
    }

    /**
     * Arma la inscripción activa de un alumno sin vidas.
     * @return el estado con cero vidas
     */
    private StudentCourseEntity enrollmentWithoutLives() {
        StudentCourseEntity entity = enrollment(true);
        entity.setLives(0);
        return entity;
    }
}
