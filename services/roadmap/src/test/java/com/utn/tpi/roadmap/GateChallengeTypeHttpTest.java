package com.utn.tpi.roadmap;

import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.inventory.InventoryClient;
import com.utn.tpi.roadmap.clients.inventory.StudentLives;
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

import java.util.Optional;
import java.util.UUID;

import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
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
 * #377 en el borde HTTP: el gate del alumno informa {@code challenge_type} y el gate del Motor no,
 * con la seguridad, la base y las migraciones reales.
 */
@SpringBootTest
class GateChallengeTypeHttpTest {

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
    private InventoryClient inventory;

    private MockMvc mvc;

    private final UUID course = UUID.randomUUID();

    private final UUID professor = UUID.randomUUID();

    private final UUID student = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        lenient().when(ownership.isOwner(any(), any())).thenReturn(true);
        lenient().when(inventory.fetchLives(any(), any())).thenReturn(new StudentLives(course, student, 2, 0));
        StudentCourseEntity enrollment = new StudentCourseEntity();
        enrollment.setCourseCohortId(course);
        enrollment.setStudentId(student);
        enrollment.setActive(true);
        studentCourses.save(enrollment);
    }

    @Test
    @DisplayName("el alumno recibe la modalidad del desafío de un examen")
    void studentGate_should_reportTheExamChallengeType() throws Exception {
        UUID challenge = challengeOf(NodeType.THEORETICAL_CHALLENGE);
        String exam = createNode("EXAM", challenge, ",\"time_limit_minutes\":30");

        mvc.perform(get(API + "/courses/" + course + "/nodes/" + exam + "/eligibility")
                        .with(actingAsStudent()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.eligible").value(true))
                .andExpect(jsonPath("$.data.attempt_type").value("EXAM"))
                .andExpect(jsonPath("$.data.challenge_type").value("THEORETICAL"));
    }

    @Test
    @DisplayName("el alumno recibe la modalidad de un nodo de desafío")
    void studentGate_should_reportTheChallengeNodeType() throws Exception {
        UUID challenge = challengeOf(NodeType.PRACTICAL_CHALLENGE);
        String practical = createNode("PRACTICAL_CHALLENGE", challenge, ",\"lives_policy\":\"STANDARD\"");

        mvc.perform(get(API + "/courses/" + course + "/nodes/" + practical + "/eligibility")
                        .with(actingAsStudent()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.challenge_type").value("PRACTICAL"));
    }

    @Test
    @DisplayName("el gate del Motor no informa la modalidad ni vuelve a llamar al Motor")
    void motorGate_should_notReportTheChallengeType() throws Exception {
        UUID challenge = challengeOf(NodeType.THEORETICAL_CHALLENGE);
        String exam = createNode("EXAM", challenge, ",\"time_limit_minutes\":30");
        clearInvocations(motorCatalog);

        mvc.perform(get(API + "/courses/" + course + "/students/" + student + "/nodes/" + exam + "/eligibility")
                        .with(actingAsService()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.eligible").value(true))
                .andExpect(jsonPath("$.data.challenge_type").value(nullValue()));
        verify(motorCatalog, never()).findChallenge(eq(challenge));
    }

    private UUID challengeOf(NodeType type) {
        UUID challenge = UUID.randomUUID();
        when(motorCatalog.findChallenge(challenge)).thenReturn(Optional.of(
                new MotorChallengeDetail(challenge, "PUBLISHED", type, professor)));
        return challenge;
    }

    private String createNode(String type, UUID challenge, String extra) throws Exception {
        String section = create(API + "/courses/" + course + "/sections", "{\"name\":\"Unidad\",\"sort_order\":1}");
        return create(API + "/sections/" + section + "/nodes",
                "{\"type\":\"" + type + "\",\"name\":\"n-" + UUID.randomUUID() + "\",\"sort_order\":1,"
                        + "\"challenge_id\":\"" + challenge + "\",\"mandatory\":false" + extra + "}");
    }

    private String create(String url, String json) throws Exception {
        String body = mvc.perform(post(url).with(actingAsProfessor())
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    private RequestPostProcessor actingAsProfessor() {
        return actingAs(Roles.COURSE_PROFESSOR, professor);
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
