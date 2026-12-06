package com.utn.tpi.roadmap;

import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.courses.CourseGroup;
import com.utn.tpi.roadmap.clients.courses.CourseGroupsClient;
import com.utn.tpi.roadmap.clients.courses.CourseSection;
import com.utn.tpi.roadmap.clients.courses.GroupsUnavailableException;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionRequest;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.models.SectionSource;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import com.utn.tpi.roadmap.services.CourseSectionsReconciliationService;
import com.utn.tpi.roadmap.services.GraphService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.context.WebApplicationContext;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.empty;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * T-57.1 (HU-57, DEC-017): habilitar varios roadmaps en un curso, listarlos y
 * crearlos. Solo ADMIN, GESTOR o el profesor dueño del curso; con el ajuste
 * apagado, un segundo roadmap es 409; el nombre es único en el curso sin
 * distinguir mayúsculas. T-61.1 (HU-61): las comisiones que ven cada roadmap.
 * Base real (Flyway en H2): cada caso usa su curso.
 */
@SpringBootTest
class RoadmapManagementTest {

    /** Prefijo privado de la API. */
    private static final String API = "/api/roadmap";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private GraphService graphService;

    @Autowired
    private RoadmapRepository roadmaps;

    @Autowired
    private SectionRepository sections;

    @Autowired
    private CourseSectionsReconciliationService reconciliation;

    /** Dueño de la cohorte: solo {@link #professor} en {@link #course}. */
    @MockitoBean
    private CohortOwnershipClient ownership;

    /** Comisiones de Courses: {@link #groupA} y {@link #groupB} en {@link #course} (T-61.1). */
    @MockitoBean
    private CourseGroupsClient courseGroups;

    private MockMvc mvc;

    private final UUID course = UUID.randomUUID();

    private final UUID groupA = UUID.randomUUID();

    private final UUID groupB = UUID.randomUUID();

    private final UUID professor = UUID.randomUUID();

    private final UUID stranger = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        when(ownership.isOwner(professor, course)).thenReturn(true);
        RoadmapTestSupport.allowTestOrganization(ownership);
        when(courseGroups.groupsOf(course))
                .thenReturn(List.of(new CourseGroup(groupA, "2W1"), new CourseGroup(groupB, "2W2")));
    }

    /** El ajuste se guarda y se devuelve; apagado de nuevo, también. */
    @Test
    void theOwnerTurnsMultipleRoadmapsOnAndOff() throws Exception {
        settings(true, owner())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.course_id").value(course.toString()))
                .andExpect(jsonPath("$.data.multiple_roadmaps_allowed").value(true));
        settings(false, owner())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.multiple_roadmaps_allowed").value(false));
        settings(true, actingAs(Roles.ADMIN, UUID.randomUUID())).andExpect(status().isOk());
        settings(true, actingAs(Roles.GESTOR, UUID.randomUUID())).andExpect(status().isOk());
    }

    /** La lectura devuelve apagado si nunca se guardó y el valor vigente después. */
    @Test
    void theOwnerReadsTheSettingOffByDefaultAndAfterSaving() throws Exception {
        readSettings(owner())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.course_id").value(course.toString()))
                .andExpect(jsonPath("$.data.multiple_roadmaps_allowed").value(false));
        settings(true, owner()).andExpect(status().isOk());
        readSettings(owner()).andExpect(jsonPath("$.data.multiple_roadmaps_allowed").value(true));
        readSettings(actingAs(Roles.ADMIN, UUID.randomUUID())).andExpect(status().isOk());
        readSettings(actingAs(Roles.GESTOR, UUID.randomUUID())).andExpect(status().isOk());
    }

    /** El profesor ajeno y el alumno reciben 403 en cada ruta por curso, sin cambios. */
    @Test
    void onlyTheOwnerManagesTheRoadmapsOfTheCourse() throws Exception {
        for (RequestPostProcessor denied : new RequestPostProcessor[] {
            actingAs(Roles.COURSE_PROFESSOR, stranger), actingAs(Roles.STUDENT, stranger)}) {
            settings(true, denied).andExpect(status().isForbidden());
            readSettings(denied).andExpect(status().isForbidden());
            send(get(API + "/courses/" + course + "/roadmaps"), denied).andExpect(status().isForbidden());
            create("Práctico", denied).andExpect(status().isForbidden());
        }
        assertEquals(0, roadmaps.findAllByCourseCohortId(course).size());
    }

    /** El primer roadmap de un curso vacío queda principal, aun con el ajuste apagado. */
    @Test
    void theFirstRoadmapOfACourseIsThePrimary() throws Exception {
        create("Teórico", owner())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.name").value("Teórico"))
                .andExpect(jsonPath("$.data.is_primary").value(true))
                .andExpect(jsonPath("$.data.progress_scope").value("COURSE"))
                .andExpect(jsonPath("$.data.section_source").value("COURSE"))
                .andExpect(jsonPath("$.data.archived").value(false))
                .andExpect(jsonPath("$.data.course_id").value(course.toString()));
    }

    /** Crear por POST y luego sincronizar conserva el único roadmap principal y sus unidades. */
    @Test
    void syncingAfterPostCreationUsesTheExistingPrimary() throws Exception {
        UUID primaryId = createdRoadmap("Primero");
        UUID sectionId = UUID.randomUUID();

        reconciliation.reconcile(course, List.of(new CourseSection(sectionId, "Unidad inicial", 0)));

        assertEquals(1, roadmaps.findAllByCourseCohortId(course).size());
        assertEquals(sectionId, sections.findByRoadmapOrderBySortOrderAsc(roadmaps.findById(primaryId).orElseThrow())
                .getFirst().getCourseSectionId());
    }

    /** Sin roadmaps, sincronizar secciones sigue creando uno y solo uno, que es principal. */
    @Test
    void syncingSectionsFirstCreatesExactlyOnePrimary() {
        reconciliation.reconcile(course, List.of(new CourseSection(UUID.randomUUID(), "Unidad inicial", 0)));

        List<RoadmapEntity> created = roadmaps.findAllByCourseCohortId(course);
        assertEquals(1, created.size());
        assertTrue(created.getFirst().isPrimary());
    }

    /** T-19.3: el sync actualiza todos los roadmaps con origen COURSE, no solo el principal. */
    @Test
    void syncUpdatesPrimaryAndExtraCourseRoadmaps() throws Exception {
        UUID primaryId = createdRoadmap("Principal");
        settings(true, owner());
        UUID extraId = createdRoadmap("Extra");
        UUID sectionId = UUID.randomUUID();

        reconciliation.reconcile(course, List.of(new CourseSection(sectionId, "Unidad inicial", 0)));

        assertEquals(sectionId, sections.findByRoadmapOrderBySortOrderAsc(roadmaps.findById(primaryId).orElseThrow())
                .getFirst().getCourseSectionId());
        assertEquals(sectionId, sections.findByRoadmapOrderBySortOrderAsc(roadmaps.findById(extraId).orElseThrow())
                .getFirst().getCourseSectionId());
    }

    /** T-19.3: el sync no modifica unidades propias (OWN). */
    @Test
    void syncLeavesOwnExtraRoadmapUntouched() throws Exception {
        createdRoadmap("Principal");
        settings(true, owner());
        String body = create("Propio", SectionSource.OWN, owner())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.section_source").value("OWN"))
                .andReturn().getResponse().getContentAsString();
        UUID ownId = UUID.fromString(JsonPath.read(body, "$.data.roadmap_id"));
        RoadmapEntity ownRoadmap = roadmaps.findById(ownId).orElseThrow();
        assertTrue(sections.findByRoadmapOrderBySortOrderAsc(ownRoadmap).isEmpty());

        reconciliation.reconcile(course, List.of(new CourseSection(UUID.randomUUID(), "Unidad inicial", 0)));

        assertTrue(sections.findByRoadmapOrderBySortOrderAsc(ownRoadmap).isEmpty());
    }

    /** Clonar un roadmap como OWN conserva la copia, que queda fuera del sync aunque retenga anclas. */
    @Test
    void cloneAsOwnIsIndependentFromCourseSync() throws Exception {
        UUID primaryId = createdRoadmap("Principal");
        settings(true, owner());
        UUID sectionId = UUID.randomUUID();
        reconciliation.reconcile(course, List.of(new CourseSection(sectionId, "Unidad anclada", 0)));

        String cloned = send(post(API + "/roadmaps/" + primaryId + "/clone")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"target_course_id\":\"" + course + "\",\"name\":\"Propio clonado\","
                        + "\"section_source\":\"OWN\"}"), owner())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.section_source").value("OWN"))
                .andReturn().getResponse().getContentAsString();
        UUID ownId = UUID.fromString(JsonPath.read(cloned, "$.data.roadmap_id"));
        RoadmapEntity own = roadmaps.findById(ownId).orElseThrow();
        assertEquals(sectionId, sections.findByRoadmapOrderBySortOrderAsc(own).getFirst().getCourseSectionId());

        UUID nextSection = UUID.randomUUID();
        reconciliation.reconcile(course, List.of(new CourseSection(sectionId, "Unidad anclada", 0),
                new CourseSection(nextSection, "Nueva unidad", 1)));

        assertEquals(1, sections.findByRoadmapOrderBySortOrderAsc(own).size());
        assertEquals(2, sections.findByRoadmapOrderBySortOrderAsc(roadmaps.findById(primaryId).orElseThrow()).size());
    }

    /** PATCH pone un extra fuera del sync; pasar a COURSE lo reintegra en la reconciliación siguiente. */
    @Test
    void patchSectionSourceControlsWhetherSyncReconcilesExtraRoadmap() throws Exception {
        UUID primaryId = createdRoadmap("Principal");
        settings(true, owner());
        UUID extraId = createdRoadmap("Extra");
        UUID first = UUID.randomUUID();
        reconciliation.reconcile(course, List.of(new CourseSection(first, "Inicial", 0)));

        patchSource(extraId, "OWN").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.section_source").value("OWN"));
        UUID ignored = UUID.randomUUID();
        reconciliation.reconcile(course, List.of(new CourseSection(first, "Inicial", 0),
                new CourseSection(ignored, "Ignorada", 1)));
        assertEquals(1, sections.findByRoadmapOrderBySortOrderAsc(roadmaps.findById(extraId).orElseThrow()).size());

        patchSource(extraId, "COURSE").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.section_source").value("COURSE"));
        UUID reconciled = UUID.randomUUID();
        reconciliation.reconcile(course, List.of(new CourseSection(first, "Inicial", 0),
                new CourseSection(ignored, "Ignorada", 1), new CourseSection(reconciled, "Reconciliada", 2)));
        assertEquals(3, sections.findByRoadmapOrderBySortOrderAsc(roadmaps.findById(extraId).orElseThrow()).size());
        assertEquals(3, sections.findByRoadmapOrderBySortOrderAsc(roadmaps.findById(primaryId).orElseThrow()).size());
    }

    /** El roadmap principal representa Courses y no puede pasar a OWN. */
    @Test
    void primaryCannotBePatchedToOwn() throws Exception {
        UUID primaryId = createdRoadmap("Principal");
        patchSource(primaryId, "OWN").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ROADMAP_PRIMARY_OWN"));
        assertEquals(SectionSource.COURSE, roadmaps.findById(primaryId).orElseThrow().getSectionSource());
    }

    @ParameterizedTest
    @CsvSource({"OWN,", "COURSE,OWN", "OWN,OWN"})
    void ownCannotBecomePrimaryAndRejectedPatchChangesNothing(SectionSource currentSource, String requestedSource)
            throws Exception {
        UUID primaryId = createdRoadmap("Principal");
        settings(true, owner()).andExpect(status().isOk());
        UUID extraId = createdRoadmap("Extra");
        if (currentSource == SectionSource.OWN) {
            patchSource(extraId, "OWN").andExpect(status().isOk());
        }
        String sourceField = requestedSource == null ? "" : ",\"section_source\":\"" + requestedSource + "\"";

        send(patch(API + "/roadmaps/" + extraId).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"No guardar\",\"is_primary\":true" + sourceField + "}"), owner())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ROADMAP_PRIMARY_OWN"));

        RoadmapEntity extra = roadmaps.findById(extraId).orElseThrow();
        assertEquals("Extra", extra.getName());
        assertEquals(currentSource, extra.getSectionSource());
        assertFalse(extra.isPrimary());
        assertEquals(primaryId, roadmaps.findByCourseCohortIdAndPrimaryTrue(course).orElseThrow().getId());
        assertEquals(1, roadmaps.findAllByCourseCohortId(course).stream().filter(RoadmapEntity::isPrimary).count());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void courseCanBecomePrimaryIncludingWhenItReturnsFromOwnInTheSamePatch(boolean fromOwn) throws Exception {
        UUID previousId = createdRoadmap("Principal");
        settings(true, owner()).andExpect(status().isOk());
        UUID extraId = createdRoadmap("Extra");
        if (fromOwn) {
            patchSource(extraId, "OWN").andExpect(status().isOk());
        }
        String sourceField = fromOwn ? ",\"section_source\":\"COURSE\"" : "";
        String body = "{\"is_primary\":true" + sourceField + "}";

        send(patch(API + "/roadmaps/" + extraId).contentType(MediaType.APPLICATION_JSON)
                .content(body), owner()).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.is_primary").value(true))
                .andExpect(jsonPath("$.data.section_source").value("COURSE"));
        // Repetir el pedido no cambia la principal ni choca con el índice único.
        send(patch(API + "/roadmaps/" + extraId).contentType(MediaType.APPLICATION_JSON)
                .content(body), owner()).andExpect(status().isOk());

        assertFalse(roadmaps.findById(previousId).orElseThrow().isPrimary());
        assertEquals(extraId, roadmaps.findByCourseCohortIdAndPrimaryTrue(course).orElseThrow().getId());
        assertEquals(1, roadmaps.findAllByCourseCohortId(course).stream().filter(RoadmapEntity::isPrimary).count());
    }

    @Test
    void ownExtraCanStillBeRenamedWithoutPromotingIt() throws Exception {
        UUID primaryId = createdRoadmap("Principal");
        settings(true, owner()).andExpect(status().isOk());
        UUID extraId = createdRoadmap("Extra");
        patchSource(extraId, "OWN").andExpect(status().isOk());

        send(patch(API + "/roadmaps/" + extraId).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Extra renombrado\"}"), owner()).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("Extra renombrado"))
                .andExpect(jsonPath("$.data.section_source").value("OWN"))
                .andExpect(jsonPath("$.data.is_primary").value(false));

        assertEquals(primaryId, roadmaps.findByCourseCohortIdAndPrimaryTrue(course).orElseThrow().getId());
    }

    private ResultActions patchSource(UUID roadmapId, String source) throws Exception {
        return send(patch(API + "/roadmaps/" + roadmapId).contentType(MediaType.APPLICATION_JSON)
                .content("{\"section_source\":\"" + source + "\"}"), owner());
    }

    /** CA2: con el ajuste apagado, un segundo roadmap es 409 con un mensaje claro. */
    @Test
    void aSecondRoadmapNeedsTheSetting() throws Exception {
        graphService.createSection(course, new SectionRequest("Unidad 1", 1));

        create("Práctico", owner())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("El curso " + course + " admite un solo roadmap: "
                        + "habilitá varios roadmaps en los ajustes del curso para crear otro."));
        assertEquals(1, roadmaps.findAllByCourseCohortId(course).size());
    }

    /**
     * CA1/CA3: con el ajuste encendido se crea otro roadmap, no principal, y la
     * lista lo muestra después del principal (que nació solo, con su nombre).
     */
    @Test
    void withTheSettingOnASecondRoadmapIsListedAfterThePrimary() throws Exception {
        graphService.createSection(course, new SectionRequest("Unidad 1", 1));
        settings(true, owner());

        create("Práctico", owner())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.is_primary").value(false));

        send(get(API + "/courses/" + course + "/roadmaps"), owner())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].name").value("Roadmap principal"))
                .andExpect(jsonPath("$.data[0].is_primary").value(true))
                .andExpect(jsonPath("$.data[0].created_at").exists())
                .andExpect(jsonPath("$.data[1].name").value("Práctico"))
                .andExpect(jsonPath("$.data[1].is_primary").value(false));
    }

    /** Apagar el ajuste no toca los roadmaps ya creados: solo frena el próximo. */
    @Test
    void turningTheSettingOffKeepsExistingRoadmaps() throws Exception {
        create("Teórico", owner());
        settings(true, owner());
        create("Práctico", owner()).andExpect(status().isCreated());

        settings(false, owner());

        create("Repaso", owner()).andExpect(status().isConflict());
        send(get(API + "/courses/" + course + "/roadmaps"), owner())
                .andExpect(jsonPath("$.data.length()").value(2));
    }

    /** El nombre es único en el curso sin distinguir mayúsculas; en blanco, 400. */
    @Test
    void theNameIsRequiredAndUniqueInTheCourse() throws Exception {
        create("Práctico", owner());
        settings(true, owner());

        create("  PRÁCTICO ", owner())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Ya hay un roadmap llamado \"PRÁCTICO\" en este curso."));
        create("   ", owner()).andExpect(status().isBadRequest());
        create("x".repeat(RoadmapEntity.NAME_MAX_LENGTH + 1), owner()).andExpect(status().isBadRequest());
        create("  Repaso  ", owner())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.name").value("Repaso"));
    }

    /** Curso archivado en Courses: solo lectura, 409 course.archived. */
    @Test
    void anArchivedCourseIsReadOnly() throws Exception {
        graphService.createSection(course, new SectionRequest("Unidad 1", 1));
        RoadmapEntity primary = roadmaps.findByCourseCohortIdAndPrimaryTrue(course).orElseThrow();
        primary.setArchived(true);
        roadmaps.saveAndFlush(primary);

        settings(true, owner()).andExpect(status().isConflict());
        create("Práctico", owner())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("El curso " + course
                        + " está archivado: el roadmap es de solo lectura."));
        send(get(API + "/courses/" + course + "/roadmaps"), owner())
                .andExpect(jsonPath("$.data[0].archived").value(true));
    }

    /**
     * T-61.1 CA1/CA3: un roadmap nuevo lo ven todos; el dueño lo asigna a dos
     * comisiones, quita una y lo vuelve a marcar para todos (las comisiones se descartan).
     */
    @Test
    void theOwnerAssignsGroupsRemovesOneAndMarksItForEveryone() throws Exception {
        UUID roadmap = createdRoadmap("Teórico");
        send(get(API + "/courses/" + course + "/roadmaps"), owner())
                .andExpect(jsonPath("$.data[0].visible_to_all").value(true))
                .andExpect(jsonPath("$.data[0].group_ids", empty()));

        assignGroups(roadmap, false, List.of(groupA, groupB), owner())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.visible_to_all").value(false))
                .andExpect(jsonPath("$.data.group_ids",
                        containsInAnyOrder(groupA.toString(), groupB.toString())));
        assignGroups(roadmap, false, List.of(groupA), owner())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROADMAP_GROUP_UNCOVERED"));
        assignGroups(roadmap, true, List.of(groupB), actingAs(Roles.GESTOR, UUID.randomUUID()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.visible_to_all").value(true))
                .andExpect(jsonPath("$.data.group_ids", empty()));

        send(get(API + "/courses/" + course + "/roadmaps"), owner())
                .andExpect(jsonPath("$.data[0].visible_to_all").value(true))
                .andExpect(jsonPath("$.data[0].group_ids", empty()));
    }

    /** Una comisión que no es del curso en Courses se rechaza y no cambia nada. */
    @Test
    void aGroupThatIsNotInTheCourseIsRejected() throws Exception {
        UUID roadmap = createdRoadmap("Teórico");
        UUID foreign = UUID.randomUUID();

        assignGroups(roadmap, false, List.of(groupA, foreign), owner())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("La comisión " + foreign + " no existe en este curso."));

        send(get(API + "/courses/" + course + "/roadmaps"), owner())
                .andExpect(jsonPath("$.data[0].visible_to_all").value(true))
                .andExpect(jsonPath("$.data[0].group_ids", empty()));
    }

    /** Sin la marca de todos hace falta al menos una comisión; no se pregunta a Courses. */
    @Test
    void anAssignmentNeedsAGroupOrTheEveryoneMark() throws Exception {
        UUID roadmap = createdRoadmap("Teórico");

        assignGroups(roadmap, false, List.of(), owner())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(
                        "Elegí al menos una comisión o marcá el roadmap para todos los alumnos del curso."));
        verifyNoInteractions(courseGroups);
    }

    /** Si Courses no responde, la asignación no se guarda a ciegas: 503. */
    @Test
    void withCoursesDownTheAssignmentIsNotSaved() throws Exception {
        UUID roadmap = createdRoadmap("Teórico");
        when(courseGroups.groupsOf(course)).thenThrow(new GroupsUnavailableException(new IllegalStateException()));

        assignGroups(roadmap, false, List.of(groupA), owner()).andExpect(status().isServiceUnavailable());
        assertTrue(roadmaps.findById(roadmap).orElseThrow().isVisibleToAll());
    }

    /** Courses se consulta sin transacción abierta: si tarda, no retiene la base. */
    @Test
    void coursesIsAskedOutsideTheTransaction() throws Exception {
        UUID roadmap = createdRoadmap("Teórico");
        AtomicBoolean inTransaction = new AtomicBoolean(true);
        when(courseGroups.groupsOf(course)).thenAnswer(invocation -> {
            inTransaction.set(TransactionSynchronizationManager.isActualTransactionActive());
            return List.of(new CourseGroup(groupA, "2W1"));
        });

        assignGroups(roadmap, false, List.of(groupA), owner()).andExpect(status().isOk());
        assertFalse(inTransaction.get());
    }

    /** Una comisión previamente descubierta no bloquea una asignación que no empeora la cobertura. */
    @Test
    void anExistingUncoveredGroupDoesNotBlockAnUnrelatedAssignment() throws Exception {
        UUID first = createdRoadmap("Teórico");
        RoadmapEntity existing = roadmaps.findWithGroupsById(first).orElseThrow();
        existing.setVisibleToAll(false);
        existing.getGroupIds().add(groupA);
        roadmaps.saveAndFlush(existing);

        settings(true, owner()).andExpect(status().isOk());
        UUID second = createdRoadmap("Práctico");
        RoadmapEntity other = roadmaps.findWithGroupsById(second).orElseThrow();
        other.setVisibleToAll(false);
        other.getGroupIds().add(groupA);
        roadmaps.saveAndFlush(other);

        assignGroups(second, false, List.of(groupA), owner()).andExpect(status().isOk());
    }

    /** El profesor ajeno y el alumno no asignan comisiones. */
    @Test
    void onlyTheOwnerAssignsGroups() throws Exception {
        UUID roadmap = createdRoadmap("Teórico");

        for (RequestPostProcessor denied : new RequestPostProcessor[] {
            actingAs(Roles.COURSE_PROFESSOR, stranger), actingAs(Roles.STUDENT, stranger)}) {
            assignGroups(roadmap, false, List.of(groupA), denied).andExpect(status().isForbidden());
        }
        assertTrue(roadmaps.findById(roadmap).orElseThrow().isVisibleToAll());
    }

    private UUID createdRoadmap(String name) throws Exception {
        String body = create(name, owner()).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(body, "$.data.roadmap_id"));
    }

    private ResultActions assignGroups(UUID roadmap, boolean all, List<UUID> groupIds, RequestPostProcessor actor)
            throws Exception {
        String ids = groupIds.stream().map(id -> "\"" + id + "\"").collect(Collectors.joining(","));
        return send(put(API + "/roadmaps/" + roadmap + "/groups")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"all\":" + all + ",\"group_ids\":[" + ids + "]}"), actor);
    }

    private ResultActions settings(boolean allowed, RequestPostProcessor actor) throws Exception {
        return send(put(API + "/courses/" + course + "/settings")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"multiple_roadmaps_allowed\":" + allowed + "}"), actor);
    }

    private ResultActions readSettings(RequestPostProcessor actor) throws Exception {
        return send(get(API + "/courses/" + course + "/settings"), actor);
    }

    private ResultActions create(String name, RequestPostProcessor actor) throws Exception {
        return create(name, null, actor);
    }

    private ResultActions create(String name, SectionSource source, RequestPostProcessor actor) throws Exception {
        String sectionSource = source == null ? "" : ",\"section_source\":\"" + source + "\"";
        return send(post(API + "/courses/" + course + "/roadmaps")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"" + name + "\"" + sectionSource + "}"), actor);
    }

    private ResultActions send(MockHttpServletRequestBuilder request, RequestPostProcessor actor) throws Exception {
        return mvc.perform(request.with(actor));
    }

    private RequestPostProcessor owner() {
        return actingAs(Roles.COURSE_PROFESSOR, professor);
    }

    private static RequestPostProcessor actingAs(String role, UUID userId) {
        return RoadmapTestSupport.actingAs(role, userId);
    }
}
