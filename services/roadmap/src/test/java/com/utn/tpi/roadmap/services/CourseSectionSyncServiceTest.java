package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.clients.courses.CatalogUnavailableException;
import com.utn.tpi.roadmap.clients.courses.CourseMaterial;
import com.utn.tpi.roadmap.clients.courses.CourseSection;
import com.utn.tpi.roadmap.clients.courses.CourseSectionsClient;
import com.utn.tpi.roadmap.clients.courses.CoursesMaterialClient;
import com.utn.tpi.roadmap.clients.courses.MaterialPublicationStatus;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.entities.CompletedNodeEntity;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.entities.XpMovementEntity;
import com.utn.tpi.roadmap.models.Biome;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.models.SectionSource;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import com.utn.tpi.roadmap.repositories.XpMovementRepository;
import com.utn.tpi.roadmap.services.CourseSectionSyncService.SyncSummary;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * HU-36 (T-36.3, T-36.5, T-36.8): reconciliación por {@code course_section_id},
 * baja lógica que conserva el progreso, error explícito sin cambios y una sola
 * llamada a Courses por sincronización.
 */
@SpringBootTest
class CourseSectionSyncServiceTest {

    /** Servicio bajo prueba. */
    @Autowired
    private CourseSectionSyncService syncService;

    /** Roadmaps. */
    @Autowired
    private RoadmapRepository roadmaps;

    /** Secciones. */
    @Autowired
    private SectionRepository sections;

    /** Nodos. */
    @Autowired
    private NodeRepository nodes;

    /** Nodos superados. */
    @Autowired
    private CompletedNodeRepository completedNodes;

    /** Movimientos de XP, para comprobar que la baja no los toca. */
    @Autowired
    private XpMovementRepository movements;

    /** Listado de secciones de Courses, simulado. */
    @MockitoBean
    private CourseSectionsClient courseSections;

    /** Lote de actividades de Courses, simulado; solo importa su orden. */
    @MockitoBean
    private CoursesMaterialClient courseActivities;

    /**
     * Crea las unidades que faltan, una sola llamada por corrida, e idempotente.
     */
    @Test
    void syncCreatesUnitsOnceAndIsIdempotent() {
        UUID courseId = UUID.randomUUID();
        when(courseSections.sectionsOf(courseId)).thenReturn(List.of(
                new CourseSection(UUID.randomUUID(), "Unidad 1", 1),
                new CourseSection(UUID.randomUUID(), "Unidad 2", 2)));

        SyncSummary first = syncService.sync(courseId);

        assertEquals(2, first.created());
        assertEquals(2, first.remote());
        verify(courseSections, times(1)).sectionsOf(courseId);

        SyncSummary second = syncService.sync(courseId);

        assertEquals(0, second.created());
        assertEquals(0, second.renamed());
        assertEquals(0, second.reordered());
        assertEquals(0, second.removed());
        assertEquals(2, activeSections(courseId).size());
        verify(courseSections, times(2)).sectionsOf(courseId);
    }

    /**
     * Renombrar y reordenar una unidad no toca sus nodos ni el progreso.
     */
    @Test
    void renameReordersAndKeepsNodes() {
        UUID courseId = UUID.randomUUID();
        UUID courseSectionId = UUID.randomUUID();
        when(courseSections.sectionsOf(courseId))
                .thenReturn(List.of(new CourseSection(courseSectionId, "Unidad 1", 1)));
        syncService.sync(courseId);

        SectionEntity section = activeSections(courseId).get(0);
        NodeEntity node = newNode(section, 1);
        nodes.save(node);
        UUID studentId = UUID.randomUUID();
        completedNodes.save(CompletedNodeEntity.builder().studentId(studentId).nodeId(node.getId()).build());

        when(courseSections.sectionsOf(courseId))
                .thenReturn(List.of(new CourseSection(courseSectionId, "Unidad 1 renovada", 3)));
        SyncSummary summary = syncService.sync(courseId);

        assertEquals(1, summary.renamed());
        assertEquals(1, summary.reordered());
        SectionEntity renamed = activeSections(courseId).get(0);
        assertEquals("Unidad 1 renovada", renamed.getName());
        assertEquals(4, renamed.getSortOrder());
        assertTrue(nodes.findById(node.getId()).isPresent());
        assertTrue(completedNodes.existsByStudentIdAndNodeId(studentId, node.getId()));
    }

    /**
     * El bioma lo elige el profesor en el editor (RF-CUR-04), no Courses: la
     * sincronización crea las unidades sin bioma y al renombrar o reordenar no lo pisa.
     */
    @Test
    void syncNeverOverwritesTheBiomeChosenInTheEditor() {
        UUID courseId = UUID.randomUUID();
        UUID courseSectionId = UUID.randomUUID();
        when(courseSections.sectionsOf(courseId))
                .thenReturn(List.of(new CourseSection(courseSectionId, "Unidad 1", 1)));
        syncService.sync(courseId);

        SectionEntity created = activeSections(courseId).get(0);
        assertNull(created.getBiome());
        created.setBiome(Biome.SPACE);
        sections.save(created);

        when(courseSections.sectionsOf(courseId))
                .thenReturn(List.of(new CourseSection(courseSectionId, "Unidad 1 renovada", 3)));
        syncService.sync(courseId);

        SectionEntity renamed = activeSections(courseId).get(0);
        assertEquals("Unidad 1 renovada", renamed.getName());
        assertEquals(Biome.SPACE, renamed.getBiome());
    }

    /**
     * Una sección que desaparece de Courses da de baja la unidad, sus nodos y
     * aristas, conservando el progreso del alumno (HU-17/G10-E1).
     */
    @Test
    void missingRemoteSectionSoftDeletesUnitAndKeepsProgress() {
        UUID courseId = UUID.randomUUID();
        UUID keptSectionId = UUID.randomUUID();
        UUID removedSectionId = UUID.randomUUID();
        when(courseSections.sectionsOf(courseId))
                .thenReturn(List.of(
                        new CourseSection(keptSectionId, "Unidad 1", 1),
                        new CourseSection(removedSectionId, "Unidad 2", 2)));
        syncService.sync(courseId);

        SectionEntity removed = activeSections(courseId).stream()
                .filter(section -> removedSectionId.equals(section.getCourseSectionId()))
                .findFirst().orElseThrow();
        UUID sectionId = removed.getId();
        NodeEntity node = newNode(removed, 1);
        nodes.save(node);
        UUID studentId = UUID.randomUUID();
        completedNodes.save(CompletedNodeEntity.builder().studentId(studentId).nodeId(node.getId()).build());
        UUID eventId = UUID.randomUUID();
        movements.save(XpMovementEntity.builder().eventId(eventId).courseCohortId(courseId).studentId(studentId)
                .challengeId(UUID.randomUUID()).sectionId(sectionId).xp(10L).build());

        when(courseSections.sectionsOf(courseId))
                .thenReturn(List.of(new CourseSection(keptSectionId, "Unidad 1", 1)));
        SyncSummary summary = syncService.sync(courseId);

        assertEquals(1, summary.removed());
        assertEquals(1, activeSections(courseId).size());
        assertFalse(sections.findById(sectionId).isPresent());
        assertFalse(nodes.findById(node.getId()).isPresent());
        assertTrue(completedNodes.existsByStudentIdAndNodeId(studentId, node.getId()));
        assertTrue(movements.existsByEventId(eventId));
        UUID roadmapId = roadmaps.findByCourseCohortIdAndPrimaryTrue(courseId).orElseThrow().getId();
        assertFalse(sections.findDeletedByRoadmapAndCourseSectionId(roadmapId, removedSectionId).isEmpty());
    }

    /**
     * HU-17: una sección que reaparece reactiva su unidad, nodos y progreso en
     * lugar de crear una unidad nueva.
     */
    @Test
    void returnedSectionReactivatesItsUnitWithProgress() {
        UUID courseId = UUID.randomUUID();
        UUID keptSectionId = UUID.randomUUID();
        UUID returnedSectionId = UUID.randomUUID();
        when(courseSections.sectionsOf(courseId))
                .thenReturn(List.of(
                        new CourseSection(keptSectionId, "Unidad 1", 1),
                        new CourseSection(returnedSectionId, "Unidad 2", 2)));
        syncService.sync(courseId);

        SectionEntity returned = activeSections(courseId).stream()
                .filter(section -> returnedSectionId.equals(section.getCourseSectionId()))
                .findFirst().orElseThrow();
        UUID sectionId = returned.getId();
        NodeEntity node = newNode(returned, 1);
        nodes.save(node);
        UUID studentId = UUID.randomUUID();
        completedNodes.save(CompletedNodeEntity.builder().studentId(studentId).nodeId(node.getId()).build());

        when(courseSections.sectionsOf(courseId))
                .thenReturn(List.of(new CourseSection(keptSectionId, "Unidad 1", 1)));
        assertEquals(1, syncService.sync(courseId).removed());

        when(courseSections.sectionsOf(courseId))
                .thenReturn(List.of(
                        new CourseSection(keptSectionId, "Unidad 1", 1),
                        new CourseSection(returnedSectionId, "Unidad 2", 2)));
        SyncSummary reactivated = syncService.sync(courseId);

        assertEquals(0, reactivated.created());
        assertEquals(2, activeSections(courseId).size());
        assertTrue(sections.findById(sectionId).isPresent());
        assertTrue(nodes.findById(node.getId()).isPresent());
        assertTrue(completedNodes.existsByStudentIdAndNodeId(studentId, node.getId()));
    }

    /**
     * T-36.7: una lista vacía de Courses (200 sin secciones) no da de baja
     * nada por seguridad, aunque el mismo sectionId ya haya vuelto antes.
     */
    @Test
    void emptyCatalogDoesNotDeletePreviouslyLinkedUnit() {
        UUID courseId = UUID.randomUUID();
        UUID courseSectionId = UUID.randomUUID();
        when(courseSections.sectionsOf(courseId))
                .thenReturn(List.of(new CourseSection(courseSectionId, "Unidad 1", 1)));
        syncService.sync(courseId);

        when(courseSections.sectionsOf(courseId)).thenReturn(List.of());
        SyncSummary summary = syncService.sync(courseId);
        assertEquals(0, summary.removed());
        assertEquals(1, activeSections(courseId).size());

        when(courseSections.sectionsOf(courseId))
                .thenReturn(List.of(new CourseSection(courseSectionId, "Unidad 1", 1)));
        SyncSummary again = syncService.sync(courseId);

        assertEquals(0, again.created());
        assertEquals(1, activeSections(courseId).size());
    }

    /**
     * T-10.1 §3.5: el order_index de la actividad se refleja en el sort_order
     * del nodo vinculado por content_id; los nodos no vinculados no se tocan.
     */
    @Test
    void activityOrderIndexReordersOnlyLinkedNodes() {
        UUID courseId = UUID.randomUUID();
        UUID courseSectionId = UUID.randomUUID();
        when(courseSections.sectionsOf(courseId))
                .thenReturn(List.of(new CourseSection(courseSectionId, "Unidad 1", 1)));
        syncService.sync(courseId);

        SectionEntity section = activeSections(courseId).get(0);
        UUID activityId = UUID.randomUUID();
        NodeEntity linked = newNode(section, 5);
        linked.setType(NodeType.CONTENT);
        linked.setChallengeId(null);
        linked.setContentId(activityId);
        nodes.save(linked);
        NodeEntity other = newNode(section, 4);
        nodes.save(other);

        when(courseActivities.materialOf(courseId, List.of(courseSectionId)))
                .thenReturn(List.of(new CourseMaterial(activityId, courseSectionId, 2, "Guía", "FILE",
                        MaterialPublicationStatus.PUBLISHED, "https://cdn/x", null)));
        syncService.sync(courseId);

        assertEquals(3, nodes.findById(linked.getId()).orElseThrow().getSortOrder());
        assertEquals(4, nodes.findById(other.getId()).orElseThrow().getSortOrder());
    }

    /**
     * Courses caído: 503 explícito y el roadmap no cambia.
     */
    @Test
    void coursesDownLeavesRoadmapUntouched() {
        UUID courseId = UUID.randomUUID();
        when(courseSections.sectionsOf(courseId))
                .thenReturn(List.of(new CourseSection(UUID.randomUUID(), "Unidad 1", 1)));
        syncService.sync(courseId);
        List<SectionEntity> before = activeSections(courseId);

        when(courseSections.sectionsOf(courseId))
                .thenThrow(new CatalogUnavailableException(new IllegalStateException("down")));

        assertThrows(CatalogUnavailableException.class, () -> syncService.sync(courseId));
        assertEquals(before.size(), activeSections(courseId).size());
    }

    /**
     * Cohorte archivada: 409 sin consultar Courses.
     */
    @Test
    void archivedCohortIsRejected() {
        UUID courseId = UUID.randomUUID();
        RoadmapEntity roadmap = new RoadmapEntity();
        roadmap.setCourseCohortId(courseId);
        roadmap.setPrimary(true);
        roadmap.setArchived(true);
        roadmaps.save(roadmap);

        assertThrows(ApiException.class, () -> syncService.sync(courseId));
        verify(courseSections, never()).sectionsOf(courseId);
    }

    /**
     * T-36.8: 20 secciones se sincronizan en una sola llamada a Courses y bien
     * por debajo de 500 ms. Deja el entorno en el log.
     */
    @Test
    void twentySectionsSyncInOneCallUnderHalfSecond() {
        UUID warmUp = UUID.randomUUID();
        when(courseSections.sectionsOf(warmUp))
                .thenReturn(List.of(new CourseSection(UUID.randomUUID(), "Calentamiento", 1)));
        syncService.sync(warmUp);

        UUID courseId = UUID.randomUUID();
        when(courseSections.sectionsOf(courseId)).thenReturn(twentySections());
        long start = System.nanoTime();
        SyncSummary summary = syncService.sync(courseId);
        long elapsedMillis = (System.nanoTime() - start) / 1_000_000;

        org.slf4j.LoggerFactory.getLogger(CourseSectionSyncServiceTest.class).info(
                "HU-36: 20 secciones sincronizadas en {} ms (java {}, os {}, {} cpus)",
                elapsedMillis, System.getProperty("java.version"), System.getProperty("os.name"),
                Runtime.getRuntime().availableProcessors());
        assertEquals(20, summary.created());
        verify(courseSections, times(1)).sectionsOf(courseId);
        assertTrue(elapsedMillis < 500, "20 secciones tardaron " + elapsedMillis + " ms (>= 500 ms)");
    }

    /**
     * HT-19, T-19.3 (CA3): en un curso con un roadmap que usa secciones de
     * Courses y otro con secciones propias, el sync solo toca el primero.
     */
    @Test
    void syncOnlyTouchesTheRoadmapsThatUseCourseSections() {
        UUID courseId = UUID.randomUUID();
        UUID firstSectionId = UUID.randomUUID();
        when(courseSections.sectionsOf(courseId))
                .thenReturn(List.of(new CourseSection(firstSectionId, "Unidad 1", 1)));
        syncService.sync(courseId);

        RoadmapEntity own = new RoadmapEntity();
        own.setCourseCohortId(courseId);
        own.setName("Roadmap propio");
        own.setSectionSource(SectionSource.OWN);
        roadmaps.save(own);
        SectionEntity ownUnit = new SectionEntity();
        ownUnit.setRoadmap(own);
        ownUnit.setName("Mi unidad");
        ownUnit.setSortOrder(1);
        UUID ownUnitId = sections.save(ownUnit).getId();

        when(courseSections.sectionsOf(courseId)).thenReturn(List.of(
                new CourseSection(firstSectionId, "Unidad 1", 1),
                new CourseSection(UUID.randomUUID(), "Unidad 2", 2)));
        SyncSummary summary = syncService.sync(courseId);

        // El roadmap de Courses recibe la unidad nueva; el propio no se toca.
        assertEquals(1, summary.created());
        assertEquals(2, activeSections(courseId).size());
        List<SectionEntity> ownSections = sections.findByRoadmapOrderBySortOrderAsc(own);
        assertEquals(1, ownSections.size());
        assertEquals(ownUnitId, ownSections.get(0).getId());
        assertEquals("Mi unidad", ownSections.get(0).getName());
        assertNull(ownSections.get(0).getCourseSectionId());
    }

    private List<CourseSection> twentySections() {
        List<CourseSection> remote = new ArrayList<>();
        for (int i = 1; i <= 20; i++) {
            remote.add(new CourseSection(UUID.randomUUID(), "Unidad " + i, i));
        }
        return remote;
    }

    private List<SectionEntity> activeSections(UUID courseId) {
        RoadmapEntity roadmap = roadmaps.findByCourseCohortIdAndPrimaryTrue(courseId).orElseThrow();
        return sections.findByRoadmapOrderBySortOrderAsc(roadmap);
    }

    private static NodeEntity newNode(SectionEntity section, int sortOrder) {
        NodeEntity node = new NodeEntity();
        node.setSection(section);
        node.setType(NodeType.PRACTICAL_CHALLENGE);
        node.setName("nodo-" + UUID.randomUUID());
        node.setSortOrder(sortOrder);
        node.setChallengeId(UUID.randomUUID());
        return node;
    }
}
