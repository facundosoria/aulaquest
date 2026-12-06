package com.utn.tpi.roadmap.bdd;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.dtos.GraphDtos.NodeRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionRequest;
import com.utn.tpi.roadmap.entities.CompletedNodeEntity;
import com.utn.tpi.roadmap.entities.ContentReadingEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.services.GraphService;
import com.utn.tpi.roadmap.support.InventoryHttpScenario;
import com.utn.tpi.roadmap.support.FixedMotorCatalogClient;
import io.cucumber.java.Before;
import io.cucumber.java.es.Cuando;
import io.cucumber.java.es.Dado;
import io.cucumber.java.es.Entonces;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Pasos de los escenarios de progreso con motivo de bloqueo (HU-14).
 * El grafo se arma por el servicio, el estado del alumno por repositorios y
 * el progreso se consulta por HTTP con los headers del Gateway. Las vidas
 * salen del doble de Inventario, sin red.
 */
public class ProgressBlockReasonBddSteps {

    /** Prefijo privado de la API. */
    private static final String API = "/api/roadmap";

    /** Contexto web con la cadena de seguridad real. */
    @Autowired
    private WebApplicationContext context;

    /** Alta de secciones, nodos, prerrequisitos y disponibilidad. */
    @Autowired
    private GraphService graph;

    /** Matrículas funcionales. */
    @Autowired
    private StudentCourseRepository studentCourses;

    /** Estado archivado del roadmap. */
    @Autowired
    private RoadmapRepository roadmaps;

    /** Nodos superados. */
    @Autowired
    private CompletedNodeRepository completedNodes;

    /** Accounting guionado, compartido entre escenarios y reseteado en cada uno. */
    @Autowired
    private InventoryHttpScenario inventory;

    /** Catálogo del Motor compartido: debe publicar los desafíos. */
    @Autowired
    private FixedMotorCatalogClient motorCatalog;

    /** Cliente MVC contra el stack HTTP de Spring. */
    private MockMvc mvc;

    /** Cohorte aislada del escenario. */
    private UUID courseId;

    /** Alumno aislado del escenario. */
    private UUID studentId;

    /** Sección donde se crean los nodos. */
    private UUID sectionId;

    /** Desafío bajo prueba (el estándar). */
    private UUID challengeId;

    /** Desafío de recuperación, si el escenario lo usa. */
    private UUID recoveryId;

    /** Respuesta del progreso. */
    private ResultActions response;

    /** Prepara datos y dobles independientes por escenario. */
    @Before
    public void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        motorCatalog.setMode(FixedMotorCatalogClient.Mode.PUBLISHED);
        inventory.reset();
        courseId = UUID.randomUUID();
        studentId = UUID.randomUUID();
        sectionId = null;
        challengeId = null;
        recoveryId = null;
        response = null;
    }

    /** Matricula al alumno activo. */
    @Dado("un alumno inscripto en el curso del progreso")
    public void enrolledStudent() {
        StudentCourseEntity state = new StudentCourseEntity();
        state.setCourseCohortId(courseId);
        state.setStudentId(studentId);
        state.setActive(true);
        studentCourses.save(state);
    }

    /** La ausencia de fila de matrícula es el estado a observar. */
    @Dado("un alumno sin matrícula en el curso del progreso")
    public void studentWithoutEnrollment() {
        // Sin fila en student_course: el progreso debe rechazarlo.
    }

    /** Desafío estándar sin lecturas ni prerrequisitos. */
    @Dado("un desafío estándar sin bloqueos en el progreso")
    public void freeStandardChallenge() {
        challengeId = createChallenge(LivesPolicy.STANDARD, 1);
    }

    /** Lectura obligatoria en la unidad y un desafío detrás. */
    @Dado("un desafío con una lectura obligatoria sin leer en el progreso")
    public void challengeWithPendingReading() {
        graph.createNode(section(), new NodeRequest(NodeType.CONTENT,uniqueName("Lectura"),1,null,true,LivesPolicy.STANDARD,null,null,null,null,null,null,null,null,null,null,null,null,null,null,null, null, null, null));
        challengeId = createChallenge(LivesPolicy.STANDARD, 2);
    }

    /** Desafío con una arista hacia otro desafío no superado. */
    @Dado("un desafío con un prerrequisito sin superar en el progreso")
    public void challengeWithPendingPrerequisite() {
        UUID prerequisite = createChallenge(LivesPolicy.STANDARD, 1);
        challengeId = createChallenge(LivesPolicy.STANDARD, 2);
        graph.addPrerequisite(challengeId, prerequisite);
    }

    /** Un desafío de cada política de vidas. */
    @Dado("desafíos estándar y de recuperación en el progreso")
    public void standardAndRecoveryChallenges() {
        challengeId = createChallenge(LivesPolicy.STANDARD, 1);
        recoveryId = createChallenge(LivesPolicy.RECOVERY, 2);
    }

    /** Todas las vidas actuales están reservadas. */
    @Dado("el alumno tiene cero vidas totales")
    public void studentWithoutCurrentLives() {
        inventory.setLives(0, 0);
    }

    /** Le queda una vida sin reservar. */
    @Dado("el alumno tiene vidas libres")
    public void studentWithFreeLives() {
        inventory.setLives(2, 1);
    }

    /** Archiva el roadmap del curso. */
    @Dado("el curso del progreso está archivado")
    public void archivedCourse() {
        RoadmapEntity roadmap = roadmaps.findByCourseCohortIdAndPrimaryTrue(courseId).orElseThrow();
        roadmap.setArchived(true);
        roadmaps.save(roadmap);
    }

    /** El docente apaga la disponibilidad del nodo. */
    @Dado("el docente deshabilitó ese nodo")
    public void professorDisabledNode() {
        graph.updateAvailability(challengeId, false);
    }

    /** Registra el desafío como superado. */
    @Dado("el alumno ya superó ese desafío")
    public void studentCompletedChallenge() {
        completedNodes.save(CompletedNodeEntity.builder().studentId(studentId).nodeId(challengeId).build());
    }

    /**
     * Pide el progreso con rol de estudiante.
     * @throws Exception si falla el request
     */
    @Cuando("el alumno consulta su progreso")
    public void requestProgress() throws Exception {
        response = mvc.perform(get(API + "/courses/" + courseId + "/students/" + studentId + "/progress")
                .with(actingAs(Roles.STUDENT, studentId)));
    }

    /**
     * Estado y motivo del desafío bajo prueba.
     * @param expectedStatus locked, enabled o completed
     * @param expectedReason valor publicado del motivo
     * @throws Exception si falla la aserción
     */
    @Entonces("el nodo figura {string} con motivo {string}")
    public void nodeHasReason(String expectedStatus, String expectedReason) throws Exception {
        Map<String, Object> node = nodeOf(challengeId);
        assertEquals(expectedStatus, node.get("status"));
        assertEquals(expectedReason, node.get("block_reason"));
    }

    /**
     * Estado del desafío bajo prueba sin motivo; el campo debe venir explícito en null.
     * @param expectedStatus enabled o completed
     * @throws Exception si falla la aserción
     */
    @Entonces("el nodo figura {string} con motivo vacío")
    public void nodeHasNoReason(String expectedStatus) throws Exception {
        Map<String, Object> node = nodeOf(challengeId);
        assertEquals(expectedStatus, node.get("status"));
        assertNull(node.get("block_reason"));
        assertEquals(true, node.containsKey("block_reason"), "block_reason debe estar siempre presente");
    }

    /**
     * El desafío estándar queda bloqueado por el motivo dado.
     * @param expectedStatus estado esperado
     * @param expectedReason motivo esperado
     * @throws Exception si falla la aserción
     */
    @Entonces("el nodo estándar figura {string} con motivo {string}")
    public void standardNodeHasReason(String expectedStatus, String expectedReason) throws Exception {
        nodeHasReason(expectedStatus, expectedReason);
    }

    /**
     * El desafío de recuperación sigue habilitado.
     * @param expectedStatus estado esperado
     * @throws Exception si falla la aserción
     */
    @Entonces("el nodo de recuperación figura {string} con motivo vacío")
    public void recoveryNodeHasNoReason(String expectedStatus) throws Exception {
        Map<String, Object> node = nodeOf(recoveryId);
        assertEquals(expectedStatus, node.get("status"));
        assertNull(node.get("block_reason"));
    }

    /**
     * El desafío de recuperación queda bloqueado por el motivo dado (#236).
     * @param expectedStatus estado esperado
     * @param expectedReason motivo esperado
     * @throws Exception si falla la aserción
     */
    @Entonces("el nodo de recuperación figura {string} con motivo {string}")
    public void recoveryNodeHasReason(String expectedStatus, String expectedReason) throws Exception {
        Map<String, Object> node = nodeOf(recoveryId);
        assertEquals(expectedStatus, node.get("status"));
        assertEquals(expectedReason, node.get("block_reason"));
    }

    /**
     * Un alumno sin matrícula no ve el progreso.
     * @throws Exception si falla la aserción
     */
    @Entonces("el progreso responde 403")
    public void progressIsForbidden() throws Exception {
        response.andExpect(status().isForbidden());
    }

    private Map<String, Object> nodeOf(UUID nodeId) throws Exception {
        String body = response.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        List<Map<String, Object>> found = JsonPath.read(body, "$.data.nodes[?(@.node_id=='" + nodeId + "')]");
        assertEquals(1, found.size(), "el nodo debe aparecer una sola vez en el progreso");
        return found.get(0);
    }

    private UUID section() {
        if (sectionId == null) {
            sectionId = graph.createSection(courseId, new SectionRequest(uniqueName("Unidad progreso"), 1)).id();
        }
        return sectionId;
    }

    private UUID createChallenge(LivesPolicy policy, int order) {
        return graph.createNode(section(), new NodeRequest(NodeType.PRACTICAL_CHALLENGE,uniqueName("Desafío"),order,UUID.randomUUID(),true,policy,null,null,null,null,null,null,null,null,null,null,null,null,null,null,null, null, null, null)).id();
    }

    private static String uniqueName(String prefix) {
        return prefix + " " + UUID.randomUUID();
    }

    /** Headers que inyecta el Gateway. */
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
