package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogUnavailableException;
import com.utn.tpi.roadmap.clients.motor.MotorChallenge;
import com.utn.tpi.roadmap.clients.motor.MotorChallengeDetail;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.models.NodeType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU-47 T2: validación endurecida del desafío en el editor. Un desafío tiene
 * que existir, estar PUBLISHED o DRAFT, ser del profesor autenticado y ser del tipo
 * del nodo; si el Motor no responde, el alta falla con 503 y no se guarda.
 */
@SpringBootTest
class ChallengeValidationTest {

    private static final String API = "/api/roadmap";

    @Autowired
    private WebApplicationContext context;

    @MockitoBean
    private CohortOwnershipClient ownership;

    @MockitoBean
    private MotorCatalogClient motorCatalog;

    private MockMvc mvc;

    private final UUID course = UUID.randomUUID();

    private final UUID professor = UUID.randomUUID();

    private final UUID otherProfessor = UUID.randomUUID();

    private String section;

    @BeforeEach
    void setUp() throws Exception {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        lenient().when(ownership.isOwner(any(), any())).thenReturn(true);
        // El autor "ajeno" no da clase en el curso: su desafío no se puede asignar.
        lenient().when(ownership.isOwner(eq(otherProfessor), any())).thenReturn(false);
        lenient().when(motorCatalog.fetchPublishedChallenges()).thenReturn(List.of());
        section = createSection();
    }

    @Test
    void draftChallengeIsAssigned() throws Exception {
        mockChallenge("DRAFT", NodeType.PRACTICAL_CHALLENGE, professor);

        createChallengeNode("PRACTICAL_CHALLENGE").andExpect(status().isCreated());
    }

    @Test
    void ownDraftWithoutAuthorInDetailIsAssigned() throws Exception {
        UUID draft = UUID.randomUUID();
        // Como el Motor real: el detalle no informa autor, el listado de borradores sí.
        mockChallenge("DRAFT", NodeType.PRACTICAL_CHALLENGE, null);
        when(motorCatalog.fetchDraftChallenges()).thenReturn(List.of(new MotorChallenge(
                draft, NodeType.PRACTICAL_CHALLENGE, "Borrador", "MEDIUM", professor)));

        createChallengeNode("PRACTICAL_CHALLENGE", draft).andExpect(status().isCreated());
    }

    @Test
    void foreignDraftIsForbidden() throws Exception {
        UUID draft = UUID.randomUUID();
        mockChallenge("DRAFT", NodeType.PRACTICAL_CHALLENGE, null);
        when(motorCatalog.fetchDraftChallenges()).thenReturn(List.of(new MotorChallenge(
                draft, NodeType.PRACTICAL_CHALLENGE, "Ajeno", "MEDIUM", otherProfessor)));

        createChallengeNode("PRACTICAL_CHALLENGE", draft).andExpect(status().isForbidden());
    }

    @Test
    void ownDraftWithAuthorInDetailIsAssignedWithoutTheDraftListing() throws Exception {
        // Motor nuevo: el detalle trae author_id, así que no hay que paginar borradores.
        mockChallenge("DRAFT", NodeType.PRACTICAL_CHALLENGE, professor);

        createChallengeNode("PRACTICAL_CHALLENGE").andExpect(status().isCreated());
        verify(motorCatalog, never()).fetchDraftChallenges();
    }

    @Test
    void foreignDraftWithAuthorInDetailIsForbidden() throws Exception {
        mockChallenge("DRAFT", NodeType.PRACTICAL_CHALLENGE, otherProfessor);

        createChallengeNode("PRACTICAL_CHALLENGE").andExpect(status().isForbidden());
        verify(motorCatalog, never()).fetchDraftChallenges();
    }

    @Test
    void archivedChallengeIsRejectedWithConflict() throws Exception {
        mockChallenge("ARCHIVED", NodeType.PRACTICAL_CHALLENGE, professor);

        createChallengeNode("PRACTICAL_CHALLENGE").andExpect(status().isConflict());
    }

    @Test
    void foreignChallengeIsForbidden() throws Exception {
        mockChallenge("PUBLISHED", NodeType.PRACTICAL_CHALLENGE, otherProfessor);

        createChallengeNode("PRACTICAL_CHALLENGE").andExpect(status().isForbidden());
    }

    @Test
    void challengeOfAnotherTeacherOfTheCourseIsForbidden() throws Exception {
        // El de un co-docente tampoco: cada docente arma su roadmap con sus propios desafíos.
        mockChallenge("PUBLISHED", NodeType.PRACTICAL_CHALLENGE, UUID.randomUUID());

        createChallengeNode("PRACTICAL_CHALLENGE").andExpect(status().isForbidden());
    }

    @Test
    void mismatchedChallengeTypeIsRejectedWithBadRequest() throws Exception {
        mockChallenge("PUBLISHED", NodeType.THEORETICAL_CHALLENGE, professor);

        createChallengeNode("PRACTICAL_CHALLENGE").andExpect(status().isBadRequest());
    }

    @Test
    void motorDownIsServiceUnavailable() throws Exception {
        when(motorCatalog.findChallenge(any()))
                .thenThrow(new MotorCatalogUnavailableException(new IllegalStateException("caído")));

        createChallengeNode("PRACTICAL_CHALLENGE").andExpect(status().isServiceUnavailable());
    }

    @Test
    void publishedOwnedMatchingChallengeIsCreated() throws Exception {
        mockChallenge("PUBLISHED", NodeType.PRACTICAL_CHALLENGE, professor);

        createChallengeNode("PRACTICAL_CHALLENGE").andExpect(status().isCreated());
    }

    @Test
    void editingANodeAlsoEnforcesTheChallenge() throws Exception {
        mockChallenge("PUBLISHED", NodeType.PRACTICAL_CHALLENGE, professor);
        String nodeId = JsonPath.read(createChallengeNode("PRACTICAL_CHALLENGE")
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.data.id");

        // Ahora el desafío es de otro profesor: la edición falla con 403.
        mockChallenge("PUBLISHED", NodeType.PRACTICAL_CHALLENGE, otherProfessor);
        mvc.perform(put(API + "/nodes/" + nodeId)
                        .with(actingAs(Roles.COURSE_PROFESSOR, professor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(challengeBody("PRACTICAL_CHALLENGE")))
                .andExpect(status().isForbidden());

        // La edición parcial del tipo también valida el desafío.
        mvc.perform(patch(API + "/nodes/" + nodeId)
                        .with(actingAs(Roles.COURSE_PROFESSOR, professor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"challenge_id\":\"" + UUID.randomUUID() + "\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void creatingAChallengeNodeWithoutChallengeExplainsItWithoutANullId() throws Exception {
        // En el alta el nodo todavía no tiene id: el mensaje no puede decir "El nodo null…".
        mvc.perform(post(API + "/sections/" + section + "/nodes")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"THEORETICAL_CHALLENGE\",\"name\":\"CI/CD\",\"sort_order\":1,"
                                + "\"lives_policy\":\"STANDARD\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ROADMAP_NODE_CHALLENGE_REQUIRED"))
                .andExpect(jsonPath("$.detail").value("Un nodo de tipo desafío necesita un desafío del motor."));
    }

    @Test
    void creatingAContentNodeWithChallengeExplainsItWithoutANullId() throws Exception {
        mvc.perform(post(API + "/sections/" + section + "/nodes")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"CONTENT\",\"name\":\"Lectura\",\"sort_order\":1,"
                                + "\"challenge_id\":\"" + UUID.randomUUID() + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ROADMAP_NODE_CHALLENGE_UNEXPECTED"))
                .andExpect(jsonPath("$.detail").value(not(containsString("null"))));
    }

    private void mockChallenge(String status, NodeType type, UUID author) {
        lenient().when(motorCatalog.findChallenge(any())).thenReturn(Optional.of(
                new MotorChallengeDetail(UUID.randomUUID(), status, type, author)));
    }

    private String createSection() throws Exception {
        String body = mvc.perform(post(API + "/courses/" + course + "/sections")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Intro\",\"sort_order\":1}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    private ResultActions createChallengeNode(String type) throws Exception {
        return mvc.perform(post(API + "/sections/" + section + "/nodes")
                .with(actingAs(Roles.COURSE_PROFESSOR, professor))
                .contentType(MediaType.APPLICATION_JSON)
                .content(challengeBody(type)));
    }

    private ResultActions createChallengeNode(String type, UUID challengeId) throws Exception {
        return mvc.perform(post(API + "/sections/" + section + "/nodes")
                .with(actingAs(Roles.COURSE_PROFESSOR, professor))
                .contentType(MediaType.APPLICATION_JSON)
                .content(challengeBody(type).replaceFirst(
                        "\"challenge_id\":\"[^\"]+\"", "\"challenge_id\":\"" + challengeId + "\"")));
    }

    private static String challengeBody(String type) {
        return "{\"type\":\"" + type + "\",\"name\":\"nodo-" + UUID.randomUUID()
                + "\",\"sort_order\":1,\"challenge_id\":\"" + UUID.randomUUID()
                + "\",\"lives_policy\":\"STANDARD\"}";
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
}
