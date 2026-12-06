package com.utn.tpi.roadmap.bdd;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.dtos.GraphDtos.NodeRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionRequest;
import com.utn.tpi.roadmap.entities.ContentReadingEntity;
import com.utn.tpi.roadmap.entities.NodePrerequisiteEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.ContentReadingRepository;
import com.utn.tpi.roadmap.repositories.NodePrerequisiteRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.services.GraphService;
import com.utn.tpi.roadmap.support.InventoryHttpScenario;
import io.cucumber.java.Before;
import io.cucumber.java.es.Cuando;
import io.cucumber.java.es.Dado;
import io.cucumber.java.es.Entonces;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Pasos HTTP de los escenarios BDD del Gate (T-15.6) y del pre-chequeo del alumno (HU-48, T-31.5). */
public class GateEligibilityBddSteps {

    /** Prefijo privado expuesto por Roadmap. */
    private static final String API = "/api/roadmap";

    /** Tablas funcionales que un GET del Gate nunca debe modificar. */
    private static final List<String> STATE_TABLES = List.of(
            "student_course", "content_reading", "completed_node", "node_unlock", "xp_movement");

    /** Contexto web con filtros y advice reales. */
    @Autowired
    private WebApplicationContext context;

    /** Construcción del grafo del escenario. */
    @Autowired
    private GraphService graph;

    /** Matrículas funcionales. */
    @Autowired
    private StudentCourseRepository studentCourses;

    /** Estado archivado del roadmap. */
    @Autowired
    private RoadmapRepository roadmaps;

    /** Lecturas obligatorias. */
    @Autowired
    private ContentReadingRepository readings;

    /** Aristas del grafo. */
    @Autowired
    private NodePrerequisiteRepository prerequisites;

    /** Accounting guionado, sin red. */
    @Autowired
    private InventoryHttpScenario inventory;

    /** Conteo independiente de las tablas funcionales. */
    @Autowired
    private JdbcTemplate jdbc;

    /** Cliente MVC contra el stack HTTP de Spring. */
    private MockMvc mvc;

    /** Curso aislado del escenario. */
    private UUID courseId;

    /** Alumno aislado del escenario. */
    private UUID studentId;

    /** Desafío estándar consultado. */
    private UUID standardNodeId;

    /** Desafío de recuperación consultado. */
    private UUID recoveryNodeId;

    /** Contenido obligatorio del escenario. */
    private UUID mandatoryContentId;

    /** Respuestas obtenidas en orden. */
    private final java.util.ArrayList<ResultActions> responses = new java.util.ArrayList<>();

    /** Foto de las tablas antes del GET idempotente. */
    private Map<String, Long> stateBefore;

    /** Prepara datos y doble externos independientes por escenario. */
    @Before
    public void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        courseId = UUID.randomUUID();
        studentId = UUID.randomUUID();
        standardNodeId = null;
        recoveryNodeId = null;
        mandatoryContentId = null;
        responses.clear();
        stateBefore = Map.of();
        inventory.reset();
    }

    /** Matricula al alumno activo. */
    @Dado("un alumno inscripto para evaluar el Gate")
    public void enrolledStudent() {
        StudentCourseEntity state = new StudentCourseEntity();
        state.setCourseCohortId(courseId);
        state.setStudentId(studentId);
        state.setActive(true);
        studentCourses.save(state);
    }

    /** Mantiene al alumno sin matrícula. */
    @Dado("un alumno no matriculado para evaluar el Gate")
    public void studentWithoutEnrollment() {
        // La ausencia de fila es el estado funcional que debe observar el Gate.
    }

    /** Crea un desafío sin contenido obligatorio ni prerrequisitos. */
    @Dado("un desafío estándar sin bloqueos para el Gate")
    public void standardChallengeWithoutBlocks() {
        UUID sectionId = createSection("BDD Gate libre");
        standardNodeId = createChallenge(sectionId, 1, LivesPolicy.STANDARD);
    }

    /** Crea un desafío y archiva su roadmap. */
    @Dado("un desafío estándar de un curso archivado")
    public void challengeInArchivedCourse() {
        standardChallengeWithoutBlocks();
        RoadmapEntity roadmap = roadmaps.findByCourseCohortIdAndPrimaryTrue(courseId).orElseThrow();
        roadmap.setArchived(true);
        roadmaps.save(roadmap);
    }

    /** Crea contenido obligatorio y un prerrequisito sin superar. */
    @Dado("un desafío con contenido obligatorio y prerrequisito pendientes")
    public void challengeWithReadingAndPrerequisitePending() {
        UUID sectionId = createSection("BDD Gate precedencia");
        mandatoryContentId = graph.createNode(sectionId, new NodeRequest(NodeType.CONTENT,uniqueName("Lectura BDD"),1,null,true,LivesPolicy.STANDARD,null,null,null,null,null,null,null,null,null,null,null,null,null,null,null, null, null, null)).id();
        UUID prerequisiteId = createChallenge(sectionId, 2, LivesPolicy.STANDARD);
        standardNodeId = createChallenge(sectionId, 3, LivesPolicy.STANDARD);
        NodePrerequisiteEntity edge = new NodePrerequisiteEntity();
        edge.setNodeId(standardNodeId);
        edge.setPrerequisiteNodeId(prerequisiteId);
        prerequisites.save(edge);
    }

    /** Crea desafíos estándar y de recuperación con cero vidas. */
    @Dado("desafíos estándar y de recuperación con cero vidas totales")
    public void standardAndRecoveryWithoutLives() {
        UUID sectionId = createSection("BDD Gate vidas");
        standardNodeId = createChallenge(sectionId, 1, LivesPolicy.STANDARD);
        recoveryNodeId = createChallenge(sectionId, 2, LivesPolicy.RECOVERY);
        inventory.setLives(0, 0);
    }

    /** Crea un desafío de recuperación para un alumno con una vida libre (#236). */
    @Dado("un desafío de recuperación con vidas libres")
    public void recoveryWithFreeLives() {
        UUID sectionId = createSection("BDD Gate recuperación");
        recoveryNodeId = createChallenge(sectionId, 1, LivesPolicy.RECOVERY);
        inventory.setLives(1, 0);
    }

    /** Ejecuta el GET del desafío de recuperación. */
    @Cuando("Motor consulta la elegibilidad del desafío de recuperación")
    public void motorQueriesRecoveryChallenge() throws Exception {
        responses.add(call(recoveryNodeId));
    }

    /** Ejecuta dos veces exactamente el mismo GET. */
    @Cuando("Motor consulta dos veces la elegibilidad")
    public void motorQueriesTwice() throws Exception {
        stateBefore = persistentState();
        responses.add(call(standardNodeId));
        responses.add(call(standardNodeId));
    }

    /** Ejecuta el GET del desafío estándar. */
    @Cuando("Motor consulta la elegibilidad del desafío estándar")
    public void motorQueriesStandardChallenge() throws Exception {
        responses.add(call(standardNodeId));
    }

    /** Consulta primero sin lectura y después de registrar la lectura. */
    @Cuando("Motor consulta antes y después de registrar la lectura requerida")
    public void motorQueriesAroundRequiredReading() throws Exception {
        responses.add(call(standardNodeId));
        readings.save(ContentReadingEntity.builder().studentId(studentId).nodeId(mandatoryContentId).build());
        responses.add(call(standardNodeId));
    }

    /** Consulta vidas, recuperación y finalmente simula la caída externa. */
    @Cuando("Motor consulta ambos desafíos y luego Accounting deja de estar disponible")
    public void motorQueriesLivesRecoveryAndOutage() throws Exception {
        responses.add(call(standardNodeId));
        responses.add(call(recoveryNodeId));
        inventory.setUnavailable();
        responses.add(call(standardNodeId));
    }

    /** Ambas consultas son la misma decisión habilitada. */
    @Entonces("ambas respuestas del Gate son habilitadas")
    public void bothResponsesAreEligible() throws Exception {
        assertEquals(2, responses.size());
        for (ResultActions response : responses) {
            response.andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.eligible").value(true))
                    .andExpect(jsonPath("$.data.reason").value((Object) null))
                    .andExpect(jsonPath("$.data.course_cohort_id").value(courseId.toString()));
        }
    }

    /** Verifica que el GET no escribió en ninguna tabla funcional. */
    @Entonces("las consultas de elegibilidad no modifican el estado persistido")
    public void eligibilityDoesNotModifyState() {
        assertEquals(stateBefore, persistentState());
    }

    /** Bloqueo funcional con HTTP 200. */
    @Entonces("el Gate responde 200 con motivo {string}")
    public void gateReturnsFunctionalReason(String reason) throws Exception {
        responses.getFirst().andExpect(status().isOk())
                .andExpect(jsonPath("$.data.eligible").value(false))
                .andExpect(jsonPath("$.data.reason").value(reason))
                .andExpect(jsonPath("$.data.course_cohort_id").value(courseId.toString()));
    }

    /** La lectura se evalúa antes que los prerrequisitos. */
    @Entonces("el primer motivo es {string} y el segundo {string}")
    public void reasonsKeepTheirOrder(String first, String second) throws Exception {
        responses.get(0).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.reason").value(first))
                .andExpect(jsonPath("$.data.course_cohort_id").value(courseId.toString()));
        responses.get(1).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.reason").value(second))
                .andExpect(jsonPath("$.data.course_cohort_id").value(courseId.toString()));
    }

    /** Cero vidas bloquea STANDARD, pero no RECOVERY. */
    @Entonces("el estándar devuelve {string} y recuperación queda habilitada")
    public void standardIsBlockedAndRecoveryAllowed(String reason) throws Exception {
        responses.get(0).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.eligible").value(false))
                .andExpect(jsonPath("$.data.reason").value(reason))
                .andExpect(jsonPath("$.data.course_cohort_id").value(courseId.toString()));
        responses.get(1).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.eligible").value(true))
                .andExpect(jsonPath("$.data.reason").value((Object) null))
                .andExpect(jsonPath("$.data.course_cohort_id").value(courseId.toString()));
    }

    /** La caída es un bloqueo con motivo (T-31.1): nunca un 503, ni no_lives, ni habilita. */
    @Entonces("la caída de Accounting devuelve {string} sin habilitar el Gate")
    public void accountingOutageIsOriginUnavailable(String reason) throws Exception {
        responses.get(2).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.eligible").value(false))
                .andExpect(jsonPath("$.data.reason").value(reason))
                .andExpect(jsonPath("$.data.course_cohort_id").value(courseId.toString()));
    }

    /** El alumno pregunta con su sesión, sin studentId en el path (HU-48, T-31.5). */
    @Cuando("el alumno consulta con su sesión la elegibilidad del desafío")
    public void studentQueriesOwnEligibility() throws Exception {
        stateBefore = persistentState();
        responses.add(mvc.perform(get(studentUrl(standardNodeId)).with(actingAsStudent())));
    }

    /** Un servicio no tiene alumno en su token: el pre-chequeo no es para él. */
    @Cuando("un servicio consulta el pre-chequeo del alumno")
    public void serviceQueriesStudentPreCheck() throws Exception {
        responses.add(mvc.perform(get(studentUrl(standardNodeId)).with(actingAsService())));
    }

    /** Mismo motivo funcional que recibe el Motor. */
    @Entonces("el alumno recibe el motivo {string}")
    public void studentGetsReason(String reason) throws Exception {
        responses.getFirst().andExpect(status().isOk())
                .andExpect(jsonPath("$.data.eligible").value(false))
                .andExpect(jsonPath("$.data.reason").value(reason))
                .andExpect(jsonPath("$.data.course_cohort_id").value(courseId.toString()));
    }

    /** El Motor dio de baja el desafío del nodo estándar (CHALLENGE_ARCHIVED). */
    @Dado("el Motor dio de baja el desafío estándar")
    public void motorArchivedTheStandardChallenge() {
        UUID challengeId = jdbc.queryForObject("SELECT challenge_id FROM node WHERE id = ?", UUID.class,
                standardNodeId);
        graph.markChallengeUnavailable(challengeId, null);
    }

    /** El profesor apagó el nodo estándar. */
    @Dado("el profesor apagó el desafío estándar")
    public void professorTurnedTheStandardChallengeOff() {
        graph.updateAvailability(standardNodeId, false);
    }

    /**
     * A quien no está en la cohorte solo le llega el motivo: nada del desafío ni de su unidad.
     * @throws Exception si falla la lectura
     */
    @Entonces("la respuesta del alumno no incluye datos del desafío")
    public void studentAnswerHasNoNodeDetails() throws Exception {
        responses.getFirst()
                .andExpect(jsonPath("$.data.challenge_id").value((Object) null))
                .andExpect(jsonPath("$.data.custom_parameters").value((Object) null))
                .andExpect(jsonPath("$.data.course_section_id").value((Object) null))
                .andExpect(jsonPath("$.data.challenge_type").value((Object) null))
                .andExpect(jsonPath("$.data.ai_allowed").value(false));
    }

    /** Habilitado, con el tipo de intento que el front manda al Motor. */
    @Entonces("el alumno queda habilitado con el tipo de intento {string}")
    public void studentIsEligible(String attemptType) throws Exception {
        responses.getFirst().andExpect(status().isOk())
                .andExpect(jsonPath("$.data.eligible").value(true))
                .andExpect(jsonPath("$.data.reason").value((Object) null))
                .andExpect(jsonPath("$.data.attempt_type").value(attemptType))
                .andExpect(jsonPath("$.data.course_cohort_id").value(courseId.toString()));
    }

    /** El endpoint del alumno exige un alumno autenticado. */
    @Entonces("el pre-chequeo del alumno responde 403")
    public void studentPreCheckIsForbidden() throws Exception {
        responses.getFirst().andExpect(status().isForbidden());
    }

    private String studentUrl(UUID nodeId) {
        return API + "/courses/" + courseId + "/nodes/" + nodeId + "/eligibility";
    }

    /** Alumno autenticado por el Gateway con su JWT. */
    private RequestPostProcessor actingAsStudent() {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            request.addHeader("X-User-Id", studentId.toString());
            request.addHeader("X-User-Roles", "STUDENT");
            return request;
        };
    }

    private UUID createSection(String name) {
        return graph.createSection(courseId, new SectionRequest(uniqueName(name), 1)).id();
    }

    private UUID createChallenge(UUID sectionId, int order, LivesPolicy policy) {
        return graph.createNode(sectionId, new NodeRequest(NodeType.PRACTICAL_CHALLENGE,uniqueName("Desafío BDD"),order,UUID.randomUUID(),true,policy,null,null,null,null,null,null,null,null,null,null,null,null,null,null,null, null, null, null)).id();
    }

    private ResultActions call(UUID nodeId) throws Exception {
        String url = API + "/courses/" + courseId + "/students/" + studentId
                + "/nodes/" + nodeId + "/eligibility";
        return mvc.perform(get(url).with(actingAsService()).header("X-Request-Id", "bdd-gate"));
    }

    private Map<String, Long> persistentState() {
        Map<String, Long> state = new LinkedHashMap<>();
        for (String table : STATE_TABLES) {
            Long count = jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Long.class);
            state.put(table, count);
        }
        return state;
    }

    private static String uniqueName(String prefix) {
        return prefix + " " + UUID.randomUUID();
    }

    /** Identidad técnica que el Gateway ya validó. */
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
