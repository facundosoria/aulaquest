package com.utn.tpi.roadmap;

import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.inventory.InventoryClient;
import com.utn.tpi.roadmap.clients.inventory.InventoryAccountNotFoundException;
import com.utn.tpi.roadmap.clients.inventory.InventoryRequestRejectedException;
import com.utn.tpi.roadmap.clients.inventory.InventoryUnavailableException;
import com.utn.tpi.roadmap.clients.inventory.StudentLives;
import com.utn.tpi.roadmap.clients.motor.MotorAttemptStakesClient;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.clients.motor.MotorChallengeDetail;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.dtos.GateDtos.GateEvaluation;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.models.GateReason;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.services.GateService;
import com.utn.tpi.roadmap.support.TestOrganization;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.context.WebApplicationContext;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** HU-15, T-15.4: matrícula, vidas libres y política de vidas del nodo en el gate. */
@SpringBootTest
class GateLivesAndEnrollmentTest {

    private static final String API = "/api/roadmap";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private GateService gate;

    @Autowired
    private StudentCourseRepository studentCourses;

    @MockitoBean
    private CohortOwnershipClient ownership;

    /** Catálogo del Motor, simulado: todo desafío es del profesor y está publicado. */
    @MockitoBean
    private MotorCatalogClient motorCatalog;

    @MockitoBean
    private InventoryClient inventory;

    /** El próximo intento arriesga una vida salvo en los tests que indiquen otra cosa. */
    @MockitoBean
    private MotorAttemptStakesClient attemptStakes;

    private MockMvc mvc;

    private final UUID course = UUID.randomUUID();

    private final UUID professor = UUID.randomUUID();

    private final UUID student = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        lenient().when(ownership.isOwner(any(), any())).thenReturn(true);
        lenient().when(motorCatalog.findChallenge(any())).thenReturn(Optional.of(
                new MotorChallengeDetail(UUID.randomUUID(), "PUBLISHED",
                        NodeType.PRACTICAL_CHALLENGE, professor)));
        lenient().when(attemptStakes.lifeAtStake(any(), any(), any())).thenReturn(List.of(true));
        livesAre(2, 0);
    }

    @Test
    void anInactiveEnrollmentIsNotEnrolled() throws Exception {
        String challenge = createChallenge(LivesPolicy.STANDARD);
        enroll(course, false);

        GateEvaluation result = evaluate(challenge);

        assertFalse(result.eligible());
        assertEquals(GateReason.NOT_ENROLLED, result.reason());
    }

    @Test
    void anEnrollmentInAnotherCourseIsNotEnrolled() throws Exception {
        String challenge = createChallenge(LivesPolicy.STANDARD);
        enroll(UUID.randomUUID(), true);

        GateEvaluation result = evaluate(challenge);

        assertFalse(result.eligible());
        assertEquals(GateReason.NOT_ENROLLED, result.reason());
    }

    @Test
    void notEnrolledWinsOverNoLives() throws Exception {
        String challenge = createChallenge(LivesPolicy.STANDARD);
        livesAre(0, 0);

        GateEvaluation result = evaluate(challenge);

        assertEquals(GateReason.NOT_ENROLLED, result.reason());
    }

    @Test
    void livesAllReservedByOpenAttemptsBlockAStandardChallenge() throws Exception {
        String challenge = createChallenge(LivesPolicy.STANDARD);
        enroll(course, true);
        livesAre(2, 2);

        GateEvaluation result = evaluate(challenge);

        assertFalse(result.eligible());
        assertEquals(GateReason.NO_LIVES, result.reason());
    }

    @Test
    void oneFreeLifeIsEnoughForAStandardChallenge() throws Exception {
        String challenge = createChallenge(LivesPolicy.STANDARD);
        enroll(course, true);
        livesAre(2, 1);

        GateEvaluation result = evaluate(challenge);

        assertTrue(result.eligible());
        assertNull(result.reason());
    }

    @Test
    void anLlmChallengeIsEligibleWithZeroLives() throws Exception {
        String challenge = createChallenge(LivesPolicy.LLM);
        enroll(course, true);
        livesAre(0, 0);

        GateEvaluation result = evaluate(challenge);

        assertTrue(result.eligible());
        assertNull(result.reason());
    }

    @Test
    void anLlmChallengeDoesNotAskInventoryForLives() throws Exception {
        String llm = createChallenge(LivesPolicy.LLM);
        enroll(course, true);

        evaluate(llm);

        verify(inventory, never()).fetchLives(any(), any());
    }

    @ParameterizedTest
    @CsvSource({"2, 0", "2, 1", "2, 2", "1, 1"})
    void aRecoveryChallengeWithCurrentLivesReturnsLivesAvailable(int current, int reserved) throws Exception {
        String recovery = createChallenge(LivesPolicy.RECOVERY);
        enroll(course, true);
        livesAre(current, reserved);

        mvc.perform(get(eligibilityUrl(recovery)).with(actingAsService()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.eligible").value(false))
                .andExpect(jsonPath("$.data.reason").value("lives_available"))
                .andExpect(jsonPath("$.data.attempt_type").value("LIVES"));
    }

    @Test
    void aRecoveryChallengeWithZeroCurrentLivesIsEligible() throws Exception {
        String recovery = createChallenge(LivesPolicy.RECOVERY);
        enroll(course, true);
        livesAre(0, 0);

        mvc.perform(get(eligibilityUrl(recovery)).with(actingAsService()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.eligible").value(true))
                .andExpect(jsonPath("$.data.attempt_type").value("LIVES"));
    }

    @ParameterizedTest
    @CsvSource({"0, 0, true,", "2, 2, false, lives_available"})
    void studentRecoveryPreCheckUsesTotalLives(int current, int reserved, boolean eligible, String reason)
            throws Exception {
        String recovery = createChallenge(LivesPolicy.RECOVERY);
        enroll(course, true);
        livesAre(current, reserved);

        mvc.perform(get(API + "/courses/" + course + "/nodes/" + recovery + "/eligibility")
                .header("X-Principal-Type", "user")
                .header("X-Organization-Id", TestOrganization.ID.toString())
                .header("X-User-Id", student.toString())
                .header("X-User-Roles", "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.eligible").value(eligible))
                .andExpect(jsonPath("$.data.reason").value((Object) reason))
                .andExpect(jsonPath("$.data.attempt_type").value("LIVES"));
    }

    @Test
    void aStandardChallengeWithNoFreeLivesReturnsNoLives() throws Exception {
        String challenge = createChallenge(LivesPolicy.STANDARD);
        enroll(course, true);
        livesAre(0, 0);

        GateEvaluation result = evaluate(challenge);

        assertEquals(GateReason.NO_LIVES, result.reason());
    }

    @Test
    void aBlockedStudentSeesOnlyTheConditionNeverTheNode() throws Exception {
        String challenge = createChallenge(LivesPolicy.STANDARD);
        enroll(course, true);
        livesAre(0, 0);

        mvc.perform(get(eligibilityUrl(challenge)).with(actingAsService()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.eligible").value(false))
                .andExpect(jsonPath("$.data.reason").value("no_lives"))
                .andExpect(jsonPath("$.data.challenge_id").isString())
                .andExpect(jsonPath("$.data.attempt_type").value("NORMAL"))
                .andExpect(jsonPath("$.data.node_id").doesNotExist());
    }

    @ParameterizedTest
    @CsvSource({"STANDARD, NORMAL", "RECOVERY, LIVES"})
    void unavailableAccountingBlocksWithOriginUnavailableAndNeverA503(LivesPolicy policy, String attemptType) throws Exception {
        String challenge = createChallenge(policy);
        enroll(course, true);
        when(inventory.fetchLives(course, student))
                .thenThrow(new InventoryUnavailableException(new IllegalStateException("simulated outage")));

        mvc.perform(get(eligibilityUrl(challenge)).with(actingAsService()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.eligible").value(false))
                .andExpect(jsonPath("$.data.reason").value("origin_unavailable"))
                .andExpect(jsonPath("$.data.challenge_id").isString())
                .andExpect(jsonPath("$.data.attempt_type").value(attemptType))
                .andExpect(jsonPath("$.data.is_mandatory").value(false))
                .andExpect(content().string(not(containsString("no_lives"))));
    }

    /** Issue #235: el Motor recibe la obligatoriedad del nodo en ese curso. */
    @Test
    void mandatoryNodeIsReportedToTheEngine() throws Exception {
        String challenge = createChallenge(LivesPolicy.STANDARD, true);
        enroll(course, true);
        when(inventory.fetchLives(course, student)).thenReturn(new StudentLives(course, student, 1, 0));

        mvc.perform(get(eligibilityUrl(challenge)).with(actingAsService()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.eligible").value(true))
                .andExpect(jsonPath("$.data.is_mandatory").value(true));
    }

    /** Issue #236 + DEC-003: sin saber las vidas, la recuperación tampoco se habilita. */
    @Test
    void anAccountingOutageBlocksARecoveryNodeWithOriginUnavailable() throws Exception {
        String challenge = createChallenge(LivesPolicy.RECOVERY);
        enroll(course, true);
        when(inventory.fetchLives(course, student))
                .thenThrow(new InventoryUnavailableException(new IllegalStateException("simulated outage")));

        mvc.perform(get(eligibilityUrl(challenge)).with(actingAsService()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.eligible").value(false))
                .andExpect(jsonPath("$.data.reason").value("origin_unavailable"))
                .andExpect(jsonPath("$.data.attempt_type").value("LIVES"));
    }

    @Test
    void aMissingAccountingAccountIsA404AndNotAnOutage() throws Exception {
        String challenge = createChallenge(LivesPolicy.STANDARD);
        enroll(course, true);
        when(inventory.fetchLives(course, student)).thenThrow(new InventoryAccountNotFoundException(
                course, student, new IllegalStateException("404 ACCOUNT_NOT_FOUND")));

        mvc.perform(get(eligibilityUrl(challenge)).with(actingAsService()))
                .andExpect(status().isNotFound())
                .andExpect(result -> assertTrue(MediaType.APPLICATION_PROBLEM_JSON
                        .isCompatibleWith(MediaType.parseMediaType(result.getResponse().getContentType()))))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.title").value(not(containsString("Service Unavailable"))))
                .andExpect(jsonPath("$.detail").value(containsString("cuenta")))
                .andExpect(jsonPath("$.data").doesNotExist())
                .andExpect(jsonPath("$.eligible").doesNotExist());
    }

    @Test
    void anAccountingRejectionIsA502AndNeitherAnOutageNorAnInternalError() throws Exception {
        String challenge = createChallenge(LivesPolicy.STANDARD);
        enroll(course, true);
        when(inventory.fetchLives(course, student)).thenThrow(new InventoryRequestRejectedException(
                HttpStatus.FORBIDDEN, new IllegalStateException("403 ACCESS_FORBIDDEN req-403")));

        mvc.perform(get(eligibilityUrl(challenge)).with(actingAsService()))
                .andExpect(status().isBadGateway())
                .andExpect(result -> assertTrue(MediaType.APPLICATION_PROBLEM_JSON
                        .isCompatibleWith(MediaType.parseMediaType(result.getResponse().getContentType()))))
                .andExpect(jsonPath("$.status").value(502))
                .andExpect(jsonPath("$.type").value(InventoryRequestRejectedException.TYPE.toString()))
                .andExpect(jsonPath("$.detail").value(containsString("no autorizó")))
                .andExpect(jsonPath("$.detail").value(not(containsString("req-403"))))
                .andExpect(jsonPath("$.detail").value(not(containsString("ACCESS_FORBIDDEN"))))
                .andExpect(jsonPath("$.data").doesNotExist())
                .andExpect(jsonPath("$.eligible").doesNotExist());
    }

    @Test
    void anExpiredInventoryEntryNeverBecomesANoLivesDecision() throws Exception {
        String challenge = createChallenge(LivesPolicy.STANDARD);
        enroll(course, true);
        when(inventory.fetchLives(course, student)).thenThrow(new InventoryUnavailableException(
                new ResourceAccessException("I/O error: Accounting no responde al refrescar la entrada vencida")));

        mvc.perform(get(eligibilityUrl(challenge)).with(actingAsService()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.eligible").value(false))
                .andExpect(jsonPath("$.data.reason").value("origin_unavailable"))
                .andExpect(content().string(not(containsString("no_lives"))));
    }

    @Test
    void aNodeCreatedWithoutPolicyIsStandard() throws Exception {
        String section = createSection();
        String json = "{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"n-" + UUID.randomUUID()
                + "\",\"sort_order\":1,\"challenge_id\":\"" + UUID.randomUUID() + "\"}";

        mvc.perform(post(API + "/sections/" + section + "/nodes").with(actingAsProfessor())
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.lives_policy").value("STANDARD"));
    }

    @Test
    void onlyAChallengeCanBeExemptFromLives() throws Exception {
        String section = createSection();
        String json = "{\"type\":\"CONTENT\",\"name\":\"Reading\",\"sort_order\":1,\"lives_policy\":\"LLM\"}";

        mvc.perform(post(API + "/sections/" + section + "/nodes").with(actingAsProfessor())
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isBadRequest());
    }

    @Test
    void anExemptChallengeCannotBePatchedIntoAnExam() throws Exception {
        String recovery = createChallenge(LivesPolicy.RECOVERY);

        mvc.perform(patch(API + "/nodes/" + recovery).with(actingAsProfessor())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"type\":\"EXAM\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(containsString("recuperación o LLM")));
    }

    @Test
    void aProfessorCanPatchTheLivesPolicy() throws Exception {
        String challenge = createChallenge(LivesPolicy.STANDARD);

        mvc.perform(patch(API + "/nodes/" + challenge).with(actingAsProfessor())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"lives_policy\":\"LLM\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.lives_policy").value("LLM"));
    }

    private GateEvaluation evaluate(String nodeId) {
        return gate.evaluate(course, UUID.fromString(nodeId), student);
    }

    private void livesAre(int active, int reserved) {
        lenient().when(inventory.fetchLives(any(), any()))
                .thenAnswer(invocation -> new StudentLives(invocation.getArgument(0), invocation.getArgument(1),
                        active, reserved));
    }

    private void enroll(UUID courseCohortId, boolean active) {
        StudentCourseEntity state = new StudentCourseEntity();
        state.setCourseCohortId(courseCohortId);
        state.setStudentId(student);
        state.setActive(active);
        studentCourses.save(state);
    }

    private String createChallenge(LivesPolicy livesPolicy) throws Exception {
        return createChallenge(livesPolicy, false);
    }

    private String createChallenge(LivesPolicy livesPolicy, boolean mandatory) throws Exception {
        return create(API + "/sections/" + createSection() + "/nodes",
                "{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"n-" + UUID.randomUUID()
                        + "\",\"sort_order\":1,\"challenge_id\":\"" + UUID.randomUUID()
                        + "\",\"mandatory\":" + mandatory
                        + ",\"lives_policy\":\"" + livesPolicy + "\"}");
    }

    private String createSection() throws Exception {
        return create(API + "/courses/" + course + "/sections",
                "{\"name\":\"s-" + UUID.randomUUID() + "\",\"sort_order\":1}");
    }

    private String create(String url, String json) throws Exception {
        String body = mvc.perform(post(url).with(actingAsProfessor())
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    private String eligibilityUrl(String nodeId) {
        return API + "/courses/" + course + "/students/" + student + "/nodes/" + nodeId + "/eligibility";
    }

    /** Headers de usuario inyectados por Gateway. */
    private RequestPostProcessor actingAsProfessor() {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            request.addHeader("X-User-Id", professor.toString());
            request.addHeader("X-User-Roles", Roles.COURSE_PROFESSOR);
            return request;
        };
    }

    /** Identidad técnica inyectada por Gateway; el scope aún es opaco. */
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
