package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.courses.InMemoryCourseParticipantsClient;
import com.utn.tpi.roadmap.clients.inventory.InventoryClient;
import com.utn.tpi.roadmap.clients.inventory.StudentLives;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.clients.motor.MotorChallengeDetail;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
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
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU-48 (T9): el gate reconcilia por lote la matrícula contra Courses cuando el
 * alumno no figura en {@code student_course} (fallback pull). Si Courses no
 * responde, degrada con error explícito y nunca responde {@code not_enrolled}.
 */
@SpringBootTest
class GateEnrollmentFallbackTest {

    private static final String API = "/api/roadmap";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private StudentCourseRepository studentCourses;

    /** Doble en memoria de participantes publicado por StubClientsConfiguration (mode=stub). */
    @Autowired
    private InMemoryCourseParticipantsClient participants;

    @MockitoBean
    private CohortOwnershipClient ownership;

    @MockitoBean
    private InventoryClient inventory;

    /** El alta de nodo valida el desafío contra el Motor (HU-47). */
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
        lenient().when(inventory.fetchLives(any(), any()))
                .thenAnswer(invocation -> new StudentLives(invocation.getArgument(0), invocation.getArgument(1), 3, 0));
        lenient().when(motorCatalog.findChallenge(any()))
                .thenReturn(Optional.of(new MotorChallengeDetail(
                        UUID.randomUUID(), "PUBLISHED", NodeType.PRACTICAL_CHALLENGE, professor)));
        participants.reset();
    }

    @Test
    @DisplayName("alumno ausente que Courses reporta validado: se trae por lote y se matricula")
    void absentStudentIsPulledAndEnrolled() throws Exception {
        String node = createChallengeNode();
        assertFalse(isEnrolled(), "el alumno arranca ausente de student_course");
        participants.setValidatedStudents(course, Set.of(student));

        mvc.perform(get(eligibility(node)).with(actingAsService()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.eligible").value(true))
                .andExpect(jsonPath("$.data.reason").value((Object) null));

        assertTrue(isEnrolled(), "el fallback matricula al alumno");
    }

    @Test
    @DisplayName("alumno ausente que Courses no reporta validado sigue not_enrolled")
    void absentStudentNotInCoursesStaysNotEnrolled() throws Exception {
        String node = createChallengeNode();
        participants.setValidatedStudents(course, Set.of(UUID.randomUUID()));

        mvc.perform(get(eligibility(node)).with(actingAsService()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.eligible").value(false))
                .andExpect(jsonPath("$.data.reason").value("not_enrolled"));

        assertFalse(isEnrolled(), "no se matricula a un alumno que Courses no reporta");
    }

    @Test
    @DisplayName("si Courses no responde, el fallback no se convierte en not_enrolled: origin_unavailable")
    void coursesOutageIsNeverNotEnrolled() throws Exception {
        String node = createChallengeNode();
        participants.setUnavailable(true);

        mvc.perform(get(eligibility(node)).with(actingAsService()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.eligible").value(false))
                .andExpect(jsonPath("$.data.reason").value("origin_unavailable"));

        assertFalse(isEnrolled(), "una caída de Courses no crea matrícula");
    }

    private boolean isEnrolled() {
        return studentCourses.findByCourseCohortIdAndStudentId(course, student)
                .map(row -> row.isActive())
                .orElse(false);
    }

    private String createChallengeNode() throws Exception {
        String section = create(API + "/courses/" + course + "/sections",
                "{\"name\":\"Intro\",\"sort_order\":1}");
        return create(API + "/sections/" + section + "/nodes",
                "{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"n-" + UUID.randomUUID()
                        + "\",\"sort_order\":1,\"challenge_id\":\"" + UUID.randomUUID()
                        + "\",\"lives_policy\":\"STANDARD\"}");
    }

    private String create(String url, String json) throws Exception {
        String body = mvc.perform(post(url).with(actingAs(Roles.COURSE_PROFESSOR, professor))
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    private String eligibility(String nodeId) {
        return API + "/courses/" + course + "/students/" + student + "/nodes/" + nodeId + "/eligibility";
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

    /** Headers de usuario inyectados por Gateway. */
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
