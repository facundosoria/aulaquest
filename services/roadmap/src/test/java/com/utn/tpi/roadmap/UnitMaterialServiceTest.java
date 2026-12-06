package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.clients.courses.CourseMaterial;
import com.utn.tpi.roadmap.clients.courses.CoursesMaterialClient;
import com.utn.tpi.roadmap.clients.courses.MaterialPublicationStatus;
import com.utn.tpi.roadmap.clients.courses.MaterialUnavailableException;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.UnitMaterialDtos.CourseMaterials;
import com.utn.tpi.roadmap.dtos.UnitMaterialDtos.UnitMaterial;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.models.SectionSource;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.services.EnrollmentResolver;
import com.utn.tpi.roadmap.services.GateEvaluator;
import com.utn.tpi.roadmap.services.PrerequisiteService;
import com.utn.tpi.roadmap.services.SectionPrerequisiteService;
import com.utn.tpi.roadmap.services.RoadmapRef;
import com.utn.tpi.roadmap.services.UnitMaterialService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * HU-46 (T-46.1): material teórico por unidad, en una sola llamada a Courses.
 * Unitario con Mockito: desbloqueado, bloqueado, ausente, caída de Courses,
 * no matriculado y una sola llamada para varias unidades.
 */
@ExtendWith(MockitoExtension.class)
class UnitMaterialServiceTest {

    /** Nodos vigentes. */
    @Mock
    private NodeRepository nodes;

    /** Matrícula activa con fallback, simulada. */
    @Mock
    private EnrollmentResolver enrollmentResolver;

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
        service = new UnitMaterialService(nodes, enrollmentResolver, gate, materials,
                new TransactionTemplate(mock(PlatformTransactionManager.class)));
    }

    private UnitMaterialService service;

    /** Cohorte de la URL. */
    private final UUID courseCohortId = UUID.randomUUID();

    /** Roadmap principal de la cohorte. */
    private final UUID roadmapId = UUID.randomUUID();

    /** Roadmap que resolvió la ruta por curso. */
    private final RoadmapRef primary = RoadmapRef.primaryOf(courseCohortId, roadmapId);

    /** Alumno autenticado. */
    private final UUID studentId = UUID.randomUUID();

    /**
     * Unidad desbloqueada con material publicado: viaja título y URL.
     */
    @Test
    @DisplayName("unidad desbloqueada con material abrible expone título y URL")
    void unlockedUnitExposesOpenableMaterial() {
        UUID sectionId = UUID.randomUUID();
        NodeEntity node = linked(section("Unidad 1", 1, sectionId), UUID.randomUUID(), 1);
        enrolled();
        when(nodes.findLinkedContentByRoadmap(roadmapId)).thenReturn(List.of(node));
        when(prerequisites.isSatisfied(node.getId(), studentId)).thenReturn(true);
        when(materials.materialOf(eq(courseCohortId), anyCollection())).thenReturn(List.of(
                published(node.getContentId(), sectionId)));

        CourseMaterials result = service.materialsOf(primary, studentId);

        UnitMaterial item = result.units().get(0).materials().get(0);
        assertEquals("Unidad 1", result.units().get(0).name());
        assertEquals(node.getId(), item.nodeId());
        assertEquals("Guía", item.title());
        assertEquals("PUBLISHED", item.status());
        assertEquals("https://cdn/x", item.accessUrl());
    }

    /**
     * Unidad bloqueada: solo id y estado, y Courses no se consulta.
     */
    @Test
    @DisplayName("material bloqueado no revela título ni URL y no se pide a Courses")
    void lockedMaterialHidesTitleAndUrl() {
        NodeEntity node = linked(section("Unidad 2", 2, UUID.randomUUID()), UUID.randomUUID(), 1);
        enrolled();
        when(nodes.findLinkedContentByRoadmap(roadmapId)).thenReturn(List.of(node));
        when(prerequisites.isSatisfied(node.getId(), studentId)).thenReturn(false);

        UnitMaterial item = service.materialsOf(primary, studentId).units().get(0).materials().get(0);

        assertEquals(node.getId(), item.nodeId());
        assertEquals(node.getContentId(), item.contentId());
        assertEquals("LOCKED", item.status());
        assertNull(item.title());
        assertNull(item.type());
        assertNull(item.accessUrl());
        verify(materials, never()).materialOf(any(), any());
    }

    /**
     * Nodo apagado a mano: bloqueado aunque cumpla prerrequisitos.
     */
    @Test
    @DisplayName("nodo no disponible sale bloqueado")
    void unavailableNodeIsLocked() {
        NodeEntity node = linked(section("Unidad 1", 1, UUID.randomUUID()), UUID.randomUUID(), 1);
        node.setAvailable(false);
        enrolled();
        when(nodes.findLinkedContentByRoadmap(roadmapId)).thenReturn(List.of(node));

        UnitMaterial item = service.materialsOf(primary, studentId).units().get(0).materials().get(0);

        assertEquals("LOCKED", item.status());
        verify(materials, never()).materialOf(any(), any());
    }

    /**
     * Material que Courses no devuelve: not_available con el contentId.
     */
    @Test
    @DisplayName("material ausente en la respuesta de Courses queda NOT_AVAILABLE")
    void missingMaterialIsNotAvailable() {
        NodeEntity node = linked(section("Unidad 1", 1, UUID.randomUUID()), UUID.randomUUID(), 1);
        enrolled();
        when(nodes.findLinkedContentByRoadmap(roadmapId)).thenReturn(List.of(node));
        when(prerequisites.isSatisfied(node.getId(), studentId)).thenReturn(true);
        when(materials.materialOf(eq(courseCohortId), anyCollection())).thenReturn(List.of());

        UnitMaterial item = service.materialsOf(primary, studentId).units().get(0).materials().get(0);

        assertEquals(node.getId(), item.nodeId());
        assertEquals(node.getContentId(), item.contentId());
        assertEquals(MaterialPublicationStatus.NOT_AVAILABLE.name(), item.status());
        assertNull(item.accessUrl());
    }

    /**
     * Unidad manual sin sección de Courses: no hay a quién pedirle el material.
     */
    @Test
    @DisplayName("unidad sin sección de Courses sale NOT_AVAILABLE y no se consulta a Courses")
    void manualUnitWithoutCourseSectionIsNotAvailable() {
        NodeEntity node = linked(section("Unidad manual", 1, null), UUID.randomUUID(), 1);
        enrolled();
        when(nodes.findLinkedContentByRoadmap(roadmapId)).thenReturn(List.of(node));
        when(prerequisites.isSatisfied(node.getId(), studentId)).thenReturn(true);

        UnitMaterial item = service.materialsOf(primary, studentId).units().get(0).materials().get(0);

        assertEquals(node.getId(), item.nodeId());
        assertEquals(node.getContentId(), item.contentId());
        assertEquals(MaterialPublicationStatus.NOT_AVAILABLE.name(), item.status());
        assertNull(item.title());
        assertNull(item.accessUrl());
        verify(materials, never()).materialOf(any(), any());
    }

    /**
     * Courses caído: el material desbloqueado queda no disponible y no hay error.
     */
    @Test
    @DisplayName("Courses caído deja el material desbloqueado NOT_AVAILABLE, sin error")
    void coursesDownDegradesToNotAvailable() {
        NodeEntity node = linked(section("Unidad 1", 1, UUID.randomUUID()), UUID.randomUUID(), 1);
        enrolled();
        when(nodes.findLinkedContentByRoadmap(roadmapId)).thenReturn(List.of(node));
        when(prerequisites.isSatisfied(node.getId(), studentId)).thenReturn(true);
        when(materials.materialOf(eq(courseCohortId), anyCollection()))
                .thenThrow(new MaterialUnavailableException(new IllegalStateException("down")));

        UnitMaterial item = service.materialsOf(primary, studentId).units().get(0).materials().get(0);

        assertEquals(node.getId(), item.nodeId());
        assertEquals(node.getContentId(), item.contentId());
        assertEquals(MaterialPublicationStatus.NOT_AVAILABLE.name(), item.status());
        assertNull(item.title());
        assertNull(item.accessUrl());
    }

    /**
     * Alumno sin matrícula activa: 403 sin leer nodos ni llamar a Courses.
     */
    @Test
    @DisplayName("alumno no matriculado recibe 403")
    void notEnrolledIsForbidden() {
        when(enrollmentResolver.requireEnrolled(courseCohortId, studentId))
                .thenThrow(new ApiException(HttpStatus.FORBIDDEN, "student.not-enrolled", courseCohortId));

        ApiException ex = assertThrows(ApiException.class, () -> service.materialsOf(primary, studentId));

        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
        verify(nodes, never()).findLinkedContentByRoadmap(any());
        verify(materials, never()).materialOf(any(), any());
    }

    /**
     * Varias unidades (una bloqueada): UNA llamada con solo las desbloqueadas.
     */
    @Test
    @DisplayName("varias unidades se piden a Courses en una sola llamada")
    void severalUnitsUseASingleCall() {
        UUID s1 = UUID.randomUUID();
        UUID s2 = UUID.randomUUID();
        UUID s3 = UUID.randomUUID();
        NodeEntity n1 = linked(section("U1", 1, s1), UUID.randomUUID(), 1);
        NodeEntity n2 = linked(section("U2", 2, s2), UUID.randomUUID(), 1);
        NodeEntity n3 = linked(section("U3", 3, s3), UUID.randomUUID(), 1);
        enrolled();
        when(nodes.findLinkedContentByRoadmap(roadmapId)).thenReturn(List.of(n1, n2, n3));
        when(prerequisites.isSatisfied(n1.getId(), studentId)).thenReturn(true);
        when(prerequisites.isSatisfied(n2.getId(), studentId)).thenReturn(true);
        when(prerequisites.isSatisfied(n3.getId(), studentId)).thenReturn(false);
        when(materials.materialOf(eq(courseCohortId), anyCollection())).thenReturn(List.of(
                published(n1.getContentId(), s1), published(n2.getContentId(), s2)));

        CourseMaterials result = service.materialsOf(primary, studentId);

        verify(materials, times(1)).materialOf(courseCohortId, Set.of(s1, s2));
        assertEquals(3, result.units().size());
        assertEquals("LOCKED", result.units().get(2).materials().get(0).status());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void hiddenUnitOrAncestorNeverExposesOrFetchesMaterial(boolean hiddenAncestor) {
        SectionEntity unit = section("Unidad privada", 1, UUID.randomUUID());
        if (hiddenAncestor) {
            SectionEntity parent = section("Padre privado", 1, UUID.randomUUID());
            parent.setVisible(false);
            unit.setParentSection(parent);
        } else {
            unit.setVisible(false);
        }
        NodeEntity node = linked(unit, UUID.randomUUID(), 1);
        enrolled();
        when(nodes.findLinkedContentByRoadmap(roadmapId)).thenReturn(List.of(node));

        assertTrue(service.materialsOf(primary, studentId).units().isEmpty());

        verifyNoInteractions(materials, prerequisites);
    }

    @ParameterizedTest
    @ValueSource(strings = {"section_from", "section_until", "node_from", "node_until"})
    void closedLocalWindowHidesMetadataAndSkipsCourses(String boundary) {
        SectionEntity unit = section("Unidad 1", 1, UUID.randomUUID());
        NodeEntity node = linked(unit, UUID.randomUUID(), 1);
        Instant future = Instant.parse("2999-01-01T00:00:00Z");
        Instant past = Instant.parse("2000-01-01T00:00:00Z");
        switch (boundary) {
            case "section_from" -> unit.setAvailableFrom(future);
            case "section_until" -> unit.setAvailableUntil(past);
            case "node_from" -> node.setAvailableFrom(future);
            case "node_until" -> node.setAvailableUntil(past);
            default -> throw new IllegalArgumentException(boundary);
        }
        enrolled();
        when(nodes.findLinkedContentByRoadmap(roadmapId)).thenReturn(List.of(node));

        UnitMaterial item = service.materialsOf(primary, studentId).units().get(0).materials().get(0);

        assertEquals("LOCKED", item.status());
        assertEquals(node.getId(), item.nodeId());
        assertNull(item.title());
        assertNull(item.type());
        assertNull(item.accessUrl());
        assertNull(item.accessUrlExpiresAt());
        verifyNoInteractions(materials, prerequisites);
    }

    @Test
    void mixedListOnlyFetchesVisibleOpenUnitsAndKeepsClosedUnitsLocked() {
        UUID openSection = UUID.randomUUID();
        NodeEntity open = linked(section("Abierta", 1, openSection), UUID.randomUUID(), 1);
        open.getSection().setAvailableFrom(Instant.parse("2000-01-01T00:00:00Z"));
        open.setAvailableUntil(Instant.parse("2999-01-01T00:00:00Z"));
        NodeEntity hidden = linked(section("Oculta", 2, UUID.randomUUID()), UUID.randomUUID(), 1);
        hidden.getSection().setVisible(false);
        NodeEntity closed = linked(section("Cerrada", 3, UUID.randomUUID()), UUID.randomUUID(), 1);
        closed.setAvailableUntil(Instant.parse("2000-01-01T00:00:00Z"));
        enrolled();
        when(nodes.findLinkedContentByRoadmap(roadmapId)).thenReturn(List.of(open, hidden, closed));
        when(prerequisites.isSatisfied(open.getId(), studentId)).thenReturn(true);
        when(materials.materialOf(courseCohortId, Set.of(openSection)))
                .thenReturn(List.of(published(open.getContentId(), openSection)));

        CourseMaterials result = service.materialsOf(primary, studentId);

        assertEquals(List.of("Abierta", "Cerrada"), result.units().stream().map(unit -> unit.name()).toList());
        assertEquals("PUBLISHED", result.units().get(0).materials().get(0).status());
        assertEquals("LOCKED", result.units().get(1).materials().get(0).status());
        verify(materials, times(1)).materialOf(courseCohortId, Set.of(openSection));
        verify(materials, never()).cohortMaterialOf(any());
    }

    @Test
    void closedOwnUnitDoesNotFetchTheCohortCatalog() {
        SectionEntity unit = section("Unidad propia", 1, null);
        unit.getRoadmap().setSectionSource(SectionSource.OWN);
        unit.setAvailableFrom(Instant.parse("2999-01-01T00:00:00Z"));
        NodeEntity node = linked(unit, UUID.randomUUID(), 1);
        enrolled();
        when(nodes.findLinkedContentByRoadmap(roadmapId)).thenReturn(List.of(node));

        assertEquals("LOCKED", service.materialsOf(primary, studentId)
                .units().get(0).materials().get(0).status());

        verifyNoInteractions(materials);
    }

    /**
     * Arma la inscripción activa del alumno.
     */
    private void enrolled() {
        StudentCourseEntity entity = new StudentCourseEntity();
        entity.setCourseCohortId(courseCohortId);
        entity.setStudentId(studentId);
        entity.setActive(true);
        when(enrollmentResolver.requireEnrolled(courseCohortId, studentId)).thenReturn(entity);
    }

    /**
     * Arma una unidad anclada a una sección de Courses.
     * @param name nombre de la unidad
     * @param order posición en el roadmap
     * @param courseSectionId sección de Courses
     * @return la sección
     */
    private SectionEntity section(String name, int order, UUID courseSectionId) {
        RoadmapEntity roadmap = new RoadmapEntity();
        roadmap.setCourseCohortId(courseCohortId);
        SectionEntity section = new SectionEntity();
        ReflectionTestUtils.setField(section, "id", UUID.randomUUID());
        section.setRoadmap(roadmap);
        section.setName(name);
        section.setSortOrder(order);
        section.setCourseSectionId(courseSectionId);
        return section;
    }

    /**
     * Arma un nodo de contenido con material vinculado.
     * @param section unidad que lo contiene
     * @param contentId material vinculado
     * @param order posición en la unidad
     * @return el nodo
     */
    private NodeEntity linked(SectionEntity section, UUID contentId, int order) {
        NodeEntity node = new NodeEntity();
        ReflectionTestUtils.setField(node, "id", UUID.randomUUID());
        node.setSection(section);
        node.setType(NodeType.CONTENT);
        node.setName("Lectura");
        node.setSortOrder(order);
        node.setContentId(contentId);
        return node;
    }

    /**
     * Material publicado y abrible de Courses.
     * @param contentId material
     * @param sectionId sección de Courses
     * @return el material
     */
    private static CourseMaterial published(UUID contentId, UUID sectionId) {
        return new CourseMaterial(contentId, sectionId, "Guía", "FILE",
                MaterialPublicationStatus.PUBLISHED, "https://cdn/x", null);
    }
}
