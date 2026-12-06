package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogUnavailableException;
import com.utn.tpi.roadmap.clients.motor.MotorChallengeDetail;
import com.utn.tpi.roadmap.dtos.ProgressDtos.ChallengeResult;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.NodePrerequisiteRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.services.ProgressService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.Optional;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU-01, T-01.6: los 8 escenarios del editor (Dado/Cuando/Entonces), de punta
 * a punta por la API: desplazamiento, duplicado, permisos de dueño y ajeno,
 * baja con progreso, ciclo de 3, catálogo inexistente y no disponible.
 */
@SpringBootTest
class GraphEditorScenariosTest {

    private static final String API = "/api/roadmap";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private ProgressService progressService;

    @Autowired
    private StudentCourseRepository studentCourses;

    @Autowired
    private CompletedNodeRepository completedNodes;

    @Autowired
    private NodePrerequisiteRepository prerequisites;

    @MockitoBean
    private CohortOwnershipClient ownership;

    @MockitoBean
    private MotorCatalogClient motorCatalog;

    private MockMvc mvc;

    private final UUID course = UUID.randomUUID();

    private final UUID professor = UUID.randomUUID();

    private final UUID student = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        lenient().when(ownership.isOwner(any(), any())).thenReturn(true);
        lenient().when(motorCatalog.findChallenge(any()))
                .thenReturn(Optional.of(detail("PUBLISHED", com.utn.tpi.roadmap.models.NodeType.PRACTICAL_CHALLENGE,
                        professor)));
    }

    private static MotorChallengeDetail detail(String status, com.utn.tpi.roadmap.models.NodeType type, UUID author) {
        return new MotorChallengeDetail(UUID.randomUUID(), status, type, author);
    }

    @Test
    void scenario1InsertingAtAnOccupiedPositionShiftsTheRest() throws Exception {
        // Dado dos secciones y tres nodos en posiciones 1..3.
        String first = create(API + "/courses/" + course + "/sections",
                "{\"name\":\"First\",\"sort_order\":1}");
        create(API + "/courses/" + course + "/sections", "{\"name\":\"Second\",\"sort_order\":1}");
        String node1 = create(API + "/sections/" + first + "/nodes", node("PRACTICAL_CHALLENGE", 1));
        String node2 = create(API + "/sections/" + first + "/nodes", node("PRACTICAL_CHALLENGE", 1));

        // Cuando consulto el roadmap, entonces los anteriores se desplazaron.
        mvc.perform(get(API + "/courses/" + course).with(actingAs("PROFESSOR", professor)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sections[0].name").value("Second"))
                .andExpect(jsonPath("$.data.sections[1].name").value("First"))
                .andExpect(jsonPath("$.data.sections[1].nodes[?(@.id == '" + node1 + "')].sort_order").value(2))
                .andExpect(jsonPath("$.data.sections[1].nodes[?(@.id == '" + node2 + "')].sort_order").value(1))
                .andExpect(jsonPath("$.data.sections[1].nodes[?(@.id == '" + node1 + "')].id").value(node1));
    }

    @Test
    void scenario2DuplicateShortAndZeroPositionAreRejected() throws Exception {
        // Dado una sección existente.
        create(API + "/courses/" + course + "/sections", "{\"name\":\"Intro\",\"sort_order\":1}");

        // Cuando repito el nombre (sin importar mayúsculas), es muy corto o la posición es 0,
        // entonces cada alta se rechaza con mensaje claro y sin efectos parciales.
        mvc.perform(post(API + "/courses/" + course + "/sections")
                        .with(actingAs("PROFESSOR", professor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"INTRO\",\"sort_order\":2}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(containsString("Ya hay una sección activa")));
        mvc.perform(post(API + "/courses/" + course + "/sections")
                        .with(actingAs("PROFESSOR", professor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"AB\",\"sort_order\":2}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post(API + "/courses/" + course + "/sections")
                        .with(actingAs("PROFESSOR", professor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Other\",\"sort_order\":0}"))
                .andExpect(status().isBadRequest());
        mvc.perform(get(API + "/courses/" + course).with(actingAs("PROFESSOR", professor)))
                .andExpect(jsonPath("$.data.sections.length()").value(1));
    }

    @Test
    void aNodeNameOfTwoCharactersIsAcceptedButNotOfOne() throws Exception {
        // Dado una sección existente.
        String section = create(API + "/courses/" + course + "/sections",
                "{\"name\":\"Intro\",\"sort_order\":1}");

        // Cuando creo un nodo de 1 carácter se rechaza; uno de 2 se crea y se puede renombrar a 2.
        mvc.perform(post(API + "/sections/" + section + "/nodes")
                        .with(actingAs("PROFESSOR", professor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"CONTENT\",\"name\":\"C\",\"sort_order\":1}"))
                .andExpect(status().isBadRequest());
        String node = create(API + "/sections/" + section + "/nodes",
                "{\"type\":\"CONTENT\",\"name\":\"Ci\",\"sort_order\":1}");
        mvc.perform(patch(API + "/nodes/" + node)
                        .with(actingAs("PROFESSOR", professor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Go\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("Go"));
    }

    @Test
    void gestorWritesWithoutOwningTheCourse() throws Exception {
        lenient().when(ownership.isOwner(any(), any())).thenReturn(false);

        mvc.perform(post(API + "/courses/" + course + "/sections")
                        .with(actingAs("GESTOR", professor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Intro\",\"sort_order\":1}"))
                .andExpect(status().is2xxSuccessful());
    }

    @Test
    void strangerProfessorGetsNotOwnerAndStudentIsForbidden() throws Exception {
        lenient().when(ownership.isOwner(any(), any())).thenReturn(false);
        String body = "{\"name\":\"Intro\",\"sort_order\":1}";

        mvc.perform(post(API + "/courses/" + course + "/sections")
                        .with(actingAs("PROFESSOR", professor))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("No eres dueño")));
        mvc.perform(post(API + "/courses/" + course + "/sections")
                        .with(actingAs("STUDENT", student))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
    }

    @Test
    void scenario3OwnerProfessorCanWrite() throws Exception {
        // Dado que soy dueño de la cohorte, cuando creo una sección, entonces se crea.
        lenient().when(ownership.isOwner(professor, course)).thenReturn(true);

        create(API + "/courses/" + course + "/sections", "{\"name\":\"Intro\",\"sort_order\":1}");

        mvc.perform(get(API + "/courses/" + course).with(actingAs("PROFESSOR", professor)))
                .andExpect(jsonPath("$.data.sections.length()").value(1));
    }

    @Test
    void scenario4StrangerProfessorIsForbiddenWithoutChanges() throws Exception {
        // Dado que no soy dueño de la cohorte, cuando intento escribir,
        // entonces recibo 403 y no cambia nada.
        lenient().when(ownership.isOwner(professor, course)).thenReturn(false);

        mvc.perform(post(API + "/courses/" + course + "/sections")
                        .with(actingAs("PROFESSOR", professor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Intro\",\"sort_order\":1}"))
                .andExpect(status().isForbidden());
        mvc.perform(get(API + "/courses/" + course).with(actingAs("PROFESSOR", professor)))
                .andExpect(status().isNotFound());
    }

    @Test
    void scenario5DeletingANodeKeepsXpAndUnlocks() throws Exception {
        // Dado un alumno que superó un desafío.
        String section = create(API + "/courses/" + course + "/sections",
                "{\"name\":\"Intro\",\"sort_order\":1}");
        UUID challenge = UUID.randomUUID();
        String node = create(API + "/sections/" + section + "/nodes",
                challengeNode(challenge));
        enroll(student, 3);
        progressService.recordResult(UUID.randomUUID(),
                new ChallengeResult(course, student, challenge, 500, true));

        // Cuando doy de baja el nodo, entonces el XP sigue y el aprobado se retira.
        mvc.perform(delete(API + "/nodes/" + node).with(actingAs("PROFESSOR", professor)))
                .andExpect(status().isNoContent());
        StudentCourseEntity state =
                studentCourses.findByCourseCohortIdAndStudentId(course, student).orElseThrow();
        assertEquals(500, state.getTotalXp());
        assertFalse(completedNodes.existsByStudentIdAndNodeId(student, UUID.fromString(node)));
    }

    @Test
    void scenario6ACycleOfThreeNodesIsRejected() throws Exception {
        // Dado a exige b y b exige c.
        String section = create(API + "/courses/" + course + "/sections",
                "{\"name\":\"Intro\",\"sort_order\":1}");
        String a = create(API + "/sections/" + section + "/nodes", node("PRACTICAL_CHALLENGE", 1));
        String b = create(API + "/sections/" + section + "/nodes", node("PRACTICAL_CHALLENGE", 2));
        String c = create(API + "/sections/" + section + "/nodes", node("PRACTICAL_CHALLENGE", 3));
        addPrerequisite(a, b);
        addPrerequisite(b, c);

        // Cuando c exige a, entonces se rechaza con 409 y no cambia nada.
        mvc.perform(post(API + "/nodes/" + c + "/prerequisites")
                        .with(actingAs("PROFESSOR", professor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"prerequisite_node_id\":\"" + a + "\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(containsString("ciclo")));
        assertTrue(prerequisites.findByNodeId(UUID.fromString(c)).isEmpty());
    }

    @Test
    void recoveryCannotBecomeAPrerequisiteThroughNodeEditing() throws Exception {
        // Dado a exige b.
        String section = create(API + "/courses/" + course + "/sections",
                "{\"name\":\"Intro\",\"sort_order\":1}");
        String prerequisite = create(API + "/sections/" + section + "/nodes", node("PRACTICAL_CHALLENGE", 1));
        String dependent = create(API + "/sections/" + section + "/nodes", node("PRACTICAL_CHALLENGE", 2));
        addPrerequisite(dependent, prerequisite);

        // Cuando marco el prerrequisito como recuperación, entonces ambos endpoints lo rechazan
        // y el nodo sigue estándar.
        mvc.perform(patch(API + "/nodes/" + prerequisite)
                        .with(actingAs("PROFESSOR", professor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"lives_policy\":\"RECOVERY\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROADMAP_NODE_RECOVERY_NODE_REFERENCED"))
                .andExpect(jsonPath("$.detail").value(containsString("prerrequisito")));
        mvc.perform(put(API + "/nodes/" + prerequisite)
                        .with(actingAs("PROFESSOR", professor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"Prerrequisito\","
                                + "\"sort_order\":1,\"challenge_id\":\"" + UUID.randomUUID() + "\","
                                + "\"lives_policy\":\"RECOVERY\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROADMAP_NODE_RECOVERY_NODE_REFERENCED"));
        mvc.perform(get(API + "/courses/" + course).with(actingAs("PROFESSOR", professor)))
                .andExpect(jsonPath("$.data.sections[0].nodes[0].lives_policy").value("STANDARD"));

        // Y un nodo que nadie exige sí puede pasar a recuperación.
        String free = create(API + "/sections/" + section + "/nodes", node("PRACTICAL_CHALLENGE", 3));
        mvc.perform(patch(API + "/nodes/" + free)
                        .with(actingAs("PROFESSOR", professor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"lives_policy\":\"RECOVERY\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.lives_policy").value("RECOVERY"));
    }

    @Test
    void scenario7UnknownChallengeIsRejectedAndMotorDownIsServiceUnavailable() throws Exception {
        // Dado un desafío que el Motor no conoce, cuando lo doy de alta,
        // entonces se rechaza con mensaje claro.
        String section = create(API + "/courses/" + course + "/sections",
                "{\"name\":\"Intro\",\"sort_order\":1}");
        lenient().when(motorCatalog.findChallenge(any())).thenReturn(Optional.empty());
        mvc.perform(post(API + "/sections/" + section + "/nodes")
                        .with(actingAs("PROFESSOR", professor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(challengeNode(UUID.randomUUID())))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value(containsString("catálogo del motor")));

        // Dado que el Motor no responde, cuando lo doy de alta, entonces el
        // pedido falla con 503 y no se guarda nada (HU-47: sin degradar).
        lenient().when(motorCatalog.findChallenge(any()))
                .thenThrow(new MotorCatalogUnavailableException(new IllegalStateException("caído")));
        mvc.perform(post(API + "/sections/" + section + "/nodes")
                        .with(actingAs("PROFESSOR", professor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(challengeNode(UUID.randomUUID())))
                .andExpect(status().isServiceUnavailable());
    }

    @Test
    void scenario8UnavailableNodeBlocksStartButKeepsProgress() throws Exception {
        // Dado un desafío superado que el profesor marca no disponible.
        String section = create(API + "/courses/" + course + "/sections",
                "{\"name\":\"Intro\",\"sort_order\":1}");
        UUID challenge = UUID.randomUUID();
        String node = create(API + "/sections/" + section + "/nodes", challengeNode(challenge));
        enroll(student, 3);
        progressService.recordResult(UUID.randomUUID(),
                new ChallengeResult(course, student, challenge, 500, true));
        mvc.perform(patch(API + "/nodes/" + node + "/availability")
                        .with(actingAs("PROFESSOR", professor))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"available\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.available").value(false));

        // Cuando el Motor consulta el gate, entonces se rechaza pero conserva XP y desbloqueo.
        mvc.perform(get(API + "/courses/" + course + "/students/" + student + "/nodes/" + node + "/eligibility")
                        .with(actingAsService()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value(containsString("no está disponible")));
        StudentCourseEntity state =
                studentCourses.findByCourseCohortIdAndStudentId(course, student).orElseThrow();
        assertEquals(500, state.getTotalXp());
        assertTrue(completedNodes.existsByStudentIdAndNodeId(student, UUID.fromString(node)));
    }

    @Test
    void scenario9EditorFieldsSurviveReload() throws Exception {
        // Dado un contenido con los campos del editor (T-41.2).
        String section = create(API + "/courses/" + course + "/sections",
                "{\"name\":\"Intro\",\"sort_order\":1}");
        String node = create(API + "/sections/" + section + "/nodes",
                "{\"type\":\"CONTENT\",\"name\":\"Lectura\",\"sort_order\":1,\"mandatory\":true,"
                        + "\"description\":\"Qué es un roadmap\",\"difficulty\":\"BASIC\","
                        + "\"resource_url\":\"https://example.test/m.pdf\",\"resource_type\":\"pdf\","
                        + "\"position_x\":3,\"position_y\":7,\"biome\":\"MEADOW\"}");

        // Cuando recargo, entonces todo sigue ahí con los nombres del wire.
        mvc.perform(get(API + "/courses/" + course).with(actingAs("PROFESSOR", professor)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sections[0].nodes[?(@.id == '" + node + "')].description")
                        .value("Qué es un roadmap"))
                .andExpect(jsonPath("$.data.sections[0].nodes[?(@.id == '" + node + "')].difficulty")
                        .value("BASIC"))
                .andExpect(jsonPath("$.data.sections[0].nodes[?(@.id == '" + node + "')].resource_url")
                        .value("https://example.test/m.pdf"))
                .andExpect(jsonPath("$.data.sections[0].nodes[?(@.id == '" + node + "')].resource_type")
                        .value("pdf"))
                .andExpect(jsonPath("$.data.sections[0].nodes[?(@.id == '" + node + "')].position_x").value(3))
                .andExpect(jsonPath("$.data.sections[0].nodes[?(@.id == '" + node + "')].position_y").value(7))
                .andExpect(jsonPath("$.data.sections[0].nodes[?(@.id == '" + node + "')].biome").value("MEADOW"));

        // Cuando parcheo descripción y dificultad, entonces la recarga los trae nuevos.
        mvc.perform(patch(API + "/nodes/" + node).with(actingAs("PROFESSOR", professor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"description\":\"Otro texto\",\"difficulty\":\"ADVANCED\"}"))
                .andExpect(status().isOk());
        mvc.perform(get(API + "/courses/" + course).with(actingAs("PROFESSOR", professor)))
                .andExpect(jsonPath("$.data.sections[0].nodes[?(@.id == '" + node + "')].description")
                        .value("Otro texto"))
                .andExpect(jsonPath("$.data.sections[0].nodes[?(@.id == '" + node + "')].difficulty")
                        .value("ADVANCED"))
                .andExpect(jsonPath("$.data.sections[0].nodes[?(@.id == '" + node + "')].resource_type")
                        .value("pdf"));

        // Cuando la URL usa otro esquema, entonces se rechaza (XSS almacenado).
        mvc.perform(patch(API + "/nodes/" + node).with(actingAs("PROFESSOR", professor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"resource_url\":\"javascript:alert(1)\"}"))
                .andExpect(status().isBadRequest());

        // Cuando se vacía la descripción, entonces la recarga la trae nula.
        mvc.perform(patch(API + "/nodes/" + node).with(actingAs("PROFESSOR", professor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"description\":\"\"}"))
                .andExpect(status().isOk());
        mvc.perform(get(API + "/courses/" + course).with(actingAs("PROFESSOR", professor)))
                .andExpect(jsonPath("$.data.sections[0].nodes[?(@.id == '" + node + "')].description")
                        .value((Object) null));

        // Cuando el material va en un desafío o el tipo va sin URL, entonces se rechaza.
        mvc.perform(patch(API + "/nodes/" + node).with(actingAs("PROFESSOR", professor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"PRACTICAL_CHALLENGE\",\"challenge_id\":\"" + UUID.randomUUID() + "\"}"))
                .andExpect(status().isOk());
        mvc.perform(patch(API + "/nodes/" + node).with(actingAs("PROFESSOR", professor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"resource_url\":\"https://example.test/x.pdf\"}"))
                .andExpect(status().isBadRequest());

        // Vaciar la URL en un desafío sin recurso no falla (equivale a sin recurso).
        mvc.perform(patch(API + "/nodes/" + node).with(actingAs("PROFESSOR", professor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"resource_url\":\"\"}"))
                .andExpect(status().isOk());

        // Vaciar la URL limpia también su tipo, sin dejarlo colgado.
        String second = create(API + "/sections/" + section + "/nodes",
                "{\"type\":\"CONTENT\",\"name\":\"Guía\",\"sort_order\":2,\"mandatory\":true,"
                        + "\"resource_url\":\"https://example.test/g.pdf\",\"resource_type\":\"pdf\"}");
        mvc.perform(patch(API + "/nodes/" + second + "/availability").with(actingAs("PROFESSOR", professor))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"available\":false}"))
                .andExpect(status().isOk());
        mvc.perform(patch(API + "/nodes/" + second).with(actingAs("PROFESSOR", professor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"resource_url\":\"\"}"))
                .andExpect(status().isOk());
        mvc.perform(get(API + "/courses/" + course).with(actingAs("PROFESSOR", professor)))
                .andExpect(jsonPath("$.data.sections[0].nodes[1].resource_url").value((Object) null))
                .andExpect(jsonPath("$.data.sections[0].nodes[1].resource_type").value((Object) null));
    }

    private String create(String url, String json) throws Exception {
        String body = mvc.perform(post(url).with(actingAs("PROFESSOR", professor))
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    private void addPrerequisite(String nodeId, String prerequisiteNodeId) throws Exception {
        mvc.perform(post(API + "/nodes/" + nodeId + "/prerequisites")
                        .with(actingAs("PROFESSOR", professor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"prerequisite_node_id\":\"" + prerequisiteNodeId + "\"}"))
                .andExpect(status().isCreated());
    }

    private void enroll(UUID studentId, int lives) {
        StudentCourseEntity state = new StudentCourseEntity();
        state.setCourseCohortId(course);
        state.setStudentId(studentId);
        state.setActive(true);
        state.setLives(lives);
        studentCourses.save(state);
    }

    private static String node(String type, int sortOrder) {
        return "{\"type\":\"" + type + "\",\"name\":\"node" + sortOrder + "-" + UUID.randomUUID()
                + "\",\"sort_order\":" + sortOrder + ",\"mandatory\":true"
                + ",\"challenge_id\":\"" + UUID.randomUUID() + "\",\"lives_policy\":\"STANDARD\"}";
    }

    private static String challengeNode(UUID challengeId) {
        return "{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"node-" + UUID.randomUUID()
                + "\",\"sort_order\":1,\"challenge_id\":\""
                + challengeId + "\",\"lives_policy\":\"STANDARD\"}";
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

    /** Identidad técnica inyectada por Gateway; el Motor consulta el gate. */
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
