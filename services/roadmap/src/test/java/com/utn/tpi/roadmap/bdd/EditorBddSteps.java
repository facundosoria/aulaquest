package com.utn.tpi.roadmap.bdd;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.dtos.ProgressDtos.ChallengeResult;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.NodePrerequisiteRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.services.ProgressService;
import com.utn.tpi.roadmap.support.FixedMotorCatalogClient;
import com.utn.tpi.roadmap.support.FixedOwnershipClient;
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

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Pasos de los escenarios del editor (HU-01, T-01.6): desplazamiento,
 * validaciones, permisos de dueño y ajeno, baja con progreso, ciclo de 3,
 * catálogo inexistente y no disponible. Flujo real contra H2 por HTTP,
 * con dobles fijos para pertenencia y catálogo del Motor.
 */
public class EditorBddSteps {

    /** Prefijo privado de la API. */
    private static final String API = "/api/roadmap";

    /** Contexto web con la cadena de seguridad real. */
    @Autowired
    private WebApplicationContext context;

    /** Progreso para marcar desafíos superados. */
    @Autowired
    private ProgressService progressService;

    /** Inscripciones y XP de alumnos. */
    @Autowired
    private StudentCourseRepository studentCourses;

    /** Nodos superados. */
    @Autowired
    private CompletedNodeRepository completedNodes;

    /** Aristas de prerrequisito. */
    @Autowired
    private NodePrerequisiteRepository prerequisites;

    /** Pertenencia mutable por escenario. */
    @Autowired
    private FixedOwnershipClient ownership;

    /** Catálogo mutable por escenario. */
    @Autowired
    private FixedMotorCatalogClient motorCatalog;

    /** Cliente HTTP de mentira. */
    private MockMvc mvc;

    /** Cohorte del escenario. */
    private UUID courseId;

    /** Profesor del escenario. */
    private UUID professorId;

    /** Alumno del escenario. */
    private UUID studentId;

    /** Desafío del escenario. */
    private UUID challengeId;

    /** Nodo del escenario. */
    private String nodeId;

    /** Extremos de la cadena a-b-c del escenario de ciclo. */
    private String chainStartId;

    /** Última respuesta. */
    private ResultActions response;

    /** Respuestas de las altas inválidas, en orden. */
    private final List<ResultActions> invalidResponses = new java.util.ArrayList<>();

    /**
     * Estado fresco por escenario.
     */
    @Before
    public void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        courseId = UUID.randomUUID();
        professorId = UUID.randomUUID();
        studentId = UUID.randomUUID();
        challengeId = UUID.randomUUID();
        nodeId = null;
        chainStartId = null;
        response = null;
        invalidResponses.clear();
        ownership.setOwner(true);
        motorCatalog.setMode(FixedMotorCatalogClient.Mode.PUBLISHED);
        motorCatalog.setOwner(professorId);
    }

    /**
     * El profesor puede escribir en el roadmap.
     */
    @Dado("un profesor dueño de la cohorte")
    public void ownerProfessor() {
        ownership.setOwner(true);
    }

    /**
     * El profesor no puede escribir en el roadmap.
     */
    @Dado("un profesor que no es dueño de la cohorte")
    public void strangerProfessor() {
        ownership.setOwner(false);
    }

    /**
     * Dos secciones con tres nodos en posiciones 1 a 3.
     */
    @Dado("dos secciones con tres nodos en posiciones 1 a 3")
    public void twoSectionsWithThreeNodes() throws Exception {
        createSection("First", 1);
        createSection("Second", 1);
        String first = sectionIdByName("First");
        createNode(first, "PRACTICAL_CHALLENGE", 1);
        createNode(first, "PRACTICAL_CHALLENGE", 1);
        createNode(first, "PRACTICAL_CHALLENGE", 1);
    }

    /**
     * Consulta el roadmap del curso.
     */
    @Cuando("consulto el roadmap del curso")
    public void getRoadmap() throws Exception {
        response = mvc.perform(get(API + "/courses/" + courseId)
                .with(actingAs(Roles.COURSE_PROFESSOR, professorId)));
    }

    /**
     * La segunda sección quedó primera y los nodos desplazados.
     */
    @Entonces("las secciones quedan en orden con la segunda primera")
    public void sectionsAreShifted() throws Exception {
        response.andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sections[0].name").value("Second"))
                .andExpect(jsonPath("$.data.sections[1].name").value("First"))
                .andExpect(jsonPath("$.data.sections[1].nodes[1].sort_order").value(1))
                .andExpect(jsonPath("$.data.sections[1].nodes[2].sort_order").value(2));
    }

    /**
     * Alias en plural del paso anterior.
     */
    @Entonces("los nodos de la primera quedan en posiciones 1 y 2")
    public void nodesAreShifted() throws Exception {
        sectionsAreShifted();
        response.andExpect(jsonPath("$.data.sections[1].nodes[3].sort_order").value(3));
    }

    /**
     * Una sección existente.
     */
    @Dado("una sección existente")
    public void existingSection() throws Exception {
        createSection("Intro", 1);
    }

    /**
     * Alta con nombre repetido, corto y posición cero: las tres se rechazan.
     */
    @Cuando("creo una sección con nombre repetido, corto o posición cero")
    public void createInvalidSections() throws Exception {
        invalidResponses.add(mvc.perform(post(API + "/courses/" + courseId + "/sections")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"INTRO\",\"sort_order\":2}")));
        invalidResponses.add(mvc.perform(post(API + "/courses/" + courseId + "/sections")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"AB\",\"sort_order\":2}")));
        invalidResponses.add(mvc.perform(post(API + "/courses/" + courseId + "/sections")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Other\",\"sort_order\":0}")));
    }

    /**
     * Cada alta inválida se rechaza con mensaje claro.
     */
    @Entonces("cada alta se rechaza con mensaje claro")
    public void invalidCreationsAreRejected() throws Exception {
        invalidResponses.get(0).andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(containsString("Ya hay una sección activa")));
        invalidResponses.get(1).andExpect(status().isBadRequest());
        invalidResponses.get(2).andExpect(status().isBadRequest());
    }

    /**
     * El roadmap sigue con una sola sección.
     */
    @Entonces("el roadmap sigue con una sola sección")
    public void roadmapHasOneSection() throws Exception {
        mvc.perform(get(API + "/courses/" + courseId).with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sections.length()").value(1));
    }

    /**
     * El dueño crea una sección.
     */
    @Cuando("crea una sección")
    public void ownerCreatesSection() throws Exception {
        response = mvc.perform(post(API + "/courses/" + courseId + "/sections")
                .with(actingAs(Roles.COURSE_PROFESSOR, professorId))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Intro\",\"sort_order\":1}"));
    }

    /**
     * La sección existe en el roadmap.
     */
    @Entonces("la sección existe en el roadmap")
    public void sectionExists() throws Exception {
        response.andExpect(status().isCreated());
        mvc.perform(get(API + "/courses/" + courseId).with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(jsonPath("$.data.sections.length()").value(1));
    }

    /**
     * El ajeno intenta crear una sección.
     */
    @Cuando("intenta crear una sección")
    public void strangerCreatesSection() throws Exception {
        response = mvc.perform(post(API + "/courses/" + courseId + "/sections")
                .with(actingAs(Roles.COURSE_PROFESSOR, professorId))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Intro\",\"sort_order\":1}"));
    }

    /**
     * Recibe 403.
     */
    @Entonces("recibe 403")
    public void receivesForbidden() throws Exception {
        response.andExpect(status().isForbidden());
    }

    /**
     * El curso sigue sin roadmap.
     */
    @Entonces("el curso sigue sin roadmap")
    public void courseHasNoRoadmap() throws Exception {
        mvc.perform(get(API + "/courses/" + courseId).with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isNotFound());
    }

    /**
     * Un alumno que superó un desafío con 500 XP.
     */
    @Dado("un alumno que superó un desafío con 500 XP")
    public void studentPassedChallenge() throws Exception {
        String section = createSection("Intro", 1);
        nodeId = createNode(section, "PRACTICAL_CHALLENGE", 1, challengeId);
        enroll(studentId, 3);
        progressService.recordResult(UUID.randomUUID(),
                new ChallengeResult(courseId, studentId, challengeId, 500, true));
    }

    /**
     * Da de baja el nodo.
     */
    @Cuando("doy de baja el nodo")
    public void deleteNode() throws Exception {
        response = mvc.perform(delete(API + "/nodes/" + nodeId)
                .with(actingAs(Roles.COURSE_PROFESSOR, professorId)));
        response.andExpect(status().isNoContent());
    }

    /**
     * El alumno conserva 500 XP.
     */
    @Entonces("el alumno conserva 500 XP")
    public void studentKeepsXp() {
        StudentCourseEntity state =
                studentCourses.findByCourseCohortIdAndStudentId(courseId, studentId).orElseThrow();
        assertEquals(500, state.getTotalXp());
    }

    /**
     * El nodo sigue marcado como superado.
     */
    @Entonces("el nodo sigue marcado como superado")
    public void nodeStaysPassed() {
        assertTrue(completedNodes.existsByStudentIdAndNodeId(studentId, UUID.fromString(nodeId)));
    }

    /**
     * La baja retira el aprobado del nodo; el XP se conserva.
     */
    @Entonces("el nodo deja de estar marcado como superado")
    public void nodeStopsBeingPassed() {
        assertFalse(completedNodes.existsByStudentIdAndNodeId(studentId, UUID.fromString(nodeId)));
    }

    /**
     * Tres nodos donde a exige b y b exige c.
     */
    @Dado("tres nodos donde a exige b y b exige c")
    public void threeNodesWithChain() throws Exception {
        String section = createSection("Intro", 1);
        String a = createNode(section, "PRACTICAL_CHALLENGE", 1, UUID.randomUUID(), true);
        String b = createNode(section, "PRACTICAL_CHALLENGE", 2, UUID.randomUUID(), true);
        String c = createNode(section, "PRACTICAL_CHALLENGE", 3, UUID.randomUUID(), true);
        addPrerequisite(a, b);
        addPrerequisite(b, c);
        nodeId = c;
        chainStartId = a;
    }

    /**
     * C exige a: se rechaza con 409.
     */
    @Cuando("c exige a")
    public void cRequiresA() throws Exception {
        response = mvc.perform(post(API + "/nodes/" + nodeId + "/prerequisites")
                .with(actingAs(Roles.COURSE_PROFESSOR, professorId))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"prerequisite_node_id\":\"" + chainStartId + "\"}"));
    }

    /**
     * Se rechaza con 409 y mensaje de ciclo.
     */
    @Entonces("se rechaza con 409 y mensaje de ciclo")
    public void cycleIsRejected() throws Exception {
        response.andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(containsString("ciclo")));
    }

    /**
     * C sigue sin prerrequisitos.
     */
    @Entonces("c sigue sin prerrequisitos")
    public void cHasNoPrerequisites() {
        assertTrue(prerequisites.findByNodeId(UUID.fromString(nodeId)).isEmpty());
    }

    /**
     * Da de alta un nodo con un desafío que el Motor no conoce.
     */
    @Cuando("doy de alta un nodo con un desafío que el Motor no conoce")
    public void createNodeWithUnknownChallenge() throws Exception {
        motorCatalog.setMode(FixedMotorCatalogClient.Mode.UNKNOWN);
        response = mvc.perform(post(API + "/sections/" + sectionId() + "/nodes")
                .with(actingAs(Roles.COURSE_PROFESSOR, professorId))
                .contentType(MediaType.APPLICATION_JSON)
                .content(challengeNode(UUID.randomUUID())));
    }

    /**
     * Se rechaza con 404 y mensaje del catálogo.
     */
    @Entonces("se rechaza con 404 y mensaje del catálogo")
    public void unknownChallengeIsRejected() throws Exception {
        response.andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value(containsString("catálogo del motor")));
    }

    /**
     * Con el Motor caído, el alta falla con 503 y no se guarda (HU-47).
     */
    @Cuando("el Motor no responde y doy de alta otro nodo")
    public void createNodeWithMotorDown() throws Exception {
        motorCatalog.setMode(FixedMotorCatalogClient.Mode.DOWN);
        response = mvc.perform(post(API + "/sections/" + sectionId() + "/nodes")
                .with(actingAs(Roles.COURSE_PROFESSOR, professorId))
                .contentType(MediaType.APPLICATION_JSON)
                .content(challengeNode(UUID.randomUUID())));
    }

    /**
     * El alta falla con 503.
     */
    @Entonces("el alta falla con 503")
    public void creationFailsWith503() throws Exception {
        response.andExpect(status().isServiceUnavailable());
    }

    /**
     * Un desafío superado que el profesor marca no disponible.
     */
    @Dado("un desafío superado que el profesor marca no disponible")
    public void passedNodeMarkedUnavailable() throws Exception {
        studentPassedChallenge();
        mvc.perform(patch(API + "/nodes/" + nodeId + "/availability")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"available\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.available").value(false));
    }

    /**
     * El Motor consulta el gate antes de crear el intento del alumno.
     */
    @Cuando("el alumno pide iniciar el nodo")
    public void studentRequestsEligibility() throws Exception {
        response = mvc.perform(get(API + "/courses/" + courseId + "/students/" + studentId
                + "/nodes/" + nodeId + "/eligibility").with(actingAsService()));
    }

    /**
     * Se rechaza con 403 y mensaje de no disponible.
     */
    @Entonces("se rechaza con 403 y mensaje de no disponible")
    public void unavailableBlocksStart() throws Exception {
        response.andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value(containsString("no está disponible")));
    }

    /**
     * El alumno conserva XP y nodo superado.
     */
    @Entonces("el alumno conserva 500 XP y el nodo superado")
    public void studentKeepsXpAndPassed() {
        studentKeepsXp();
        nodeStaysPassed();
    }

    /**
     * Edita el nombre del nodo por PUT.
     */
    @Cuando("edito el nombre del nodo")
    public void renameNode() throws Exception {
        response = mvc.perform(put(API + "/nodes/" + nodeId)
                .with(actingAs(Roles.COURSE_PROFESSOR, professorId))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"Editado\",\"sort_order\":1,\"challenge_id\":\""
                        + challengeId + "\",\"mandatory\":false,\"lives_policy\":\"STANDARD\"}"));
        response.andExpect(status().isOk());
    }

    /**
     * Cambia la política de vidas del nodo por PATCH.
     */
    @Cuando("cambio la política de vidas del nodo")
    public void changeLivesPolicy() throws Exception {
        response = mvc.perform(patch(API + "/nodes/" + nodeId)
                .with(actingAs(Roles.COURSE_PROFESSOR, professorId))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"lives_policy\":\"RECOVERY\"}"));
        response.andExpect(status().isOk());
    }

    /**
     * Marca el nodo no disponible y lo vuelve a disponible.
     */
    @Cuando("marco el nodo no disponible y lo vuelvo a disponible")
    public void toggleAvailability() throws Exception {
        mvc.perform(patch(API + "/nodes/" + nodeId + "/availability")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"available\":false}"))
                .andExpect(status().isOk());
        response = mvc.perform(patch(API + "/nodes/" + nodeId + "/availability")
                .with(actingAs(Roles.COURSE_PROFESSOR, professorId))
                .contentType(MediaType.APPLICATION_JSON).content("{\"available\":true}"));
        response.andExpect(status().isOk());
    }

    /**
     * El log trae la edición con autoría del profesor y el campo cambiado.
     * @param field campo esperado en changedFields
     */
    @Entonces("el log trae una edición mía con {word}")
    public void logHasMyEditWithField(String field) throws Exception {
        mvc.perform(get(API + "/nodes/" + nodeId + "/edit-log")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].edited_by").value(professorId.toString()))
                .andExpect(jsonPath("$.data[0].edited_at").exists())
                .andExpect(jsonPath("$.data[0].changed_fields").value(hasItem(field)));
    }

    /**
     * El log cuenta un alumno afectado.
     */
    @Entonces("el log cuenta un alumno afectado")
    public void logCountsOneAffectedStudent() throws Exception {
        mvc.perform(get(API + "/nodes/" + nodeId + "/edit-log")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].affected_students").value(1));
    }

    private String createSection(String name, int sortOrder) throws Exception {
        String body = mvc.perform(post(API + "/courses/" + courseId + "/sections")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + name + "\",\"sort_order\":" + sortOrder + "}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    private String sectionIdByName(String name) throws Exception {
        String body = mvc.perform(get(API + "/courses/" + courseId)
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        List<String> ids = JsonPath.read(body,
                "$.data.sections[?(@.name == '" + name + "')].id");
        return ids.get(0);
    }

    private String createNode(String sectionId, String type, int sortOrder) throws Exception {
        return createNode(sectionId, type, sortOrder, UUID.randomUUID());
    }

    private String createNode(String sectionId, String type, int sortOrder, UUID challenge) throws Exception {
        return createNode(sectionId, type, sortOrder, challenge, false);
    }

    private String createNode(String sectionId, String type, int sortOrder, UUID challenge, boolean mandatory)
            throws Exception {
        motorCatalog.publish(challenge, com.utn.tpi.roadmap.models.NodeType.valueOf(type), professorId);
        String body = mvc.perform(post(API + "/sections/" + sectionId + "/nodes")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(nodeJson(type, sortOrder, challenge, mandatory)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    private String sectionId() throws Exception {
        String body = mvc.perform(get(API + "/courses/" + courseId)
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        List<String> ids = JsonPath.read(body, "$.data.sections[*].id");
        return ids.get(0);
    }

    private void addPrerequisite(String nodeId, String prerequisiteNodeId) throws Exception {
        mvc.perform(post(API + "/nodes/" + nodeId + "/prerequisites")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"prerequisite_node_id\":\"" + prerequisiteNodeId + "\"}"))
                .andExpect(status().isCreated());
    }

    private void enroll(UUID studentId, int lives) {
        StudentCourseEntity state = new StudentCourseEntity();
        state.setCourseCohortId(courseId);
        state.setStudentId(studentId);
        state.setActive(true);
        state.setLives(lives);
        studentCourses.save(state);
    }

    private static String nodeJson(String type, int sortOrder, UUID challengeId) {
        return nodeJson(type, sortOrder, challengeId, false);
    }

    private static String nodeJson(String type, int sortOrder, UUID challengeId, boolean mandatory) {
        return "{\"type\":\"" + type + "\",\"name\":\"node" + sortOrder + "-" + UUID.randomUUID()
                + "\",\"sort_order\":" + sortOrder + ",\"mandatory\":" + mandatory
                + ",\"challenge_id\":\"" + challengeId + "\",\"lives_policy\":\"STANDARD\"}";
    }

    private static String challengeNode(UUID challengeId) {
        return "{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"node-" + UUID.randomUUID()
                + "\",\"sort_order\":1,\"challenge_id\":\""
                + challengeId + "\",\"lives_policy\":\"STANDARD\"}";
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

    /**
     * Identidad técnica que ya validó el Gateway; el Motor consulta el gate.
     * @return post-procesador del request
     */
    private static RequestPostProcessor actingAsService() {
        return request -> {
            request.addHeader("X-Principal-Type", "service");
            request.addHeader("X-Organization-Id", com.utn.tpi.roadmap.support.TestOrganization.ID.toString());
            request.addHeader("X-Service-Id", "challenge-service");
            request.addHeader("X-Service-Scopes", "roadmap.gate.read");
            return request;
        };
    }
}
