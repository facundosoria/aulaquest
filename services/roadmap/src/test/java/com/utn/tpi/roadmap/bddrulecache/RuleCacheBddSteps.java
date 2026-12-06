package com.utn.tpi.roadmap.bddrulecache;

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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Pasos de la caché de reglas del gate (HT-18, T-18.4): una edición confirmada
 * rige en la siguiente consulta. Flujo real contra H2 por HTTP, con la caché
 * encendida y medido sobre el avance del alumno, que usa el mismo gate.
 */
public class RuleCacheBddSteps {

    // Agregar un prerrequisito congela el desbloqueo de quien ya lo alcanzaba
    // (HU-13, CA4): por eso la caché se prueba con un segundo alumno inscripto
    // después de la edición, y el primero sólo sirve para cargar la foto.

    /** Prefijo privado de la API. */
    private static final String API = "/api/roadmap";

    /** Contexto web con la cadena de seguridad real. */
    @Autowired
    private WebApplicationContext context;

    /** Pertenencia mutable por escenario. */
    @Autowired
    private FixedOwnershipClient ownership;

    /** Matrícula de los alumnos en la cohorte. */
    @Autowired
    private StudentCourseRepository studentCourses;

    /** Cliente HTTP de prueba. */
    private MockMvc mvc;

    /** Cohorte del escenario. */
    private UUID courseId;

    /** Profesor del escenario. */
    private UUID professorId;

    /** Alumno que carga la foto antes de la edición. */
    private UUID firstStudentId;

    /** Alumno inscripto después de la edición. */
    private UUID otherStudentId;

    /** Temas por nombre. */
    private final Map<String, String> topics = new HashMap<>();

    /** Unidades por nombre. */
    private final Map<String, String> units = new HashMap<>();

    /**
     * Estado fresco por escenario.
     */
    @Before
    public void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        courseId = UUID.randomUUID();
        professorId = UUID.randomUUID();
        firstStudentId = UUID.randomUUID();
        otherStudentId = UUID.randomUUID();
        topics.clear();
        units.clear();
        ownership.setOwner(true);
    }

    /**
     * Una unidad con dos temas de lectura sin requisitos entre ellos.
     * @param unit nombre de la unidad
     * @param first primer tema
     * @param second segundo tema
     */
    @Dado("la unidad {string} con los temas {string} y {string}, sin requisitos")
    public void unitWithTopics(String unit, String first, String second) throws Exception {
        String unitId = createUnit(unit, 1);
        topics.put(first, createTopic(unitId, first, 1));
        topics.put(second, createTopic(unitId, second, 2));
    }

    /**
     * Otra unidad que exige completar la primera.
     * @param unit nombre de la unidad nueva
     * @param topic su tema
     * @param required unidad que exige
     */
    @Dado("la unidad {string} con el tema {string}, que pide completar {string}")
    public void unitRequiringAnother(String unit, String topic, String required) throws Exception {
        String unitId = createUnit(unit, 2);
        topics.put(topic, createTopic(unitId, topic, 1));
        mvc.perform(json(patch(API + "/sections/" + unitId + "/rules"),
                        "{\"mode\":\"AND\",\"prerequisite_section_ids\":[\"" + units.get(required) + "\"]}"))
                .andExpect(status().isOk());
    }

    /**
     * El primer alumno consulta su avance: eso carga la foto del roadmap.
     */
    @Dado("un alumno inscripto que ya consultó su avance")
    public void firstStudentLoadsThePhoto() throws Exception {
        enroll(firstStudentId);
        topics.keySet().forEach(topic -> assertEquals("enabled/null", statusOfUnchecked(firstStudentId, topic)));
    }

    /**
     * El profesor agrega un prerrequisito plano.
     * @param target tema que queda bloqueado
     * @param source tema que hay que completar antes
     */
    @Cuando("el profesor hace que {string} pida completar {string}")
    @Dado("el profesor hizo que {string} pida completar {string}")
    public void requires(String target, String source) throws Exception {
        mvc.perform(json(post(API + "/nodes/" + topics.get(target) + "/prerequisites"),
                        "{\"prerequisite_node_id\":\"" + topics.get(source) + "\"}"))
                .andExpect(status().isCreated());
    }

    /**
     * El profesor deja al tema sin requisitos.
     * @param topic tema
     */
    @Cuando("el profesor deja a {string} sin requisitos")
    public void clearRules(String topic) throws Exception {
        mvc.perform(json(patch(API + "/nodes/" + topics.get(topic) + "/rules"),
                        "{\"mode\":\"AND\",\"prerequisite_node_ids\":[]}"))
                .andExpect(status().isOk());
    }

    /**
     * El profesor da de baja una unidad entera.
     * @param unit unidad
     */
    @Cuando("el profesor da de baja la unidad {string}")
    public void removeUnit(String unit) throws Exception {
        mvc.perform(delete(API + "/sections/" + units.get(unit)).with(professor()))
                .andExpect(status().is2xxSuccessful());
    }

    /**
     * Un alumno que se inscribe después de la edición.
     */
    @Dado("se inscribe otro alumno")
    public void otherStudentEnrolls() {
        enroll(otherStudentId);
    }

    /**
     * El otro alumno ve el tema bloqueado por el motivo dado.
     * @param topic tema
     * @param reason motivo del bloqueo
     */
    @Entonces("el otro alumno ve {string} bloqueado por {string}")
    public void otherSeesLocked(String topic, String reason) throws Exception {
        assertEquals("locked/" + reason, statusOf(otherStudentId, topic));
    }

    /**
     * El otro alumno ve el tema habilitado.
     * @param topic tema
     */
    @Entonces("el otro alumno ve {string} habilitado")
    public void otherSeesEnabled(String topic) throws Exception {
        assertEquals("enabled/null", statusOf(otherStudentId, topic));
    }

    /**
     * El primer alumno, que ya alcanzaba el tema, lo ve bloqueado por la regla nueva.
     * @param topic tema
     * @param reason motivo del bloqueo
     */
    @Entonces("el primer alumno ve {string} bloqueado por {string}")
    public void firstSeesLocked(String topic, String reason) throws Exception {
        assertEquals("locked/" + reason, statusOf(firstStudentId, topic));
    }

    private void enroll(UUID studentId) {
        StudentCourseEntity state = new StudentCourseEntity();
        state.setCourseCohortId(courseId);
        state.setStudentId(studentId);
        state.setActive(true);
        studentCourses.save(state);
    }

    private String createUnit(String name, int sortOrder) throws Exception {
        String created = mvc.perform(json(post(API + "/courses/" + courseId + "/sections"),
                        "{\"name\":\"" + name + "\",\"sort_order\":" + sortOrder + "}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String unitId = JsonPath.read(created, "$.data.id");
        units.put(name, unitId);
        return unitId;
    }

    // Los temas son obligatorios para que una unidad sin leer no esté
    // completa; el avance de un contenido no exige su propia lectura.
    private String createTopic(String unitId, String name, int sortOrder) throws Exception {
        String body = mvc.perform(json(post(API + "/sections/" + unitId + "/nodes"),
                        "{\"type\":\"CONTENT\",\"name\":\"" + name + "\",\"sort_order\":" + sortOrder
                                + ",\"mandatory\":true,\"lives_policy\":\"STANDARD\","
                                + "\"resource_url\":\"https://example.com/guia\",\"resource_type\":\"pdf\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    private String statusOfUnchecked(UUID studentId, String topic) {
        try {
            return statusOf(studentId, topic);
        } catch (Exception failure) {
            throw new IllegalStateException("No se pudo leer el avance de " + topic, failure);
        }
    }

    private String statusOf(UUID studentId, String topic) throws Exception {
        String progress = mvc.perform(get(API + "/courses/" + courseId + "/students/" + studentId + "/progress")
                        .with(as(Roles.STUDENT, studentId)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        List<Map<String, Object>> nodes = JsonPath.read(progress,
                "$.data.nodes[?(@.node_id == '" + topics.get(topic) + "')]");
        assertEquals(1, nodes.size(), topic);
        return nodes.get(0).get("status") + "/" + nodes.get(0).get("block_reason");
    }

    private MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.with(professor()).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private RequestPostProcessor professor() {
        return as(Roles.COURSE_PROFESSOR, professorId);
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
