package com.utn.tpi.roadmap.bdd;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CourseSection;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.repositories.ContentReadingRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.support.FixedCourseSectionsClient;
import com.utn.tpi.roadmap.support.FixedMotorCatalogClient;
import com.utn.tpi.roadmap.support.FixedOwnershipClient;
import com.utn.tpi.roadmap.services.RoadmapSyncJobWorker;
import io.cucumber.java.Before;
import io.cucumber.java.es.Cuando;
import io.cucumber.java.es.Dado;
import io.cucumber.java.es.Entonces;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItems;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Pasos de los escenarios de sincronización de unidades (HU-36): alta anclada,
 * renombre sin tocar nodos, idempotencia y Courses caído sin cambios. Flujo
 * real contra H2 por HTTP, con dobles fijos para pertenencia, catálogo del
 * Motor y secciones de Courses.
 */
public class SectionSyncBddSteps {

    /** Prefijo privado de la API. */
    private static final String API = "/api/roadmap";

    /** Contexto web con la cadena de seguridad real. */
    @Autowired
    private WebApplicationContext context;

    /** Pertenencia mutable por escenario. */
    @Autowired
    private FixedOwnershipClient ownership;

    /** Catálogo mutable del Motor. */
    @Autowired
    private FixedMotorCatalogClient motorCatalog;

    /** Secciones mutables de Courses. */
    @Autowired
    private FixedCourseSectionsClient courseSections;

    /** Matrículas del escenario, para el alumno que avanza. */
    @Autowired
    private StudentCourseRepository studentCourses;

    /** Lecturas de contenido, para comprobar que la baja no las borra. */
    @Autowired
    private ContentReadingRepository contentReadings;

    /** Worker de la cola: el escenario lo corre sin esperar al planificador. */
    @Autowired
    private RoadmapSyncJobWorker syncJobs;

    /** Cliente HTTP de mentira. */
    private MockMvc mvc;

    /** Cohorte del escenario. */
    private UUID courseId;

    /** Profesor del escenario. */
    private UUID professorId;

    /** Alumno del escenario. */
    private UUID studentId;

    /** Identidad de la sección de Courses usada para renombrar. */
    private UUID syncedCourseSectionId;

    /** Secciones conocidas por título, para quitar una puntual (T-36.7). */
    private final Map<String, UUID> sectionIdsByTitle = new LinkedHashMap<>();

    /** Nodo de contenido de cada unidad, para leerlo y seguir su progreso. */
    private final Map<String, UUID> contentNodeByUnit = new LinkedHashMap<>();

    /** Última respuesta. */
    private ResultActions response;

    /**
     * Estado fresco por escenario.
     */
    @Before
    public void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        courseId = UUID.randomUUID();
        professorId = UUID.randomUUID();
        studentId = UUID.randomUUID();
        syncedCourseSectionId = UUID.randomUUID();
        sectionIdsByTitle.clear();
        contentNodeByUnit.clear();
        response = null;
        ownership.setOwner(true);
        motorCatalog.setMode(FixedMotorCatalogClient.Mode.PUBLISHED);
        motorCatalog.setOwner(professorId);
        courseSections.setUnavailable(false);
        courseSections.setSections(List.of());
    }

    /**
     * Una unidad manual con un nodo, para comprobar que la sincronización no la toca.
     * @param name nombre de la unidad manual
     */
    @Dado("una unidad manual {string} con un nodo")
    public void manualUnitWithNode(String name) throws Exception {
        String sectionId = createSection(name);
        createNode(sectionId);
    }

    /**
     * Courses devuelve dos secciones.
     * @param first título de la primera sección
     * @param second título de la segunda sección
     */
    @Dado("Courses devuelve dos secciones {string} y {string}")
    public void coursesReturnsTwoSections(String first, String second) {
        UUID firstId = UUID.randomUUID();
        UUID secondId = UUID.randomUUID();
        sectionIdsByTitle.put(first, firstId);
        sectionIdsByTitle.put(second, secondId);
        courseSections.setSections(List.of(
                new CourseSection(firstId, first, 1),
                new CourseSection(secondId, second, 2)));
    }

    /**
     * Courses devuelve una sola sección, cuya identidad se recuerda.
     * @param title título de la sección
     */
    @Dado("Courses devuelve la sección {string}")
    public void coursesReturnsOneSection(String title) {
        syncedCourseSectionId = UUID.randomUUID();
        sectionIdsByTitle.put(title, syncedCourseSectionId);
        courseSections.setSections(List.of(new CourseSection(syncedCourseSectionId, title, 1)));
    }

    /**
     * Sincroniza las unidades como preparación.
     */
    @Dado("las unidades ya están sincronizadas")
    public void unitsAlreadySynced() throws Exception {
        response = doSync();
    }

    /**
     * Agrega un nodo a una unidad ya sincronizada.
     * @param unitName nombre de la unidad
     */
    @Dado("agrego un nodo a la unidad sincronizada {string}")
    public void addNodeToSyncedUnit(String unitName) throws Exception {
        createNode(sectionIdByName(unitName));
    }

    /**
     * Agrega un nodo de contenido a una unidad ya sincronizada y recuerda su id.
     * @param unitName nombre de la unidad
     */
    @Dado("agrego un nodo de contenido a la unidad sincronizada {string}")
    public void addContentNodeToSyncedUnit(String unitName) throws Exception {
        String sectionId = sectionIdByName(unitName);
        String nodeId = createContentNode(sectionId);
        contentNodeByUnit.put(unitName, UUID.fromString(nodeId));
    }

    /**
     * Matricula al alumno del escenario en la cohorte.
     */
    @Dado("un alumno inscripto en la cohorte")
    public void enrolledStudent() {
        StudentCourseEntity state = new StudentCourseEntity();
        state.setCourseCohortId(courseId);
        state.setStudentId(studentId);
        state.setActive(true);
        studentCourses.save(state);
    }

    /**
     * El alumno marca como leído el nodo de contenido de la unidad.
     * @param unitName unidad cuyo contenido se lee
     */
    @Cuando("el alumno lee el nodo de contenido de la unidad {string}")
    public void studentReadsContent(String unitName) throws Exception {
        UUID nodeId = contentNodeByUnit.get(unitName);
        assertThat(nodeId).as("nodo de contenido de la unidad " + unitName).isNotNull();
        mvc.perform(post(API + "/nodes/" + nodeId + "/read")
                        .with(actingAs(Roles.STUDENT, studentId)))
                .andExpect(status().isOk());
    }

    /**
     * Sincroniza las unidades.
     */
    @Cuando("sincronizo las unidades")
    public void syncUnits() throws Exception {
        response = doSync();
    }

    /**
     * Sincroniza otra vez, para probar la idempotencia.
     */
    @Cuando("sincronizo las unidades otra vez")
    public void syncUnitsAgain() throws Exception {
        response = doSync();
    }

    /**
     * Courses renombra la sección (misma identidad) y se sincroniza.
     * @param title título nuevo
     */
    @Cuando("Courses renombra la sección a {string} y sincronizo")
    public void coursesRenamesAndSync(String title) throws Exception {
        courseSections.setSections(List.of(new CourseSection(syncedCourseSectionId, title, 1)));
        response = doSync();
    }

    /**
     * Courses no responde y se intenta sincronizar.
     */
    @Cuando("Courses no responde y sincronizo")
    public void coursesDownAndSync() throws Exception {
        courseSections.setUnavailable(true);
        response = doSync();
    }

    /**
     * T-36.7: Courses devuelve 200 con lista vacía y se sincroniza.
     * Una sección ausente no es una baja: no se borra nada.
     */
    @Cuando("Courses devuelve lista vacía y sincronizo")
    public void coursesReturnsEmptyAndSync() throws Exception {
        courseSections.setSections(List.of());
        response = doSync();
    }

    /**
     * HU-17: una sección desaparece de Courses (las demás siguen) y se
     * sincroniza: su unidad y sus nodos se dan de baja lógica. La identidad se
     * conserva para poder volver a publicarla.
     * @param title título de la sección que desaparece
     */
    @Cuando("Courses quita la sección {string} y sincronizo")
    public void coursesRemovesSectionAndSync(String title) throws Exception {
        courseSections.setSections(sectionsExcept(title));
        response = doSync();
    }

    /**
     * HU-17: Courses vuelve a publicar la sección que había desaparecido y se
     * sincroniza: su unidad se reactiva en lugar de crearse de nuevo.
     * @param title título de la sección que vuelve
     */
    @Cuando("Courses vuelve a publicar la sección {string} y sincronizo")
    public void coursesRepublishesSectionAndSync(String title) throws Exception {
        courseSections.setSections(allSections());
        response = doSync();
    }

    private List<CourseSection> sectionsExcept(String title) {
        List<CourseSection> remaining = new ArrayList<>();
        int order = 1;
        for (Map.Entry<String, UUID> entry : sectionIdsByTitle.entrySet()) {
            if (!entry.getKey().equals(title)) {
                remaining.add(new CourseSection(entry.getValue(), entry.getKey(), order++));
            }
        }
        return remaining;
    }

    private List<CourseSection> allSections() {
        List<CourseSection> all = new ArrayList<>();
        int order = 1;
        for (Map.Entry<String, UUID> entry : sectionIdsByTitle.entrySet()) {
            all.add(new CourseSection(entry.getValue(), entry.getKey(), order++));
        }
        return all;
    }

    /**
     * T-36.7: Courses rechaza la lectura y se sincroniza. A este nivel 401,
     * 403, 5xx y caída llegan igual (indisponibilidad); la distinción por
     * código la prueba HttpCourseSectionsClientTest.
     */
    @Cuando("Courses rechaza la lectura y sincronizo")
    public void coursesRejectsAndSync() throws Exception {
        courseSections.setUnavailable(true);
        response = doSync();
    }

    /**
     * El roadmap quedó con la cantidad de unidades esperada.
     * @param expected cantidad esperada
     */
    @Entonces("el roadmap tiene {int} unidades")
    public void roadmapHasUnits(int expected) throws Exception {
        response.andExpect(status().isOk());
        mvc.perform(roadmap()).andExpect(jsonPath("$.data.sections.length()").value(expected));
    }

    /**
     * El roadmap contiene las dos unidades sincronizadas.
     * @param first primer título
     * @param second segundo título
     */
    @Entonces("las unidades sincronizadas son {string} y {string}")
    public void syncedUnitsAre(String first, String second) throws Exception {
        mvc.perform(roadmap()).andExpect(jsonPath("$.data.sections[*].name").value(hasItems(first, second)));
    }

    /**
     * La unidad manual conserva su nodo.
     * @param name nombre de la unidad manual
     */
    @Entonces("la unidad manual {string} conserva su nodo")
    public void manualUnitKeepsNode(String name) throws Exception {
        mvc.perform(roadmap()).andExpect(jsonPath(nodesOf(name)).value(3));
    }

    /**
     * La unidad sincronizada tomó el título nuevo.
     * @param title título esperado
     */
    @Entonces("la unidad sincronizada se llama {string}")
    public void syncedUnitRenamed(String title) throws Exception {
        mvc.perform(roadmap()).andExpect(jsonPath("$.data.sections[*].name").value(hasItems(title)));
    }

    /**
     * La única unidad sincronizada conserva su nodo tras renombrar.
     */
    @Entonces("la unidad sincronizada conserva su nodo")
    public void syncedUnitKeepsNode() throws Exception {
        mvc.perform(roadmap()).andExpect(jsonPath("$.data.sections[0].nodes.length()").value(3));
    }

    /**
     * El roadmap quedó con una sola unidad.
     */
    @Entonces("el roadmap sigue con una sola unidad")
    public void roadmapHasOneUnit() throws Exception {
        mvc.perform(roadmap()).andExpect(jsonPath("$.data.sections.length()").value(1));
    }

    /**
     * El job falló con 503 y el roadmap quedó igual.
     */
    @Entonces("el job falla con 503 y el roadmap sigue con una sola unidad")
    public void syncFailedWithoutChanges() throws Exception {
        response.andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("FAILED"))
                .andExpect(jsonPath("$.data.last_error_status").value(503));
        roadmapHasOneUnit();
    }

    /**
     * El job llegó a DONE, que es lo que el cliente espera antes de releer el roadmap.
     */
    @Entonces("el job de sincronización terminó en DONE")
    public void jobFinishedInDone() throws Exception {
        response.andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("DONE"));
    }

    /**
     * T-36.7: la lista vacía no borró nada y el nodo sigue.
     * @param title título esperado de la unidad que queda
     */
    @Entonces("el roadmap sigue con una unidad {string} que conserva su nodo")
    public void roadmapKeepsOneUnitWithNode(String title) throws Exception {
        response.andExpect(status().isOk());
        mvc.perform(roadmap()).andExpect(jsonPath("$.data.sections.length()").value(1));
        mvc.perform(roadmap()).andExpect(jsonPath("$.data.sections[*].name").value(hasItems(title)));
        mvc.perform(roadmap()).andExpect(jsonPath("$.data.sections[0].nodes.length()").value(3));
    }

    /**
     * T-36.7: la unidad sigue vigente y conserva su nodo.
     * @param name nombre de la unidad
     */
    @Entonces("la unidad {string} conserva su nodo")
    public void unitKeepsNode(String name) throws Exception {
        mvc.perform(roadmap()).andExpect(jsonPath(nodesOf(name)).value(3));
    }

    /**
     * HU-17: el roadmap quedó con una única unidad, la indicada.
     * @param name nombre esperado de la única unidad
     */
    @Entonces("el roadmap tiene solo la unidad {string}")
    public void roadmapHasOnlyUnit(String name) throws Exception {
        response.andExpect(status().isOk());
        mvc.perform(roadmap())
                .andExpect(jsonPath("$.data.sections.length()").value(1))
                .andExpect(jsonPath("$.data.sections[0].name").value(name));
    }

    /**
     * HU-17/G10-E1: la lectura del alumno sobrevive a la baja de la unidad.
     * @param unitName unidad dada de baja
     */
    @Entonces("el alumno conserva la lectura que hizo en la unidad {string}")
    public void studentKeepsReading(String unitName) {
        UUID nodeId = contentNodeByUnit.get(unitName);
        assertThat(nodeId).as("nodo de contenido de la unidad " + unitName).isNotNull();
        assertThat(contentReadings.countByStudentIdAndNodeId(studentId, nodeId)).isEqualTo(1L);
    }

    /**
     * HU-17: la unidad reactivada recupera su nodo de contenido original.
     * @param unitName unidad reactivada
     */
    @Entonces("la unidad {string} recupera su nodo de contenido")
    public void reactivatedUnitKeepsContentNode(String unitName) throws Exception {
        UUID nodeId = contentNodeByUnit.get(unitName);
        String body = mvc.perform(roadmap()).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        List<String> ids = JsonPath.read(body,
                "$.data.sections[?(@.name == '" + unitName + "')].nodes[?(@.id == '" + nodeId + "')].id");
        assertThat(ids).containsExactly(nodeId.toString());
    }

    /**
     * HU-17: con la unidad reactivada, el alumno ve completa su lectura.
     * @param unitName unidad reactivada
     */
    @Entonces("el alumno ve completa la unidad {string}")
    public void studentSeesUnitComplete(String unitName) throws Exception {
        String sectionId = sectionIdByName(unitName);
        mvc.perform(get(API + "/courses/" + courseId + "/sections/" + sectionId + "/reading-progress")
                        .with(actingAs(Roles.STUDENT, studentId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.complete").value(true));
    }

    /** The POST queues the job (202); the scenario then polls it until it finishes. */
    private ResultActions doSync() throws Exception {
        String body = mvc.perform(post(API + "/courses/" + courseId + "/sections/sync")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();
        return awaitJob(JsonPath.read(body, "$.data.id"));
    }

    /**
     * Runs the queue worker and polls the job until it leaves QUEUED/RUNNING, so the scenario sees
     * the same terminal state a polling client sees.
     */
    private ResultActions awaitJob(String jobId) throws Exception {
        long deadline = System.nanoTime() + Duration.ofSeconds(15).toNanos();
        String status;
        ResultActions job;
        do {
            syncJobs.dispatch();
            job = mvc.perform(get(API + "/courses/" + courseId + "/sections/sync/" + jobId)
                    .with(actingAs(Roles.COURSE_PROFESSOR, professorId)));
            status = JsonPath.read(job.andReturn().getResponse().getContentAsString(), "$.data.status");
            if (!"DONE".equals(status) && !"FAILED".equals(status)) {
                Thread.sleep(50L);
            }
        } while (!"DONE".equals(status) && !"FAILED".equals(status)
                && System.nanoTime() < deadline);
        assertThat(status).as("job " + jobId + " should finish").isIn("DONE", "FAILED");
        return job;
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder roadmap() {
        return get(API + "/courses/" + courseId).with(actingAs(Roles.COURSE_PROFESSOR, professorId));
    }

    private String createSection(String name) throws Exception {
        String body = mvc.perform(post(API + "/courses/" + courseId + "/sections")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + name + "\",\"sort_order\":1}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    private void createNode(String sectionId) throws Exception {
        UUID challenge = UUID.randomUUID();
        motorCatalog.publish(challenge, com.utn.tpi.roadmap.models.NodeType.PRACTICAL_CHALLENGE, professorId);
        mvc.perform(post(API + "/sections/" + sectionId + "/nodes")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"nodo-"
                                + UUID.randomUUID() + "\",\"sort_order\":1,\"challenge_id\":\""
                                + challenge + "\",\"lives_policy\":\"STANDARD\"}"))
                .andExpect(status().isCreated());
    }

    private String createContentNode(String sectionId) throws Exception {
        String body = mvc.perform(post(API + "/sections/" + sectionId + "/nodes")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"CONTENT\",\"name\":\"Lectura-" + UUID.randomUUID()
                                + "\",\"sort_order\":2,\"mandatory\":true,\"lives_policy\":\"STANDARD\","
                                + "\"resource_url\":\"https://example.com/guia\",\"resource_type\":\"pdf\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    private String sectionIdByName(String name) throws Exception {
        String body = mvc.perform(roadmap()).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        List<String> ids = JsonPath.read(body, "$.data.sections[?(@.name == '" + name + "')].id");
        return ids.get(0);
    }

    private static String nodesOf(String sectionName) {
        return "$.data.sections[?(@.name == '" + sectionName + "')].nodes.length()";
    }

    /**
     * Headers que inyecta el Gateway.
     * @param role rol del principal
     * @param userId X-User-Id
     * @return post-procesador del request
     */
    private static RequestPostProcessor actingAs(String role, UUID userId) {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            request.addHeader("X-User-Id", userId.toString());
            request.addHeader("X-User-Roles", role);
            return request;
        };
    }
}
