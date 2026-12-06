package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.clients.motor.MotorChallengeDetail;
import com.utn.tpi.roadmap.models.NodeType;
import java.util.Optional;
import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.inventory.InventoryClient;
import com.utn.tpi.roadmap.clients.inventory.StudentLives;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.entities.CompletedNodeEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.models.GateReason;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.NodePrerequisiteRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.services.GateService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU-13, T-13.5: los escenarios BDD de las reglas de desbloqueo (Dado/Cuando/Entonces),
 * recorridos de punta a punta: el profesor configura por la API y el alumno se evalúa en
 * el gate de HU-15.
 * <ul>
 *   <li>Escenario 1: configurar OR sobre dos prerrequisitos y que el gate lo use.</li>
 *   <li>Escenario 2: un prerrequisito que cierra un ciclo se rechaza.</li>
 *   <li>Escenario 3: quien no puede editar el grafo se rechaza por permiso, tanto sin el
 *       rol (un estudiante) como un profesor de otro curso (no es dueño de la cohorte).</li>
 *   <li>Escenario 4: un alumno ya desbloqueado sigue desbloqueado al agregar un prerrequisito.</li>
 * </ul>
 */
@SpringBootTest
class UnlockRulesScenariosTest {

    private static final String API = "/api/roadmap";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private GateService gate;

    @Autowired
    private StudentCourseRepository studentCourses;

    @Autowired
    private CompletedNodeRepository completedNodes;

    @Autowired
    private NodePrerequisiteRepository prerequisites;

    private MockMvc mvc;

    @MockitoBean
    private CohortOwnershipClient ownership;

    /** Catálogo del Motor, simulado: todo desafío es del profesor y está publicado. */
    @MockitoBean
    private MotorCatalogClient motorCatalog;

    @MockitoBean
    private InventoryClient inventory;

    private final UUID course = UUID.randomUUID();

    private final UUID professor = UUID.randomUUID();

    private String section;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        lenient().when(ownership.isOwner(any(), any())).thenReturn(true);
        lenient().when(motorCatalog.findChallenge(any())).thenReturn(Optional.of(
                new MotorChallengeDetail(UUID.randomUUID(), "PUBLISHED",
                        NodeType.PRACTICAL_CHALLENGE, professor)));
        lenient().when(inventory.fetchLives(any(), any()))
                .thenAnswer(invocation -> new StudentLives(invocation.getArgument(0), invocation.getArgument(1),
                        2, 0));
    }

    @Test
    void scenario1OrRuleIsUsedByTheGateOnTheNextQuery() throws Exception {
        // Dado un nodo sin reglas y dos nodos que podrían ser sus prerrequisitos
        String p = newNode();
        String q = newNode();
        String x = newNode();

        // Cuando el profesor configura OR sobre los 2 prerrequisitos
        mvc.perform(rules(x, "OR", p, q)).andExpect(status().isOk());

        // Entonces el gate usa la regla en la próxima consulta: con uno alcanza, con ninguno no
        UUID bob = enroll();
        UUID carla = enroll();
        complete(bob, p);
        assertNull(reasonFor(x, bob));
        assertEquals(GateReason.PREREQUISITE_PENDING, reasonFor(x, carla));
    }

    @Test
    void scenario2ACycleIsRejected() throws Exception {
        // Dado A prerrequisito de B
        String a = newNode();
        String b = newNode();
        mvc.perform(rules(b, "AND", a)).andExpect(status().isOk());

        // Cuando agrego B como prerrequisito de A
        mvc.perform(rules(a, "AND", b))

        // Entonces se rechaza por ciclo y no se conecta nada
                .andExpect(status().isConflict());
        assertTrue(prerequisites.findByNodeId(UUID.fromString(a)).isEmpty());
    }

    @Test
    void scenario3SomeoneWhoCannotEditTheGraphIsRejectedForPermission() throws Exception {
        // Dado quien no tiene permiso de edición (un estudiante) y un nodo con reglas
        String a = newNode();
        String b = newNode();
        mvc.perform(rules(b, "AND", a)).andExpect(status().isOk());

        // Cuando intenta configurar las reglas
        mvc.perform(rulesAs(Roles.STUDENT, professor, b, "OR"))

        // Entonces se rechaza por permiso y la regla queda como estaba
                .andExpect(status().isForbidden());
        assertEquals(1, prerequisites.findByNodeId(UUID.fromString(b)).size());
    }

    @Test
    void scenario3AProfessorOfAnotherCourseIsRejectedForPermission() throws Exception {
        // Dado un profesor de otro curso (no es dueño de esta cohorte) y un nodo con reglas
        String a = newNode();
        String b = newNode();
        mvc.perform(rules(b, "AND", a)).andExpect(status().isOk());
        UUID stranger = UUID.randomUUID();
        when(ownership.isOwner(stranger, course)).thenReturn(false);

        // Cuando intenta configurar las reglas
        mvc.perform(rulesAs(Roles.COURSE_PROFESSOR, stranger, b, "OR"))

        // Entonces se rechaza por permiso y la regla queda como estaba
                .andExpect(status().isForbidden());
        assertEquals(1, prerequisites.findByNodeId(UUID.fromString(b)).size());
    }

    @Test
    void scenario4AnUnlockedStudentIsBlockedWhenAPrerequisiteIsAdded() throws Exception {
        // Dado un alumno desbloqueado: cumplió el único prerrequisito de X
        String p = newNode();
        String q = newNode();
        String x = newNode();
        mvc.perform(rules(x, "AND", p)).andExpect(status().isOk());
        UUID ana = enroll();
        complete(ana, p);
        assertNull(reasonFor(x, ana));

        // Cuando el profesor agrega un prerrequisito más
        mvc.perform(rules(x, "AND", p, q)).andExpect(status().isOk());

        // Entonces la regla nueva rige para todos, también para quien ya estaba desbloqueado
        assertEquals(GateReason.PREREQUISITE_PENDING, reasonFor(x, ana));
        UUID dave = enroll();
        complete(dave, p);
        assertEquals(GateReason.PREREQUISITE_PENDING, reasonFor(x, dave));
    }

    private GateReason reasonFor(String nodeId, UUID studentId) {
        return gate.evaluate(course, UUID.fromString(nodeId), studentId).reason();
    }

    private UUID enroll() {
        UUID studentId = UUID.randomUUID();
        StudentCourseEntity state = new StudentCourseEntity();
        state.setCourseCohortId(course);
        state.setStudentId(studentId);
        state.setActive(true);
        studentCourses.save(state);
        return studentId;
    }

    private void complete(UUID studentId, String nodeId) {
        completedNodes.save(CompletedNodeEntity.builder()
                .studentId(studentId).nodeId(UUID.fromString(nodeId)).build());
    }

    private MockHttpServletRequestBuilder rules(String nodeId, String mode, String... prerequisiteIds) {
        return rulesAs(Roles.COURSE_PROFESSOR, professor, nodeId, mode, prerequisiteIds);
    }

    private MockHttpServletRequestBuilder rulesAs(String role, UUID userId, String nodeId, String mode,
                                                  String... prerequisiteIds) {
        String ids = prerequisiteIds.length == 0 ? "" : "\"" + String.join("\",\"", prerequisiteIds) + "\"";
        return patch(API + "/nodes/" + nodeId + "/rules").with(actingAs(role, userId))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"mode\":\"" + mode + "\",\"prerequisite_node_ids\":[" + ids + "]}");
    }

    private String newNode() throws Exception {
        if (section == null) {
            section = create(API + "/courses/" + course + "/sections", "{\"name\":\"Unit\",\"sort_order\":1}");
        }
        return create(API + "/sections/" + section + "/nodes",
                "{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"n-" + UUID.randomUUID() + "\",\"sort_order\":1,\"challenge_id\":\""
                        + UUID.randomUUID() + "\",\"lives_policy\":\"STANDARD\",\"mandatory\":true}");
    }

    private String create(String url, String json) throws Exception {
        String body = mvc.perform(post(url).with(actingAs(Roles.COURSE_PROFESSOR, professor))
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    /** Headers injected by the Gateway. */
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
