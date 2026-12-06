package com.utn.tpi.roadmap.bddboundary;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.dtos.GraphDtos.NodeRequest;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.services.GraphService;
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

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Pasos del inicio y el fin de cada unidad (HU-64, T-64.1): que una unidad
 * nueva los traiga, que los temas queden entre los dos, que no se borren ni se
 * creen a mano, que se puedan renombrar y que el alumno complete la unidad sin
 * pasar por ellos. Flujo real contra H2 por HTTP, con el flag encendido.
 */
public class BoundaryNodesBddSteps {

    /** Prefijo privado de la API. */
    private static final String API = "/api/roadmap";

    /** Contexto web con la cadena de seguridad real. */
    @Autowired
    private WebApplicationContext context;

    /** Pertenencia mutable por escenario. */
    @Autowired
    private FixedOwnershipClient ownership;

    /** Matrícula del alumno en la cohorte. */
    @Autowired
    private StudentCourseRepository studentCourses;

    /** Nodos, para dar de baja por fuera del editor como los datos viejos (T-64.2). */
    @Autowired
    private NodeRepository nodeRows;

    /** Roadmaps y unidades, para guardar una unidad de antes de T-64.1 (T-64.3). */
    @Autowired
    private RoadmapRepository roadmapRows;

    /** Unidades guardadas sin pasar por el editor (T-64.3). */
    @Autowired
    private SectionRepository sectionRows;

    /** Editor del roadmap, para el nodo de recuperación sin pasar por el Motor. */
    @Autowired
    private GraphService graph;

    /** Cliente HTTP de prueba. */
    private MockMvc mvc;

    /** Cohorte del escenario. */
    private UUID courseId;

    /** Profesor del escenario. */
    private UUID professorId;

    /** Alumno del escenario. */
    private UUID studentId;

    /** Unidades por nombre. */
    private final Map<String, String> units = new HashMap<>();

    /** Temas por nombre. */
    private final Map<String, String> topics = new HashMap<>();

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
        units.clear();
        topics.clear();
        response = null;
        ownership.setOwner(true);
    }

    /**
     * Una unidad con un tema de lectura obligatorio.
     * @param unit nombre de la unidad
     * @param topic nombre del tema
     */
    @Dado("la unidad {string} con el tema {string}")
    public void unitWithTopic(String unit, String topic) throws Exception {
        createUnit(unit);
        topics.put(topic, createTopic(unit, topic, 1));
    }

    /**
     * Una unidad con un tema, que exige completar otra unidad antes.
     * @param unit nombre de la unidad
     * @param topic nombre del tema
     * @param required unidad que hay que completar antes
     */
    @Dado("la unidad {string} con el tema {string} que pide completar {string}")
    public void unitRequiringAnother(String unit, String topic, String required) throws Exception {
        unitWithTopic(unit, topic);
        mvc.perform(patch(API + "/sections/" + units.get(unit) + "/rules").with(professor())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"mode\":\"AND\",\"prerequisite_section_ids\":[\"" + units.get(required) + "\"]}"))
                .andExpect(status().isOk());
    }

    /**
     * Un alumno con matrícula activa en la cohorte.
     */
    @Dado("un alumno inscripto en la cohorte de las unidades")
    public void enrolledStudent() {
        StudentCourseEntity state = new StudentCourseEntity();
        state.setCourseCohortId(courseId);
        state.setStudentId(studentId);
        state.setActive(true);
        studentCourses.save(state);
    }

    /**
     * Un tema más en la unidad, que exige otro tema (T-64.2).
     * @param topic tema nuevo
     * @param unit unidad
     * @param required tema que exige
     */
    @Dado("el tema {string} en {string} que pide {string}")
    public void topicRequiring(String topic, String unit, String required) throws Exception {
        topics.put(topic, createTopic(unit, topic, topics.size() + 1));
        mvc.perform(post(API + "/nodes/" + topics.get(topic) + "/prerequisites").with(professor())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"prerequisite_node_id\":\"" + topics.get(required) + "\"}"))
                .andExpect(status().isCreated());
    }

    /**
     * Baja directa en la base, como los datos de antes de T-64.2.
     * @param topic tema
     */
    @Dado("el tema {string} se dio de baja por fuera del editor")
    public void topicRemovedBehindTheEditor(String topic) {
        removeBehindTheEditor(UUID.fromString(topics.get(topic)));
    }

    /**
     * El fin de la unidad se perdió por fuera del editor (T-64.2).
     * @param unit unidad
     */
    @Dado("el fin de {string} se dio de baja por fuera del editor")
    public void endRemovedBehindTheEditor(String unit) throws Exception {
        removeBehindTheEditor(UUID.fromString(boundaryOf(unit, "END")));
    }

    /**
     * Una unidad de antes de T-64.1: se guarda sin pasar por el editor, que
     * ya le crearía el inicio y el fin, y su tema se agrega por la API.
     * @param unit nombre de la unidad
     * @param topic tema
     */
    @Dado("la unidad vieja {string} con el tema {string}, sin inicio ni fin")
    public void unitFromBeforeTheBoundaries(String unit, String topic) throws Exception {
        SectionEntity section = new SectionEntity();
        section.setRoadmap(roadmapRows.findByCourseCohortIdAndPrimaryTrue(courseId).orElseThrow());
        section.setName(unit);
        section.setSortOrder(units.size() + 1);
        units.put(unit, sectionRows.save(section).getId().toString());
        topics.put(topic, createTopic(unit, topic, 1));
    }

    /**
     * El ADMIN completa el inicio y el fin de todas las unidades (T-64.3).
     */
    @Cuando("el ADMIN completa el inicio y el fin de las unidades")
    public void backfill() throws Exception {
        mvc.perform(post(API + "/admin/boundary-nodes/backfill").with(request -> {
                    request.addHeader("X-Principal-Type", "user");
                    request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
                    request.addHeader("X-User-Id", UUID.randomUUID().toString());
                    request.addHeader("X-User-Roles", Roles.ADMIN);
                    return request;
                }))
                .andExpect(status().isOk());
    }

    /**
     * Baja de un tema por el editor.
     * @param topic tema
     */
    @Cuando("el profesor intenta borrar el tema {string}")
    public void deleteTopic(String topic) throws Exception {
        response = mvc.perform(delete(API + "/nodes/" + topics.get(topic)).with(professor()));
    }

    /**
     * La baja del tema se acepta y el tema deja de estar en el roadmap.
     * @param topic tema dado de baja
     */
    @Entonces("la baja del tema {string} se acepta")
    public void deletionAccepted(String topic) throws Exception {
        response.andExpect(status().isNoContent());
        List<Map<String, Object>> nodes = roadmapNodes();
        assertFalse(nodes.stream().anyMatch(node -> topics.get(topic).equals(node.get("id"))), topic);
    }

    /**
     * El tema ya no exige al que se dio de baja: la relación se fue con él.
     * @param topic tema que exigía
     * @param required prerrequisito dado de baja
     */
    @Entonces("el tema {string} ya no pide {string}")
    public void noLongerRequires(String topic, String required) throws Exception {
        Map<String, Object> node = roadmapNodes().stream()
                .filter(candidate -> topics.get(topic).equals(candidate.get("id")))
                .findFirst()
                .orElseThrow();
        List<?> prerequisites = (List<?>) node.get("prerequisite_node_ids");
        assertFalse(prerequisites != null && prerequisites.contains(topics.get(required)), required);
    }

    /**
     * Pide la validación del roadmap de la cohorte (T-64.2).
     */
    @Cuando("el profesor valida el roadmap")
    public void validate() throws Exception {
        response = mvc.perform(get(API + "/courses/" + courseId + "/validation").with(professor()))
                .andExpect(status().isOk());
    }

    /**
     * Alta de una unidad por el editor.
     * @param unit nombre de la unidad
     */
    @Cuando("el profesor crea la unidad {string}")
    public void createUnitStep(String unit) throws Exception {
        createUnit(unit);
    }

    /**
     * Alta de un tema en la primera posición de la unidad.
     * @param topic nombre del tema
     * @param unit unidad
     */
    @Cuando("el profesor agrega el tema {string} al principio de {string}")
    public void addTopicFirst(String topic, String unit) throws Exception {
        topics.put(topic, createTopic(unit, topic, 1));
    }

    /**
     * Baja del inicio de la unidad.
     * @param unit unidad
     */
    @Cuando("el profesor intenta borrar el inicio de {string}")
    public void deleteStart(String unit) throws Exception {
        response = mvc.perform(delete(API + "/nodes/" + boundaryOf(unit, "START")).with(professor()));
    }

    /**
     * La baja del inicio se acepta y la unidad queda sin él.
     * @param unit unidad
     */
    @Entonces("la unidad {string} se queda sin inicio")
    public void withoutStart(String unit) throws Exception {
        response.andExpect(status().isNoContent());
        assertFalse(nodesOf(unit).stream().anyMatch(node -> "START".equals(node.get("type"))), unit);
    }

    /**
     * Restauración del inicio y el fin que le falten a la unidad.
     * @param unit unidad
     */
    @Cuando("el profesor restaura el inicio y el fin de {string}")
    public void restoreBoundaries(String unit) throws Exception {
        mvc.perform(post(API + "/sections/" + units.get(unit) + "/boundaries").with(professor()))
                .andExpect(status().isOk());
    }

    /**
     * Alta a mano de un nodo END.
     * @param unit unidad
     */
    @Cuando("el profesor intenta crear otro fin en {string}")
    public void createAnotherEnd(String unit) throws Exception {
        response = postNode(unit, "END", "Otro fin", 2);
    }

    /**
     * Cambia el nombre del inicio de la unidad.
     * @param unit unidad
     * @param name nombre nuevo
     */
    @Cuando("el profesor renombra el inicio de {string} a {string}")
    public void renameStart(String unit, String name) throws Exception {
        mvc.perform(patch(API + "/nodes/" + boundaryOf(unit, "START")).with(professor())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + name + "\"}"))
                .andExpect(status().isOk());
    }

    /**
     * El alumno lee un tema de contenido.
     * @param topic tema
     */
    @Cuando("el alumno lee {string}")
    public void studentReads(String topic) throws Exception {
        mvc.perform(post(API + "/nodes/" + topics.get(topic) + "/read").with(student()))
                .andExpect(status().isOk());
    }

    /**
     * La unidad empieza en su inicio y termina en su fin.
     * @param unit unidad
     * @param start nombre esperado del inicio
     * @param end nombre esperado del fin
     */
    @Entonces("la unidad {string} empieza en {string} y termina en {string}")
    public void startsAndEnds(String unit, String start, String end) throws Exception {
        List<Map<String, Object>> nodes = nodesOf(unit);
        assertEquals("START", nodes.get(0).get("type"));
        assertEquals(start, nodes.get(0).get("name"));
        assertEquals("END", nodes.get(nodes.size() - 1).get("type"));
        assertEquals(end, nodes.get(nodes.size() - 1).get("name"));
    }

    /**
     * Los nodos de la unidad, de arriba hacia abajo.
     * @param unit unidad
     * @param expected nombres en el orden esperado
     */
    @Entonces("la unidad {string} se ve en este orden:")
    public void unitOrder(String unit, List<String> expected) throws Exception {
        assertEquals(expected, nodesOf(unit).stream().map(node -> (String) node.get("name")).toList());
    }

    /**
     * El último pedido se rechazó con el estado y el código del catálogo.
     * @param httpStatus estado HTTP esperado
     * @param code código esperado
     */
    @Entonces("el pedido se rechaza con {int} y el código {word}")
    public void rejected(int httpStatus, String code) throws Exception {
        response.andExpect(status().is(httpStatus))
                .andExpect(jsonPath("$.code").value(code));
    }

    /**
     * El tema está habilitado para el alumno.
     * @param topic tema
     */
    @Entonces("el alumno puede empezar {string}")
    public void studentCanStart(String topic) throws Exception {
        assertEquals("enabled/null", statusesOf(List.of(topics.get(topic))).get(0));
    }

    /**
     * Ningún inicio ni fin queda bloqueado para el alumno.
     */
    @Entonces("el alumno no tiene el inicio ni el fin bloqueados")
    public void boundariesNotLocked() throws Exception {
        List<String> boundaryIds = units.keySet().stream()
                .flatMap(unit -> List.of(boundaryOrNull(unit, "START"), boundaryOrNull(unit, "END")).stream())
                .toList();
        List<String> statuses = statusesOf(boundaryIds);
        assertEquals(boundaryIds.size(), statuses.size());
        statuses.forEach(nodeStatus -> assertFalse(nodeStatus.startsWith("locked"), nodeStatus));
    }

    /**
     * La validación no encuentra nada que impida guardar.
     */
    @Entonces("la validación no encuentra problemas")
    public void noProblems() throws Exception {
        mvc.perform(get(API + "/courses/" + courseId + "/validation").with(professor()))
                .andExpect(jsonPath("$.data.valid").value(true))
                .andExpect(jsonPath("$.data.problems").isEmpty());
    }

    /**
     * La validación avisa que el roadmap no tiene ningún nodo de recuperación.
     */
    @Entonces("la validación marca que falta un nodo de recuperación")
    public void missingRecovery() throws Exception {
        String body = response.andExpect(jsonPath("$.data.valid").value(false))
                .andReturn().getResponse().getContentAsString();
        List<Map<String, Object>> problems = JsonPath.read(body, "$.data.problems");
        assertTrue(problems.stream().anyMatch(problem -> "missing_recovery".equals(problem.get("code"))));
    }

    /**
     * La validación nombra el tema que quedó sin camino.
     * @param topic tema
     */
    @Entonces("la validación nombra el tema {string} sin camino desde el inicio")
    public void withoutPath(String topic) throws Exception {
        response.andExpect(jsonPath("$.data.problems[0].code").value("node_without_path"))
                .andExpect(jsonPath("$.data.problems[0].node_id").value(topics.get(topic)))
                .andExpect(jsonPath("$.data.problems[0].name").value(topic));
    }

    /**
     * Un nodo de recuperación de vida en la unidad: sin uno, la validación del
     * roadmap avisa missing_recovery (v1.13). Lo crea el editor sin validar el
     * desafío, igual que el seeder, porque el Motor no participa de estos
     * escenarios.
     * @param unit unidad
     */
    @Dado("un nodo de recuperación en {string}")
    public void recoveryNode(String unit) {
        NodeRequest request = new NodeRequest(NodeType.PRACTICAL_CHALLENGE, "Recuperación", 1,
                UUID.randomUUID(), false, LivesPolicy.RECOVERY, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null, null);
        graph.createNode(UUID.fromString(units.get(unit)), request, false);
    }

    private void removeBehindTheEditor(UUID nodeId) {
        NodeEntity node = nodeRows.findById(nodeId).orElseThrow();
        node.softDelete();
        nodeRows.save(node);
    }

    private void createUnit(String unit) throws Exception {
        String body = mvc.perform(post(API + "/courses/" + courseId + "/sections").with(professor())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + unit + "\",\"sort_order\":" + (units.size() + 1) + "}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        units.put(unit, JsonPath.read(body, "$.data.id"));
    }

    private String createTopic(String unit, String topic, int sortOrder) throws Exception {
        String body = postNode(unit, "CONTENT", topic, sortOrder)
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    private ResultActions postNode(String unit, String type, String name, int sortOrder) throws Exception {
        String material = "CONTENT".equals(type)
                ? ",\"resource_url\":\"https://example.com/guia\",\"resource_type\":\"pdf\"" : "";
        return mvc.perform(post(API + "/sections/" + units.get(unit) + "/nodes").with(professor())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"type\":\"" + type + "\",\"name\":\"" + name + "\",\"sort_order\":" + sortOrder
                        + ",\"mandatory\":true,\"lives_policy\":\"STANDARD\"" + material + "}"));
    }

    private List<Map<String, Object>> nodesOf(String unit) throws Exception {
        String roadmap = mvc.perform(get(API + "/courses/" + courseId).with(professor()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        List<List<Map<String, Object>>> matches = JsonPath.read(roadmap,
                "$.data.sections[?(@.id == '" + units.get(unit) + "')].nodes");
        return matches.get(0);
    }

    private List<Map<String, Object>> roadmapNodes() throws Exception {
        String roadmap = mvc.perform(get(API + "/courses/" + courseId).with(professor()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(roadmap, "$..nodes[*]");
    }

    private String boundaryOf(String unit, String type) throws Exception {
        return nodesOf(unit).stream()
                .filter(node -> type.equals(node.get("type")))
                .map(node -> (String) node.get("id"))
                .findFirst()
                .orElseThrow();
    }

    private String boundaryOrNull(String unit, String type) {
        try {
            return boundaryOf(unit, type);
        } catch (Exception failure) {
            throw new IllegalStateException("No se pudo leer la unidad " + unit, failure);
        }
    }

    private List<String> statusesOf(List<String> nodeIds) throws Exception {
        String progress = mvc.perform(get(API + "/courses/" + courseId + "/students/" + studentId + "/progress")
                        .with(student()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        List<Map<String, Object>> nodes = JsonPath.read(progress, "$.data.nodes");
        return nodeIds.stream()
                .map(id -> nodes.stream().filter(node -> id.equals(node.get("node_id"))).findFirst().orElseThrow())
                .map(node -> node.get("status") + "/" + node.get("block_reason"))
                .toList();
    }

    /**
     * Headers que inyecta el Gateway para el profesor.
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

    /**
     * Headers del alumno del escenario.
     * @return post-procesador del request
     */
    private RequestPostProcessor student() {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            request.addHeader("X-User-Id", studentId.toString());
            request.addHeader("X-User-Roles", Roles.STUDENT);
            return request;
        };
    }
}
