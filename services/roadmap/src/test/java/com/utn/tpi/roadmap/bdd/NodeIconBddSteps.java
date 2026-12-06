package com.utn.tpi.roadmap.bdd;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.dtos.ProgressDtos.ChallengeResult;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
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

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Pasos de los escenarios del ícono del nodo (HU-43, T-43.5): elegir uno del catálogo,
 * rechazar uno fuera del catálogo y confirmar que cambiarlo no afecta el progreso ya
 * alcanzado. Flujo real contra H2 por HTTP, con dobles fijos para pertenencia y Motor.
 */
public class NodeIconBddSteps {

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

    /** Pertenencia mutable por escenario (ya la setea "un profesor dueño de la cohorte"). */
    @Autowired
    private FixedOwnershipClient ownership;

    /** Catálogo del Motor mutable por escenario. */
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
        challengeId = UUID.randomUUID();
        nodeId = null;
        response = null;
        ownership.setOwner(true);
        motorCatalog.setMode(FixedMotorCatalogClient.Mode.PUBLISHED);
        motorCatalog.setOwner(professorId);
    }

    /**
     * Un nodo de desafío sin ícono elegido.
     */
    @Dado("un nodo de desafío sin ícono elegido")
    public void challengeNodeWithoutIcon() throws Exception {
        String sectionId = createSection();
        nodeId = createNode(sectionId, challengeId);
    }

    /**
     * Le elijo un ícono por PATCH (del catálogo o no, según el escenario).
     * @param iconKey clave de ícono pedida
     */
    @Cuando("le elijo el ícono {word}")
    public void chooseIcon(String iconKey) throws Exception {
        response = mvc.perform(patch(API + "/nodes/" + nodeId).with(professor())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"icon_key\":\"" + iconKey.toUpperCase() + "\"}"));
    }

    /**
     * El nodo queda con el ícono pedido.
     * @param iconKey clave de ícono esperada
     */
    @Entonces("el nodo queda con el ícono {word}")
    public void nodeHasIcon(String iconKey) throws Exception {
        response.andExpect(status().isOk())
                .andExpect(jsonPath("$.data.icon_key").value(iconKey.toUpperCase()));
    }

    /**
     * Se rechaza con 400.
     */
    @Entonces("se rechaza con 400")
    public void rejectedAsBadRequest() throws Exception {
        response.andExpect(status().isBadRequest());
    }

    /**
     * El nodo sigue sin ícono elegido.
     */
    @Entonces("el nodo sigue sin ícono elegido")
    public void nodeStillHasNoIcon() throws Exception {
        mvc.perform(patch(API + "/nodes/" + nodeId).with(professor())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.icon_key").doesNotExist());
    }

    /**
     * Un nodo del tipo pedido, sin ícono (T-32.5). Los desafíos se publican en el Motor;
     * el examen va sin desafío asociado.
     * @param type tipo de nodo
     */
    @Dado("un nodo de tipo {word} sin ícono elegido")
    public void nodeOfTypeWithoutIcon(String type) throws Exception {
        String sectionId = createSection();
        NodeType nodeType = NodeType.valueOf(type);
        String challengeField = "";
        if (nodeType.isChallenge()) {
            motorCatalog.publish(challengeId, nodeType, professorId);
            challengeField = ",\"challenge_id\":\"" + challengeId + "\"";
        }
        // Un examen siempre exige un tiempo límite mayor que cero (PAR-20).
        String timeLimitField = nodeType == NodeType.EXAM ? ",\"time_limit_minutes\":30" : "";
        String body = mvc.perform(post(API + "/sections/" + sectionId + "/nodes").with(professor())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"" + type + "\",\"name\":\"node-" + UUID.randomUUID()
                                + "\",\"sort_order\":1" + challengeField
                                + ",\"mandatory\":false,\"lives_policy\":\"STANDARD\""
                                + timeLimitField + "}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        nodeId = JsonPath.read(body, "$.data.id");
    }

    /**
     * El PATCH del ícono responde el estado esperado.
     * @param expected estado HTTP
     */
    @Entonces("elegir el ícono responde {int}")
    public void iconPatchResponds(int expected) throws Exception {
        response.andExpect(status().is(expected));
    }

    /**
     * Cambio el tipo del nodo por PATCH.
     * @param type tipo nuevo
     */
    @Cuando("lo paso a tipo {word}")
    public void changeType(String type) throws Exception {
        markUnavailableIfContent(type);
        response = mvc.perform(patch(API + "/nodes/" + nodeId).with(professor())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"type\":\"" + type + "\"}"));
    }

    /**
     * Un CONTENT disponible necesita material: los escenarios de ícono primero
     * lo apagan para poder cambiar el tipo sin violar node.content-required.
     * @param type tipo destino
     */
    private void markUnavailableIfContent(String type) throws Exception {
        if ("CONTENT".equals(type)) {
            mvc.perform(patch(API + "/nodes/" + nodeId + "/availability").with(professor())
                            .contentType(MediaType.APPLICATION_JSON).content("{\"available\":false}"))
                    .andExpect(status().isOk());
        }
    }

    /**
     * Cambio el tipo y elijo un ícono en el mismo PATCH.
     * @param type tipo nuevo
     * @param iconKey clave de ícono pedida
     */
    @Cuando("lo paso a tipo {word} con el ícono {word}")
    public void changeTypeWithIcon(String type, String iconKey) throws Exception {
        markUnavailableIfContent(type);
        response = mvc.perform(patch(API + "/nodes/" + nodeId).with(professor())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"type\":\"" + type + "\",\"icon_key\":\"" + iconKey.toUpperCase() + "\"}"));
    }

    /**
     * El PATCH rechazado no cambió nada: el nodo conserva su tipo y su ícono.
     * @param type tipo esperado
     * @param iconKey clave de ícono esperada
     */
    @Entonces("el nodo sigue siendo {word} con el ícono {word}")
    public void nodeKeepsTypeAndIcon(String type, String iconKey) throws Exception {
        mvc.perform(patch(API + "/nodes/" + nodeId).with(professor())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.type").value(type))
                .andExpect(jsonPath("$.data.icon_key").value(iconKey.toUpperCase()));
    }

    /**
     * El nodo ya no tiene ícono.
     */
    @Entonces("el nodo queda sin ícono")
    public void nodeHasNoIcon() throws Exception {
        response.andExpect(status().isOk())
                .andExpect(jsonPath("$.data.icon_key").doesNotExist());
    }

    private String createSection() throws Exception {
        String body = mvc.perform(post(API + "/courses/" + courseId + "/sections").with(professor())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Unidad\",\"sort_order\":1}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    private String createNode(String sectionId, UUID challenge) throws Exception {
        motorCatalog.publish(challenge, com.utn.tpi.roadmap.models.NodeType.PRACTICAL_CHALLENGE, professorId);
        String body = mvc.perform(post(API + "/sections/" + sectionId + "/nodes").with(professor())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"node-" + UUID.randomUUID()
                                + "\",\"sort_order\":1,\"challenge_id\":\"" + challenge
                                + "\",\"mandatory\":false,\"lives_policy\":\"STANDARD\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    /**
     * Un alumno que ya superó el desafío de ese nodo, en un nodo sin ícono elegido todavía.
     * Nombre de paso propio (no el de editor.feature): los campos de estado del escenario
     * no se comparten entre clases de steps.
     */
    @Dado("un alumno que ya superó el desafío de ese nodo con 500 XP")
    public void studentAlreadyPassedTheChallenge() throws Exception {
        String sectionId = createSection();
        nodeId = createNode(sectionId, challengeId);
        enroll(studentId, 3);
        progressService.recordResult(UUID.randomUUID(),
                new ChallengeResult(courseId, studentId, challengeId, 500, true));
    }

    /**
     * El alumno conserva sus 500 XP. Nombre de paso propio, ver nota arriba.
     */
    @Entonces("el alumno conserva sus 500 XP")
    public void studentKeepsXp() {
        StudentCourseEntity state =
                studentCourses.findByCourseCohortIdAndStudentId(courseId, studentId).orElseThrow();
        assertEquals(500, state.getTotalXp());
    }

    /**
     * El nodo sigue superado para el alumno. Nombre de paso propio, ver nota arriba.
     */
    @Entonces("el nodo sigue superado para el alumno")
    public void nodeStaysPassed() {
        assertTrue(completedNodes.existsByStudentIdAndNodeId(studentId, UUID.fromString(nodeId)));
    }

    private void enroll(UUID studentId, int lives) {
        StudentCourseEntity state = new StudentCourseEntity();
        state.setCourseCohortId(courseId);
        state.setStudentId(studentId);
        state.setActive(true);
        state.setLives(lives);
        studentCourses.save(state);
    }

    /**
     * Headers que inyecta el Gateway.
     * @return post-procesador del request
     */
    private RequestPostProcessor professor() {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            request.addHeader("X-User-Id", professorId.toString());
            request.addHeader("X-User-Roles", Roles.COURSE_PROFESSOR);
            return request;
        };
    }
}
