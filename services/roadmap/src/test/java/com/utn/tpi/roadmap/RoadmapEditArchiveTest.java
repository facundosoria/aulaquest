package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.courses.CourseGroup;
import com.utn.tpi.roadmap.clients.courses.CourseGroupsClient;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.dtos.GraphDtos.NodeRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionRequest;
import com.utn.tpi.roadmap.entities.CompletedNodeEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.XpMovementEntity;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.models.ProgressScope;
import com.utn.tpi.roadmap.models.RankingOrder;
import com.utn.tpi.roadmap.repositories.BadgeRepository;
import com.utn.tpi.roadmap.entities.BadgeEntity;
import com.utn.tpi.roadmap.models.BadgeCriterion;
import com.utn.tpi.roadmap.models.BadgeOrigin;
import com.utn.tpi.roadmap.models.BadgeType;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.XpMovementRepository;
import com.utn.tpi.roadmap.services.GraphService;
import com.utn.tpi.roadmap.services.RoadmapRef;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.context.WebApplicationContext;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * T-57.2 (HU-57, DEC-017, DEC-005): renombrar, hacer principal, elegir el modo
 * de XP y archivar un roadmap por id. Autoriza contra el curso del roadmap;
 * el principal no se archiva; archivar es baja lógica y no toca el progreso.
 * Base real (Flyway en H2): cada caso usa su propio curso.
 */
@SpringBootTest
class RoadmapEditArchiveTest {

    /** Prefijo privado de la API. */
    private static final String API = "/api/roadmap";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private GraphService graphService;

    @Autowired
    private RoadmapRepository roadmaps;

    @Autowired
    private XpMovementRepository xpMovements;

    @Autowired
    private CompletedNodeRepository completedNodes;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private BadgeRepository badges;

    /** Dueño de la cohorte: solo {@link #professor} en {@link #course}. */
    @MockitoBean
    private CohortOwnershipClient ownership;

    @MockitoBean
    private CourseGroupsClient courseGroups;

    private MockMvc mvc;

    private final UUID course = UUID.randomUUID();

    private final UUID professor = UUID.randomUUID();

    private final UUID stranger = UUID.randomUUID();

    private UUID primaryId;

    private UUID secondaryId;

    private UUID secondarySection;

    /** Curso con su principal (nacido con la primera unidad) y un segundo roadmap con una unidad. */
    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        when(ownership.isOwner(professor, course)).thenReturn(true);
        RoadmapTestSupport.allowTestOrganization(ownership);
        when(courseGroups.groupsOf(course)).thenReturn(List.of());
        graphService.createSection(course, new SectionRequest("Unidad 1", 1));
        primaryId = roadmaps.findByCourseCohortIdAndPrimaryTrue(course).orElseThrow().getId();
        RoadmapEntity second = new RoadmapEntity();
        second.setCourseCohortId(course);
        second.setName("Práctico");
        secondaryId = roadmaps.saveAndFlush(second).getId();
        secondarySection = graphService.createSection(RoadmapRef.of(second), new SectionRequest("Ejercicios", 1)).id();
    }

    /** El profesor ajeno y el alumno reciben 403 en las dos rutas, sin cambios. */
    @Test
    void onlyTheOwnerOfTheCourseOfTheRoadmapEditsIt() throws Exception {
        for (RequestPostProcessor denied : new RequestPostProcessor[] {
            actingAs(Roles.COURSE_PROFESSOR, stranger), actingAs(Roles.STUDENT, stranger)}) {
            edit(secondaryId, "{\"name\":\"Otro\"}", denied).andExpect(status().isForbidden());
            archive(secondaryId, denied).andExpect(status().isForbidden());
        }
        assertEquals("Práctico", roadmaps.findById(secondaryId).orElseThrow().getName());
        edit(secondaryId, "{\"name\":\"Otro\"}", actingAs(Roles.ADMIN, UUID.randomUUID())).andExpect(status().isOk());
    }

    /** Roadmap inexistente: 404 en las dos rutas. */
    @Test
    void anUnknownRoadmapIsNotFound() throws Exception {
        UUID missing = UUID.randomUUID();
        edit(missing, "{\"name\":\"Otro\"}", owner())
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("El roadmap " + missing + " no existe."));
        archive(missing, owner()).andExpect(status().isNotFound());
    }

    /** Renombrar: único en el curso sin distinguir mayúsculas; el propio nombre con otras mayúsculas vale. */
    @Test
    void renamingKeepsTheNameUniqueInTheCourse() throws Exception {
        edit(secondaryId, "{\"name\":\"roadmap PRINCIPAL\"}", owner()).andExpect(status().isConflict());
        edit(secondaryId, "{\"name\":\"   \"}", owner()).andExpect(status().isBadRequest());
        edit(secondaryId, "{\"name\":\"PRÁCTICO\"}", owner())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("PRÁCTICO"))
                .andExpect(jsonPath("$.data.is_primary").value(false));
        edit(primaryId, "{\"name\":\"Teórico\"}", owner())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("Teórico"))
                .andExpect(jsonPath("$.data.is_primary").value(true));
    }

    /** PATCH progress_scope elige el modo de XP de T-17.3; un valor desconocido es 400. */
    @Test
    void theProgressScopeIsChosenWithPatch() throws Exception {
        edit(secondaryId, "{\"progress_scope\":\"ROADMAP\"}", owner())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.progress_scope").value("ROADMAP"))
                .andExpect(jsonPath("$.data.name").value("Práctico"));
        assertEquals(ProgressScope.ROADMAP, roadmaps.findById(secondaryId).orElseThrow().getProgressScope());
        edit(secondaryId, "{\"progress_scope\":\"COHORT\"}", owner()).andExpect(status().isBadRequest());
    }

    /** PATCH ranking_order elige el criterio de orden de T-45.11; un valor desconocido es 400. */
    @Test
    void theRankingOrderIsChosenWithPatch() throws Exception {
        edit(secondaryId, "{\"ranking_order\":\"SCORE\"}", owner())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.ranking_order").value("SCORE"))
                .andExpect(jsonPath("$.data.name").value("Práctico"));
        assertEquals(RankingOrder.SCORE, roadmaps.findById(secondaryId).orElseThrow().getRankingOrder());
        edit(secondaryId, "{\"ranking_order\":\"INVALID\"}", owner()).andExpect(status().isBadRequest());
    }

    /**
     * Cambio de principal en una transacción: el viejo deja de serlo, el índice
     * único no explota, la ruta por curso pasa a resolver el nuevo y el viejo
     * ya se puede archivar.
     */
    @Test
    void thePrimaryMovesToAnotherRoadmap() throws Exception {
        edit(secondaryId, "{\"is_primary\":true}", owner())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.is_primary").value(true));

        assertFalse(roadmaps.findById(primaryId).orElseThrow().isPrimary());
        assertEquals(secondaryId, roadmaps.findByCourseCohortIdAndPrimaryTrue(course).orElseThrow().getId());
        send(get(API + "/courses/" + course), owner())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.roadmap_id").value(secondaryId.toString()));
        send(get(API + "/courses/" + course + "/roadmaps"), owner())
                .andExpect(jsonPath("$.data[0].roadmap_id").value(secondaryId.toString()))
                .andExpect(jsonPath("$.data[1].is_primary").value(false));
        edit(secondaryId, "{\"is_primary\":true}", owner()).andExpect(status().isOk());
        archive(primaryId, owner()).andExpect(status().isNoContent());
    }

    /** El principal no se desmarca (400) ni se archiva (409): se elige otro. */
    @Test
    void thePrimaryIsNeitherUnsetNorArchived() throws Exception {
        edit(primaryId, "{\"is_primary\":false}", owner()).andExpect(status().isBadRequest());
        archive(primaryId, owner())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("El roadmap " + primaryId
                        + " es el principal del curso: elegí otro como principal antes de archivarlo."));
        assertTrue(roadmaps.findById(primaryId).orElseThrow().isPrimary());
    }

    /** Un roadmap archivado no se desarchiva: las insignias de sus nodos se retiran con él. */
    @Test
    void archivingRetiresTheBadgesOfItsNodes() throws Exception {
        UUID nodeId = graphService.createNode(secondarySection, new NodeRequest(NodeType.CONTENT,"Lectura",1,null,false,LivesPolicy.STANDARD,null,null,null,null,null,null,null,null,null,null,null,null,null,null,null, null, null, null)).id();
        BadgeEntity badge = new BadgeEntity();
        badge.setCourseCohortId(course);
        badge.setOrigin(BadgeOrigin.TEACHER);
        badge.setType(BadgeType.PER_NODE);
        badge.setName("Insignia-" + UUID.randomUUID());
        badge.setCriterion(BadgeCriterion.SPECIFIC_MANDATORY_NODE);
        badge.setNodeId(nodeId);
        badge.setIconCode("generic_star");
        UUID badgeId = badges.saveAndFlush(badge).getId();

        archive(secondaryId, owner()).andExpect(status().isNoContent());

        assertTrue(badges.findById(badgeId).isEmpty());
    }

    /**
     * Archivar: el roadmap deja de verse (404 para todos, fuera de la lista), su
     * nombre se puede reusar y el progreso de los alumnos sigue en la base (DEC-005).
     */
    @Test
    void archivingHidesTheRoadmapAndKeepsTheProgress() throws Exception {
        UUID student = UUID.randomUUID();
        UUID nodeId = graphService.createNode(secondarySection, new NodeRequest(NodeType.CONTENT,"Lectura",1,null,false,LivesPolicy.STANDARD,null,null,null,null,null,null,null,null,null,null,null,null,null,null,null, null, null, null)).id();
        completedNodes.save(CompletedNodeEntity.builder().studentId(student).nodeId(nodeId).build());
        xpMovements.save(XpMovementEntity.builder().eventId(UUID.randomUUID()).courseCohortId(course)
                .studentId(student).challengeId(UUID.randomUUID()).sectionId(secondarySection)
                .roadmapId(secondaryId).xp(120).recordedAt(Instant.now()).build());

        archive(secondaryId, owner()).andExpect(status().isNoContent());

        for (RequestPostProcessor viewer : new RequestPostProcessor[] {owner(), actingAs(Roles.STUDENT, student)}) {
            send(get(API + "/roadmaps/" + secondaryId), viewer).andExpect(status().isNotFound());
        }
        archive(secondaryId, owner()).andExpect(status().isNotFound());
        edit(secondaryId, "{\"name\":\"Otro\"}", owner()).andExpect(status().isNotFound());
        send(get(API + "/courses/" + course + "/roadmaps"), owner())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].roadmap_id").value(primaryId.toString()));
        assertEquals(1, count("SELECT count(*) FROM completed_node WHERE node_id = ? AND deleted_at IS NULL",
                nodeId));
        assertEquals(1, count("SELECT count(*) FROM xp_movement WHERE roadmap_id = ? AND deleted_at IS NULL",
                secondaryId));
        assertEquals(1, count("SELECT count(*) FROM roadmap WHERE id = ? AND deleted_at IS NOT NULL", secondaryId));
        assertEquals(1, count("SELECT count(*) FROM node WHERE id = ? AND deleted_at IS NOT NULL", nodeId));

        send(settings("{\"multiple_roadmaps_allowed\":true}"), owner()).andExpect(status().isOk());
        send(post(API + "/courses/" + course + "/roadmaps").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Práctico\"}"), owner()).andExpect(status().isCreated());
    }

    /** Curso archivado en Courses: editar y archivar son 409 course.archived. */
    @Test
    void anArchivedCourseIsReadOnly() throws Exception {
        for (UUID id : new UUID[] {primaryId, secondaryId}) {
            RoadmapEntity roadmap = roadmaps.findById(id).orElseThrow();
            roadmap.setArchived(true);
            roadmaps.saveAndFlush(roadmap);
        }

        edit(secondaryId, "{\"name\":\"Otro\"}", owner()).andExpect(status().isConflict());
        archive(secondaryId, owner()).andExpect(status().isConflict());
    }

    /** Courses no debe mantener ocupada una conexión durante el archivado. */
    @Test
    void archiveAsksCoursesOutsideTheTransaction() throws Exception {
        AtomicBoolean inTransaction = new AtomicBoolean(true);
        when(courseGroups.groupsOf(course)).thenAnswer(invocation -> {
            inTransaction.set(TransactionSynchronizationManager.isActualTransactionActive());
            return List.of();
        });

        archive(secondaryId, owner()).andExpect(status().isNoContent());
        assertFalse(inTransaction.get());
    }

    /** El archivado no empeora la cobertura de una comisión ya descubierta. */
    @Test
    void archiveAllowsAnAlreadyUncoveredGroup() throws Exception {
        UUID groupA = UUID.randomUUID();
        UUID groupB = UUID.randomUUID();
        when(courseGroups.groupsOf(course)).thenReturn(List.of(
                new CourseGroup(groupA, "2W1"), new CourseGroup(groupB, "2W2")));
        RoadmapEntity primary = roadmaps.findWithGroupsById(primaryId).orElseThrow();
        primary.setVisibleToAll(false);
        primary.getGroupIds().add(groupA);
        roadmaps.saveAndFlush(primary);
        RoadmapEntity secondary = roadmaps.findWithGroupsById(secondaryId).orElseThrow();
        secondary.setVisibleToAll(false);
        secondary.getGroupIds().add(groupA);
        roadmaps.saveAndFlush(secondary);

        archive(secondaryId, owner()).andExpect(status().isNoContent());
    }

    private ResultActions edit(UUID roadmapId, String body, RequestPostProcessor actor) throws Exception {
        return send(patch(API + "/roadmaps/" + roadmapId).contentType(MediaType.APPLICATION_JSON).content(body),
                actor);
    }

    private ResultActions archive(UUID roadmapId, RequestPostProcessor actor) throws Exception {
        return send(post(API + "/roadmaps/" + roadmapId + "/archive"), actor);
    }

    private MockHttpServletRequestBuilder settings(String body) {
        return put(API + "/courses/" + course + "/settings").contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private ResultActions send(MockHttpServletRequestBuilder request, RequestPostProcessor actor) throws Exception {
        return mvc.perform(request.with(actor));
    }

    private int count(String sql, UUID id) {
        return jdbc.queryForObject(sql, Integer.class, id);
    }

    private RequestPostProcessor owner() {
        return actingAs(Roles.COURSE_PROFESSOR, professor);
    }

    private static RequestPostProcessor actingAs(String role, UUID userId) {
        return RoadmapTestSupport.actingAs(role, userId);
    }
}
