package com.utn.tpi.roadmap.bddgraphview;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.support.FixedOwnershipClient;
import io.cucumber.java.Before;
import io.cucumber.java.es.Cuando;
import io.cucumber.java.es.Dado;
import io.cucumber.java.es.Entonces;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Pasos del grafo entero de un roadmap (HT-18, T-18.5): el profesor ve nodos,
 * aristas y layout completos, y el alumno sólo lo que no está oculto. Flujo
 * real contra H2 por HTTP.
 */
public class GraphViewBddSteps {

    /** Prefijo privado de la API. */
    private static final String API = "/api/roadmap";

    /** Contexto web con la cadena de seguridad real. */
    @Autowired
    private WebApplicationContext context;

    /** Pertenencia mutable por escenario. */
    @Autowired
    private FixedOwnershipClient ownership;

    /** Matrícula del alumno del escenario. */
    @Autowired
    private StudentCourseRepository studentCourses;

    /** Cliente HTTP de prueba. */
    private MockMvc mvc;

    /** Cohorte del escenario. */
    private UUID courseId;

    /** Profesor del escenario. */
    private UUID professorId;

    /** Alumno del escenario. */
    private UUID studentId;

    /** Roadmap principal del curso. */
    private String roadmapId;

    /** Unidad del escenario. */
    private String unitId;

    /** Temas por nombre. */
    private final Map<String, String> topics = new HashMap<>();

    /** Última respuesta del grafo. */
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
        roadmapId = null;
        unitId = null;
        topics.clear();
        response = null;
        ownership.setOwner(true);
        enrollStudent();
    }

    /**
     * Matricula al alumno del escenario para que pueda leer su roadmap.
     */
    private void enrollStudent() {
        StudentCourseEntity state = new StudentCourseEntity();
        state.setCourseCohortId(courseId);
        state.setStudentId(studentId);
        state.setActive(true);
        state.setLives(3);
        studentCourses.save(state);
    }

    /**
     * Una unidad con dos temas de lectura, creada por HTTP.
     * @param unit nombre de la unidad
     * @param first primer tema
     * @param second segundo tema
     */
    @Dado("la unidad {string} con los temas {string} y {string} en el grafo")
    public void unitWithTopics(String unit, String first, String second) throws Exception {
        String created = mvc.perform(json(post(API + "/courses/" + courseId + "/sections"),
                        "{\"name\":\"" + unit + "\",\"sort_order\":1}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        unitId = JsonPath.read(created, "$.data.id");
        topics.put(first, createTopic(first, 1));
        topics.put(second, createTopic(second, 2));
        String roadmap = mvc.perform(get(API + "/courses/" + courseId).with(professor()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        roadmapId = JsonPath.read(roadmap, "$.data.roadmap_id");
    }

    /**
     * Prerrequisito entre dos temas: se dibuja como requires.
     * @param target tema que queda bloqueado
     * @param source tema que hay que completar antes
     */
    @Dado("{string} pide completar {string}")
    public void requires(String target, String source) throws Exception {
        mvc.perform(json(post(API + "/nodes/" + topics.get(target) + "/prerequisites"),
                        "{\"prerequisite_node_id\":\"" + topics.get(source) + "\"}"))
                .andExpect(status().isCreated());
    }

    /**
     * Relación informativa entre dos temas.
     * @param source tema de origen
     * @param target tema de destino
     * @param type tipo del catálogo
     */
    @Dado("{string} se relaciona con {string} con el tipo {string}")
    public void relate(String source, String target, String type) throws Exception {
        mvc.perform(json(post(API + "/roadmaps/" + roadmapId + "/relations"),
                        "{\"source_id\":\"" + topics.get(source) + "\",\"target_id\":\"" + topics.get(target)
                                + "\",\"relation_type\":\"" + type + "\"}"))
                .andExpect(status().isCreated());
    }

    /**
     * El profesor movió el tema en la vista de grafo.
     * @param topic tema
     * @param x columna
     * @param y fila
     */
    @Dado("{string} está en la posición {int}, {int} del grafo")
    public void moveTopic(String topic, int x, int y) throws Exception {
        mvc.perform(json(patch(API + "/nodes/" + topics.get(topic)),
                        "{\"position_x\":" + x + ",\"position_y\":" + y + "}"))
                .andExpect(status().isOk());
    }

    /**
     * El profesor oculta un tipo de relación para el alumno.
     * @param type tipo a ocultar
     */
    @Dado("el profesor oculta el tipo {string}")
    public void hideType(String type) throws Exception {
        mvc.perform(json(put(API + "/roadmaps/" + roadmapId + "/hidden-relation-types"),
                        "{\"hidden_types\":[\"" + type + "\"]}"))
                .andExpect(status().isOk());
    }

    /**
     * El profesor del escenario deja de ser dueño de la cohorte.
     */
    @Dado("un profesor que no es dueño del curso")
    public void notTheOwner() {
        ownership.setOwner(false);
    }

    /**
     * El profesor pide el grafo del roadmap por id.
     */
    @Cuando("el profesor pide el grafo del roadmap")
    public void professorAsks() throws Exception {
        response = mvc.perform(get(API + "/roadmaps/" + roadmapId + "/graph").with(professor()));
    }

    /**
     * El alumno pide el grafo del roadmap por id.
     */
    @Cuando("el alumno pide el grafo del roadmap")
    public void studentAsks() throws Exception {
        response = mvc.perform(get(API + "/roadmaps/" + roadmapId + "/graph").with(student()));
    }

    /**
     * El profesor pide el grafo por la ruta del curso.
     */
    @Cuando("el profesor pide el grafo del curso")
    public void professorAsksByCourse() throws Exception {
        response = mvc.perform(get(API + "/courses/" + courseId + "/graph").with(professor()));
    }

    /**
     * El profesor pide el grafo de un roadmap inventado.
     */
    @Cuando("el profesor pide el grafo de un roadmap que no existe")
    public void professorAsksUnknown() throws Exception {
        response = mvc.perform(get(API + "/roadmaps/" + UUID.randomUUID() + "/graph").with(professor()));
    }

    /**
     * Los dos temas vienen como nodos de la unidad, y la unidad en el layout.
     * @param first primer tema
     * @param second segundo tema
     * @param unit unidad que los agrupa
     */
    @Entonces("el grafo tiene los nodos {string} y {string} en la unidad {string}")
    public void hasNodes(String first, String second, String unit) throws Exception {
        String body = okBody();
        for (String topic : List.of(first, second)) {
            List<String> sections = JsonPath.read(body,
                    "$.data.nodes[?(@.id == '" + topics.get(topic) + "')].section_id");
            assertEquals(List.of(unitId), sections, topic);
        }
        List<String> units = JsonPath.read(body, "$.data.layout.sections[*].name");
        assertTrue(units.contains(unit), units.toString());
    }

    /**
     * Hay exactamente una arista bloqueante de ese tipo entre los dos temas.
     * @param type tipo de la arista
     * @param source tema de origen
     * @param target tema de destino
     */
    @Entonces("el grafo tiene una arista {string} de {string} a {string} que afecta el desbloqueo")
    public void hasUnlockingEdge(String type, String source, String target) throws Exception {
        assertEquals(List.of(true), edgeUnlocks(type, source, target));
    }

    /**
     * Hay exactamente una arista informativa de ese tipo entre los dos temas.
     * @param type tipo de la arista
     * @param source tema de origen
     * @param target tema de destino
     */
    @Entonces("el grafo tiene una arista {string} de {string} a {string} que no afecta el desbloqueo")
    public void hasInformativeEdge(String type, String source, String target) throws Exception {
        assertEquals(List.of(false), edgeUnlocks(type, source, target));
    }

    /**
     * La posición guardada viaja y la que falta viene vacía.
     * @param moved tema movido
     * @param x columna esperada
     * @param y fila esperada
     * @param never tema que nunca se movió
     */
    @Entonces("{string} está en {int}, {int} y {string} no tiene posición")
    public void positions(String moved, int x, int y, String never) throws Exception {
        Map<String, Object> movedNode = nodeOf(okBody(), moved);
        Map<String, Object> neverMoved = nodeOf(okBody(), never);
        assertEquals(x, movedNode.get("x"));
        assertEquals(y, movedNode.get("y"));
        assertNull(neverMoved.get("x"));
        assertNull(neverMoved.get("y"));
    }

    /**
     * No llega ninguna arista de ese tipo.
     * @param type tipo de relación
     */
    @Entonces("el grafo no tiene aristas {string}")
    public void noEdgesOf(String type) throws Exception {
        List<Object> edges = JsonPath.read(okBody(), "$.data.edges[?(@.relation_type == '" + type + "')]");
        assertTrue(edges.isEmpty(), edges.toString());
    }

    /**
     * El tipo figura como oculto en el layout.
     * @param type tipo de relación
     */
    @Entonces("el layout marca oculto el tipo {string}")
    public void layoutHides(String type) throws Exception {
        List<String> hidden = JsonPath.read(okBody(), "$.data.layout.hidden_types");
        assertEquals(List.of(type), hidden);
    }

    /**
     * El alumno recibe las aristas ya filtradas, sin la configuración.
     */
    @Entonces("el layout no le dice qué tipos están ocultos")
    public void layoutHidesNothing() throws Exception {
        List<String> hidden = JsonPath.read(okBody(), "$.data.layout.hidden_types");
        assertTrue(hidden.isEmpty(), hidden.toString());
    }

    /**
     * La ruta por curso dibuja el roadmap principal.
     */
    @Entonces("el grafo es el del roadmap del curso")
    public void isTheCourseRoadmap() throws Exception {
        response.andExpect(status().isOk())
                .andExpect(jsonPath("$.data.roadmap_id").value(roadmapId))
                .andExpect(jsonPath("$.data.course_id").value(courseId.toString()));
    }

    /**
     * El pedido se rechazó con el código esperado.
     * @param httpStatus estado HTTP
     * @param code código del Problem Details
     */
    @Entonces("el pedido del grafo se rechaza con {int} y el código {word}")
    public void rejected(int httpStatus, String code) throws Exception {
        response.andExpect(status().is(httpStatus))
                .andExpect(jsonPath("$.code").value(code));
    }

    private String createTopic(String name, int sortOrder) throws Exception {
        String body = mvc.perform(json(post(API + "/sections/" + unitId + "/nodes"),
                        "{\"type\":\"CONTENT\",\"name\":\"" + name + "\",\"sort_order\":" + sortOrder
                                + ",\"mandatory\":true,\"lives_policy\":\"STANDARD\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    private List<Boolean> edgeUnlocks(String type, String source, String target) throws Exception {
        return JsonPath.read(okBody(), "$.data.edges[?(@.relation_type == '" + type + "' && @.source_id == '"
                + topics.get(source) + "' && @.target_id == '" + topics.get(target) + "')].affects_unlock");
    }

    private Map<String, Object> nodeOf(String body, String topic) {
        List<Map<String, Object>> nodes = JsonPath.read(body, "$.data.nodes[?(@.id == '" + topics.get(topic) + "')]");
        assertEquals(1, nodes.size(), topic);
        return nodes.get(0);
    }

    private String okBody() throws Exception {
        return response.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    private MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.with(professor()).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private RequestPostProcessor professor() {
        return as(Roles.COURSE_PROFESSOR, professorId);
    }

    private RequestPostProcessor student() {
        return as(Roles.STUDENT, studentId);
    }

    private static RequestPostProcessor as(String role, UUID userId) {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            request.addHeader("X-User-Id", userId.toString());
            request.addHeader("X-User-Roles", role);
            return request;
        };
    }
}
