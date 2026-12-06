package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.clients.motor.MotorChallengeDetail;
import com.utn.tpi.roadmap.models.NodeType;
import java.util.Optional;
import com.utn.tpi.roadmap.clients.courses.CourseAiPolicyClient;
import com.utn.tpi.roadmap.clients.courses.CourseAiPolicyUnavailableException;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * #332: permiso efectivo de IA del nodo para el flujo de autoría.
 * Combina {@code ai_enabled} de la cohorte en Courses con {@code node.uses_ai},
 * sin evaluar matrícula, prerrequisitos ni elegibilidad del alumno.
 */
@SpringBootTest
class NodeAiPolicyTest {

    private static final String API = "/api/roadmap";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private NodeRepository nodes;

    @MockitoBean
    private CohortOwnershipClient ownership;

    @MockitoBean
    private CourseAiPolicyClient courseAiPolicy;

    /** Catálogo del Motor: un desafío publicado del profesor es válido para el nodo. */
    @MockitoBean
    private MotorCatalogClient motorCatalog;

    private MockMvc mvc;

    private final UUID course = UUID.randomUUID();

    private final UUID professor = UUID.randomUUID();

    private final UUID challenge = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        lenient().when(ownership.isOwner(any(), any())).thenReturn(true);
        lenient().when(motorCatalog.findChallenge(any())).thenReturn(Optional.of(
                new MotorChallengeDetail(challenge, "PUBLISHED", NodeType.PRACTICAL_CHALLENGE, professor)));
    }

    @Test
    @DisplayName("concede IA solo cuando la cohorte y el nodo la habilitan")
    void grantsAiOnlyWhenCourseAndNodeAllowIt() throws Exception {
        String node = challengeNode(true);
        when(courseAiPolicy.isAiEnabled(course)).thenReturn(true);

        mvc.perform(policy(course, node).with(actingAs(Roles.COURSE_PROFESSOR, professor)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.ai_allowed").value(true))
                .andExpect(jsonPath("$.data.ai_roles[0]").value("TUTOR"))
                .andExpect(jsonPath("$.success").value(true));

        verify(courseAiPolicy).isAiEnabled(course);
    }

    @Test
    @DisplayName("deniega IA cuando la cohorte no la habilita")
    void deniesAiWhenCourseDisablesIt() throws Exception {
        String node = challengeNode(true);
        when(courseAiPolicy.isAiEnabled(course)).thenReturn(false);

        mvc.perform(policy(course, node).with(actingAs(Roles.COURSE_PROFESSOR, professor)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.ai_allowed").value(false));
    }

    @Test
    @DisplayName("deniega IA sin consultar Courses cuando el nodo la apaga explícitamente")
    void deniesAiWhenTheNodeTurnsItOff() throws Exception {
        String node = challengeNode(false);

        mvc.perform(policy(course, node).with(actingAs(Roles.COURSE_PROFESSOR, professor)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.ai_allowed").value(false));

        verify(courseAiPolicy, never()).isAiEnabled(any());
    }

    @Test
    @DisplayName("sin override la IA la concede la cohorte")
    void inheritsAiWhenTheNodeSetsNoOverride() throws Exception {
        String node = challengeNode(null);
        when(courseAiPolicy.isAiEnabled(course)).thenReturn(true);

        mvc.perform(policy(course, node).with(actingAs(Roles.COURSE_PROFESSOR, professor)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.ai_allowed").value(true));
    }

    @Test
    @DisplayName("sin override el contrato lleva ai_roles nulo, no omite el campo")
    void inheritingSendsAiRolesAsNull() throws Exception {
        String node = challengeNode(null);
        when(courseAiPolicy.isAiEnabled(course)).thenReturn(true);

        mvc.perform(policy(course, node).with(actingAs(Roles.COURSE_PROFESSOR, professor)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("\"ai_roles\":null")));
    }

    @Test
    @DisplayName("una política inaccesible responde 503 y no concede IA")
    void unavailablePolicyYields503() throws Exception {
        String node = challengeNode(true);
        when(courseAiPolicy.isAiEnabled(course))
                .thenThrow(new CourseAiPolicyUnavailableException(new IllegalStateException("courses down")));

        mvc.perform(policy(course, node).with(actingAs(Roles.COURSE_PROFESSOR, professor)))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"))
                .andExpect(jsonPath("$.params.dependency").value("courses"))
                .andExpect(jsonPath("$.params.resource").value("ai-policy"));
    }

    @Test
    @DisplayName("un nodo inexistente responde 404")
    void unknownNodeIsNotFound() throws Exception {
        mvc.perform(policy(course, UUID.randomUUID().toString())
                        .with(actingAs(Roles.COURSE_PROFESSOR, professor)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ROADMAP_NODE_NOT_FOUND"));
    }

    @Test
    @DisplayName("un nodo de otra cohorte responde 404")
    void nodeFromAnotherCohortIsNotFound() throws Exception {
        String node = challengeNode(false);
        when(courseAiPolicy.isAiEnabled(any())).thenReturn(true);

        mvc.perform(policy(UUID.randomUUID(), node).with(actingAs(Roles.ADMIN, professor)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ROADMAP_NODE_NOT_FOUND"));
    }

    @Test
    @DisplayName("el alumno no consulta la política de autoría")
    void studentIsForbidden() throws Exception {
        String node = challengeNode(false);

        mvc.perform(policy(course, node).with(actingAs(Roles.STUDENT, professor)))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("un profesor ajeno a la cohorte no consulta la política")
    void foreignProfessorIsForbidden() throws Exception {
        String node = challengeNode(false);
        when(ownership.isOwner(professor, course)).thenReturn(false);

        mvc.perform(policy(course, node).with(actingAs(Roles.COURSE_PROFESSOR, professor)))
                .andExpect(status().isForbidden());
    }

    private String challengeNode(Boolean usesAi) throws Exception {
        String section = create(API + "/courses/" + course + "/sections",
                "{\"name\":\"Unit-" + UUID.randomUUID() + "\",\"sort_order\":1}");
        String node = create(API + "/sections/" + section + "/nodes",
                "{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"n-" + UUID.randomUUID()
                        + "\",\"sort_order\":1,\"mandatory\":false,\"lives_policy\":\"STANDARD\""
                        + ",\"challenge_id\":\"" + challenge + "\"}");
        if (usesAi != null) {
            NodeEntity stored = nodes.findById(UUID.fromString(node)).orElseThrow();
            stored.setUsesAi(usesAi);
            stored.setAiRoles("TUTOR");
            nodes.save(stored);
        }
        return node;
    }

    private String create(String url, String json) throws Exception {
        String body = mvc.perform(post(url).with(actingAs(Roles.COURSE_PROFESSOR, professor))
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    private MockHttpServletRequestBuilder policy(UUID courseId, String nodeId) {
        return get(API + "/courses/" + courseId + "/nodes/" + nodeId + "/ai-policy");
    }

    private RequestPostProcessor actingAs(String role, UUID userId) {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            request.addHeader("X-User-Id", userId.toString());
            request.addHeader("X-User-Roles", role);
            return request;
        };
    }
}
