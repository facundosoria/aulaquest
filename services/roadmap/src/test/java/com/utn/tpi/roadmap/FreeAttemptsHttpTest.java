package com.utn.tpi.roadmap;

import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.inventory.InventoryClient;
import com.utn.tpi.roadmap.clients.inventory.StudentLives;
import com.utn.tpi.roadmap.clients.motor.MotorAttemptStakesClient;
import com.utn.tpi.roadmap.clients.motor.MotorAttemptStakesUnavailableException;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.clients.motor.MotorChallengeDetail;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.support.TestOrganization;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * #438: sin vidas libres, un nodo común cuyo próximo intento no arriesga
 * una vida queda habilitado en el gate del alumno, en el del Motor y en el mapa.
 */
@SpringBootTest
class FreeAttemptsHttpTest {

    private static final String API = "/api/roadmap";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private StudentCourseRepository studentCourses;

    @MockitoBean
    private CohortOwnershipClient ownership;

    @MockitoBean
    private MotorCatalogClient motorCatalog;

    @MockitoBean
    private MotorAttemptStakesClient stakes;

    @MockitoBean
    private InventoryClient inventory;

    private MockMvc mvc;

    private final UUID course = UUID.randomUUID();

    private final UUID professor = UUID.randomUUID();

    private final UUID student = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        lenient().when(ownership.isOwner(any(), any())).thenReturn(true);
        // Sus 3 vidas están reservadas: no le queda ninguna libre.
        lenient().when(inventory.fetchLives(any(), any())).thenReturn(new StudentLives(course, student, 3, 3));
        StudentCourseEntity enrollment = new StudentCourseEntity();
        enrollment.setCourseCohortId(course);
        enrollment.setStudentId(student);
        enrollment.setActive(true);
        studentCourses.save(enrollment);
    }

    @Test
    @DisplayName("sin vidas libres, un intento que no arriesga una vida deja el nodo habilitado")
    void studentGate_should_allowTheNode_when_theNextAttemptIsFree() throws Exception {
        UUID challenge = challenge();
        String node = createStandardChallenge(challenge);
        when(stakes.lifeAtStake(eq(course), eq(student), anyList())).thenReturn(List.of(false));

        mvc.perform(get(studentGate(node)).with(actingAsStudent()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.eligible").value(true))
                .andExpect(jsonPath("$.data.reason").doesNotExist());
    }

    @Test
    @DisplayName("sin vidas libres, un intento que arriesga una vida sigue en no_lives")
    void studentGate_should_keepNoLives_when_theNextAttemptRisksALife() throws Exception {
        String node = createStandardChallenge(challenge());
        when(stakes.lifeAtStake(eq(course), eq(student), anyList())).thenReturn(List.of(true));

        mvc.perform(get(studentGate(node)).with(actingAsStudent()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.eligible").value(false))
                .andExpect(jsonPath("$.data.reason").value("no_lives"));
    }

    @Test
    @DisplayName("si el Motor falla, el gate lo informa como origen caído, no como falta de vidas")
    void studentGate_should_reportAnOutage_when_theMotorFails() throws Exception {
        String node = createStandardChallenge(challenge());
        when(stakes.lifeAtStake(any(), any(), anyList()))
                .thenThrow(new MotorAttemptStakesUnavailableException("caído"));

        mvc.perform(get(studentGate(node)).with(actingAsStudent()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.eligible").value(false))
                .andExpect(jsonPath("$.data.reason").value("origin_unavailable"));
    }

    @Test
    @DisplayName("el gate del Motor también pregunta: un intento libre entra, uno que arriesga una vida no")
    void motorGate_should_askTheMotor_andFailClosedWhenTheAttemptRisksALife() throws Exception {
        String node = createStandardChallenge(challenge());
        String motorGate = API + "/courses/" + course + "/students/" + student + "/nodes/" + node + "/eligibility";

        when(stakes.lifeAtStake(eq(course), eq(student), anyList())).thenReturn(List.of(false));
        mvc.perform(get(motorGate).with(actingAsService()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.eligible").value(true));

        when(stakes.lifeAtStake(eq(course), eq(student), anyList())).thenReturn(List.of(true));
        mvc.perform(get(motorGate).with(actingAsService()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.eligible").value(false))
                .andExpect(jsonPath("$.data.reason").value("no_lives"));
    }

    @Test
    @DisplayName("el progreso de la cohorte no consulta al Motor: sin vidas libres, el nodo sigue en no_lives")
    void cohortProgress_should_notAskTheMotor() throws Exception {
        String node = createStandardChallenge(challenge());

        String body = mvc.perform(get(API + "/courses/" + course + "/progress").with(actingAs(Roles.COURSE_PROFESSOR, professor)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        List<Map<String, Object>> found = JsonPath.read(body, "$.data.content[*].nodes[?(@.node_id=='" + node + "')]");
        assertThat(found).singleElement().extracting(view -> view.get("block_reason")).isEqualTo("no_lives");
        verify(stakes, never()).lifeAtStake(any(), any(), anyList());
        verify(stakes, never()).lifeAtStakeInBatch(any(), any(), anyList());
    }

    @Test
    @DisplayName("el mapa habilita el nodo gratis y deja en no_lives el que arriesga una vida, con una sola consulta")
    void map_should_askOnceAndUnlockOnlyTheFreeNode() throws Exception {
        String section = create(API + "/courses/" + course + "/sections", "{\"name\":\"Unidad\",\"sort_order\":1}");
        UUID freeChallenge = challenge();
        UUID riskyChallenge = challenge();
        String free = createStandardChallenge(section, freeChallenge, 1);
        String risky = createStandardChallenge(section, riskyChallenge, 2);
        when(stakes.lifeAtStakeInBatch(eq(course), eq(student), anyList())).thenAnswer(call -> {
            List<MotorAttemptStakesClient.StakeQuery> asked = call.getArgument(2);
            return asked.stream().map(query -> query.challengeId().equals(riskyChallenge)).toList();
        });

        String body = mvc.perform(get(API + "/courses/" + course + "/students/" + student + "/progress")
                        .with(actingAsStudent()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(nodeOf(body, free)).containsEntry("status", "enabled").containsEntry("block_reason", null);
        assertThat(nodeOf(body, risky).get("block_reason")).isEqualTo("no_lives");
        verify(stakes).lifeAtStakeInBatch(eq(course), eq(student), anyList());
        verify(stakes, never()).lifeAtStake(any(), any(), anyList());
    }

    private static Map<String, Object> nodeOf(String body, String nodeId) {
        List<Map<String, Object>> found = JsonPath.read(body, "$.data.nodes[?(@.node_id=='" + nodeId + "')]");
        assertThat(found).hasSize(1);
        return found.get(0);
    }

    private UUID challenge() {
        UUID challenge = UUID.randomUUID();
        lenient().when(motorCatalog.findChallenge(challenge)).thenReturn(Optional.of(
                new MotorChallengeDetail(challenge, "PUBLISHED", NodeType.PRACTICAL_CHALLENGE, professor)));
        return challenge;
    }

    private String createStandardChallenge(UUID challenge) throws Exception {
        String section = create(API + "/courses/" + course + "/sections", "{\"name\":\"Unidad\",\"sort_order\":1}");
        return createStandardChallenge(section, challenge, 1);
    }

    private String createStandardChallenge(String section, UUID challenge, int sortOrder) throws Exception {
        return create(API + "/sections/" + section + "/nodes",
                "{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"n-" + UUID.randomUUID() + "\",\"sort_order\":"
                        + sortOrder + ",\"challenge_id\":\"" + challenge + "\",\"mandatory\":false,"
                        + "\"lives_policy\":\"STANDARD\"}");
    }

    private String studentGate(String node) {
        return API + "/courses/" + course + "/nodes/" + node + "/eligibility";
    }

    private String create(String url, String json) throws Exception {
        String body = mvc.perform(post(url).with(actingAs(Roles.COURSE_PROFESSOR, professor))
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    private RequestPostProcessor actingAsStudent() {
        return actingAs(Roles.STUDENT, student);
    }

    private static RequestPostProcessor actingAs(String role, UUID userId) {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            request.addHeader("X-User-Id", userId.toString());
            request.addHeader("X-User-Roles", role);
            return request;
        };
    }

    private static RequestPostProcessor actingAsService() {
        return request -> {
            request.addHeader("X-Principal-Type", "service");
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            request.addHeader("X-Service-Id", "challenge-service");
            request.addHeader("X-Service-Scopes", "roadmap.gate.read");
            return request;
        };
    }
}
