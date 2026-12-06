package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.clients.motor.MotorAttemptStakesClient;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.clients.motor.MotorChallengeDetail;
import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.courses.CourseAiPolicyClient;
import com.utn.tpi.roadmap.clients.courses.CourseAiPolicyUnavailableException;
import com.utn.tpi.roadmap.clients.inventory.InventoryClient;
import com.utn.tpi.roadmap.clients.inventory.StudentLives;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.GateDtos.GateEvaluation;
import com.utn.tpi.roadmap.entities.CompletedNodeEntity;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.models.AgentLevel;
import com.utn.tpi.roadmap.models.AiMode;
import com.utn.tpi.roadmap.models.AiPolicy;
import com.utn.tpi.roadmap.entities.NodePrerequisiteEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.models.GateReason;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.NodePrerequisiteRepository;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.services.GateService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** HU-15, T-15.1: servicio y endpoint de eligibility con vocabulario v3. */
@SpringBootTest
class GateServiceTest {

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

    @Autowired
    private RoadmapRepository roadmaps;

    @Autowired
    private SectionRepository sections;

    @MockitoBean
    private CohortOwnershipClient ownership;

    /** Catálogo del Motor, simulado: todo desafío es del profesor y está publicado. */
    @MockitoBean
    private MotorCatalogClient motorCatalog;

    @MockitoBean
    private InventoryClient inventory;

    /** Política de IA de la cohorte, simulada (#332). */
    @MockitoBean
    private CourseAiPolicyClient courseAiPolicy;

    /** En estos tests el próximo intento común arriesga una vida. */
    @MockitoBean
    private MotorAttemptStakesClient attemptStakes;

    @Autowired
    private NodeRepository nodes;

    private MockMvc mvc;

    private final UUID course = UUID.randomUUID();

    private final UUID professor = UUID.randomUUID();

    private final UUID student = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        lenient().when(ownership.isOwner(any(), any())).thenReturn(true);
        RoadmapTestSupport.allowTestOrganization(ownership);
        lenient().when(motorCatalog.findChallenge(any())).thenReturn(Optional.of(
                new MotorChallengeDetail(UUID.randomUUID(), "PUBLISHED",
                        NodeType.PRACTICAL_CHALLENGE, professor)));
        lenient().when(inventory.fetchLives(any(), any()))
                .thenAnswer(invocation -> new StudentLives(invocation.getArgument(0), invocation.getArgument(1),
                        2, 0));
        lenient().when(attemptStakes.lifeAtStake(any(), any(), any())).thenReturn(List.of(true));
    }

    @Test
    void mandatoryReadingDoesNotBlockAChallengeWithoutPrerequisites() throws Exception {
        String section = createSection();
        create(API + "/sections/" + section + "/nodes", mandatoryContentNode());
        String challenge = create(API + "/sections/" + section + "/nodes", challengeNode(LivesPolicy.STANDARD));
        enroll();

        GateEvaluation result = evaluate(challenge);

        assertTrue(result.eligible());
        assertNull(result.reason());
    }

    @Test
    void delegatesAndOrRulesToPrerequisiteService() throws Exception {
        String section = createSection();
        String prerequisite = create(API + "/sections/" + section + "/nodes", challengeNode(LivesPolicy.STANDARD));
        String challenge = create(API + "/sections/" + section + "/nodes", challengeNode(LivesPolicy.STANDARD));
        enroll();
        addPrerequisite(challenge, prerequisite);

        GateEvaluation result = evaluate(challenge);

        assertFalse(result.eligible());
        assertEquals(GateReason.PREREQUISITE_PENDING, result.reason());
    }

    @Test
    void returnsEligibleWhenEveryKnownRulePasses() throws Exception {
        String section = createSection();
        String prerequisite = create(API + "/sections/" + section + "/nodes", challengeNode(LivesPolicy.STANDARD));
        String challenge = create(API + "/sections/" + section + "/nodes", challengeNode(LivesPolicy.STANDARD));
        enroll();
        addPrerequisite(challenge, prerequisite);
        completedNodes.save(CompletedNodeEntity.builder()
                .studentId(student).nodeId(UUID.fromString(prerequisite)).build());

        GateEvaluation result = evaluate(challenge);

        assertTrue(result.eligible());
        assertNull(result.reason());
        assertEquals(course, result.courseCohortId());
    }

    @Test
    void repeatingTheGetDoesNotChangeStateOrResult() throws Exception {
        String section = createSection();
        String challenge = create(API + "/sections/" + section + "/nodes", challengeNode(LivesPolicy.STANDARD));
        enroll();
        String url = eligibilityUrl(challenge);
        long completedBefore = completedNodes.count();

        mvc.perform(get(url).with(actingAsService())).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.eligible").value(true))
                .andExpect(jsonPath("$.data.course_cohort_id").value(course.toString()));
        mvc.perform(get(url).with(actingAsService())).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.eligible").value(true))
                .andExpect(jsonPath("$.data.course_cohort_id").value(course.toString()));

        assertEquals(completedBefore, completedNodes.count());
    }

    @Test
    void returnsNotEnrolledAsANormalGateDecision() throws Exception {
        String section = createSection();
        String challenge = create(API + "/sections/" + section + "/nodes", challengeNode(LivesPolicy.STANDARD));

        GateEvaluation result = evaluate(challenge);

        assertFalse(result.eligible());
        assertEquals(GateReason.NOT_ENROLLED, result.reason());
        assertEquals(course, result.courseCohortId());
    }

    @Test
    void returnsCourseArchivedAsANormalGateDecision() throws Exception {
        String section = createSection();
        String challenge = create(API + "/sections/" + section + "/nodes", challengeNode(LivesPolicy.STANDARD));
        RoadmapEntity roadmap = roadmaps.findByCourseCohortIdAndPrimaryTrue(course).orElseThrow();
        roadmap.setArchived(true);
        roadmaps.save(roadmap);

        GateEvaluation result = evaluate(challenge);

        assertFalse(result.eligible());
        assertEquals(GateReason.COURSE_ARCHIVED, result.reason());
    }

    @Test
    void returnsHiddenSectionAsNotFound() throws Exception {
        String sectionId = createSection();
        String challenge = create(API + "/sections/" + sectionId + "/nodes", challengeNode(LivesPolicy.STANDARD));
        enroll();
        SectionEntity section = sections.findById(UUID.fromString(sectionId)).orElseThrow();
        section.setVisible(false);
        sections.save(section);

        ApiException error = assertThrows(ApiException.class, () -> evaluate(challenge));

        assertEquals(HttpStatus.NOT_FOUND, error.getStatusCode());
    }

    @Test
    void returnsNoLivesWhenThePortReportsZero() throws Exception {
        String section = createSection();
        String challenge = create(API + "/sections/" + section + "/nodes", challengeNode(LivesPolicy.STANDARD));
        enroll();
        when(inventory.fetchLives(course, student)).thenReturn(new StudentLives(course, student, 0, 0));

        GateEvaluation result = evaluate(challenge);

        assertFalse(result.eligible());
        assertEquals(GateReason.NO_LIVES, result.reason());
    }

    @Test
    void aCompletedNodeDoesNotIntroduceAReasonOutsideTheGateContract() throws Exception {
        String section = createSection();
        String challenge = create(API + "/sections/" + section + "/nodes", challengeNode(LivesPolicy.STANDARD));
        enroll();
        completedNodes.save(CompletedNodeEntity.builder()
                .studentId(student).nodeId(UUID.fromString(challenge)).build());

        GateEvaluation result = evaluate(challenge);

        assertTrue(result.eligible());
        assertNull(result.reason());
    }

    /** Issue #236: con vidas libres la recuperación no se ofrece. */
    @Test
    void aRecoveryNodeIsBlockedWhileTheStudentHasLives() throws Exception {
        String section = createSection();
        String recovery = create(API + "/sections/" + section + "/nodes", challengeNode(LivesPolicy.RECOVERY));
        enroll();
        when(inventory.fetchLives(course, student)).thenReturn(new StudentLives(course, student, 1, 0));

        GateEvaluation result = evaluate(recovery);

        assertFalse(result.eligible());
        assertEquals(GateReason.LIVES_AVAILABLE, result.reason());
    }

    @Test
    void aRecoveryNodeCanBeEligibleWithZeroLives() throws Exception {
        String section = createSection();
        String recovery = create(API + "/sections/" + section + "/nodes", challengeNode(LivesPolicy.RECOVERY));
        enroll();
        when(inventory.fetchLives(course, student)).thenReturn(new StudentLives(course, student, 0, 0));

        GateEvaluation result = evaluate(recovery);

        assertTrue(result.eligible());
        assertNull(result.reason());
    }

    @Test
    void returnsNotFoundForAnUnknownNode() {
        assertThrows(ApiException.class, () -> gate.evaluate(course, UUID.randomUUID(), student));
    }

    @Test
    void validServiceCallReturnsTheStableResponse() throws Exception {
        String section = createSection();
        String challenge = create(API + "/sections/" + section + "/nodes", challengeNode(LivesPolicy.STANDARD));
        enroll();

        mvc.perform(get(eligibilityUrl(challenge)).with(actingAsService()))
                .andExpect(status().isOk())
                .andExpect(content().json("{\"data\":{\"eligible\":true,\"reason\":null}}"));
    }

    @Test
    void requestWithoutAuthenticationIsRejected() throws Exception {
        mvc.perform(get(eligibilityUrl(UUID.randomUUID().toString())))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void userPrincipalIsRejectedOnTheServiceEndpoint() throws Exception {
        mvc.perform(get(eligibilityUrl(UUID.randomUUID().toString()))
                        .with(actingAs(Roles.STUDENT, student)))
                .andExpect(status().isForbidden());
    }

    @Test
    void serviceGetsProblemDetailsForAnUnknownNode() throws Exception {
        createSection();
        mvc.perform(get(eligibilityUrl(UUID.randomUUID().toString())).with(actingAsService())
                        .header("X-Request-Id", "gate-test"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.trace_id").value("gate-test"));
    }

    /** #332: ai_allowed combina el permiso de la cohorte en Courses con la marca del nodo. */
    @Test
    void eligibilityReportsAiAllowedOnlyWhenCourseAndNodeAllowIt() throws Exception {
        String section = createSection();
        String challenge = create(API + "/sections/" + section + "/nodes", challengeNode(LivesPolicy.STANDARD));
        enroll();
        markUsesAi(challenge, true);

        when(courseAiPolicy.isAiEnabled(course)).thenReturn(true);
        assertTrue(evaluate(challenge).aiAllowed());

        when(courseAiPolicy.isAiEnabled(course)).thenReturn(false);
        assertFalse(evaluate(challenge).aiAllowed());
    }

    /** Los asistentes del nodo viajan en el gate: el Motor decide con ellos. */
    @Test
    void eligibilityReportsTheAiRolesOfTheNode() throws Exception {
        String section = createSection();
        String challenge = create(API + "/sections/" + section + "/nodes", challengeNode(LivesPolicy.STANDARD));
        enroll();
        markUsesAi(challenge, true);
        NodeEntity stored = nodes.findById(UUID.fromString(challenge)).orElseThrow();
        stored.setAiRoles("TUTOR,CORRECTOR");
        nodes.saveAndFlush(stored);
        when(courseAiPolicy.isAiEnabled(course)).thenReturn(true);

        assertEquals(List.of("TUTOR", "CORRECTOR"), evaluate(challenge).aiRoles());
    }

    /** #332: una política inaccesible no bloquea el intento pero nunca concede IA. */
    @Test
    void eligibilityFailsClosedWhenAiPolicyIsUnavailable() throws Exception {
        String section = createSection();
        String challenge = create(API + "/sections/" + section + "/nodes", challengeNode(LivesPolicy.STANDARD));
        enroll();
        markUsesAi(challenge, true);
        when(courseAiPolicy.isAiEnabled(course))
                .thenThrow(new CourseAiPolicyUnavailableException(new IllegalStateException("courses down")));

        GateEvaluation result = evaluate(challenge);

        assertTrue(result.eligible());
        assertFalse(result.aiAllowed());
    }

    /** #332: una marca explícita en off no consulta Courses: el nodo ya apagó la IA. */
    @Test
    void nodeThatTurnsAiOffDoesNotConsultTheCoursePolicy() throws Exception {
        String section = createSection();
        String challenge = create(API + "/sections/" + section + "/nodes", challengeNode(LivesPolicy.STANDARD));
        enroll();
        markUsesAi(challenge, false);

        GateEvaluation result = evaluate(challenge);

        assertFalse(result.aiAllowed());
        verifyNoInteractions(courseAiPolicy);
    }

    /** Sin override la IA la decide el desafío y la cohorte: el nodo no la apaga. */
    @Test
    void nodeWithoutAiOverrideLeavesTheDecisionToTheChallengeAndTheCourse() throws Exception {
        String section = createSection();
        String challenge = create(API + "/sections/" + section + "/nodes", challengeNode(LivesPolicy.STANDARD));
        enroll();
        markUsesAi(challenge, null);
        when(courseAiPolicy.isAiEnabled(course)).thenReturn(true);

        assertTrue(evaluate(challenge).aiAllowed());

        when(courseAiPolicy.isAiEnabled(course)).thenReturn(false);

        assertFalse(evaluate(challenge).aiAllowed());
    }

    /** Contract 01: the gate carries ai_policy next to the unchanged ai_allowed. */
    @Test
    void eligibilityReportsTheAiPolicyOfEveryNodeShape() throws Exception {
        String section = createSection();
        String challenge = create(API + "/sections/" + section + "/nodes", challengeNode(LivesPolicy.STANDARD));
        enroll();
        when(courseAiPolicy.isAiEnabled(course)).thenReturn(true);

        markAi(challenge, true, AiMode.AGENT, AgentLevel.ASSISTED);
        assertEquals(AiPolicy.ASSISTED, evaluate(challenge).aiPolicy());
        markAi(challenge, true, AiMode.AGENT, AgentLevel.AGENTIC);
        assertEquals(AiPolicy.AGENT, evaluate(challenge).aiPolicy());
        markAi(challenge, true, AiMode.TUTOR, null);
        assertEquals(AiPolicy.SOCRATIC_TUTOR, evaluate(challenge).aiPolicy());
        // A node saved before V104 (uses_ai = true, no mode) keeps today's behaviour.
        markAi(challenge, true, null, null);
        assertEquals(AiPolicy.SOCRATIC_TUTOR, evaluate(challenge).aiPolicy());
        // Inherit: the gate carries no ai_policy, the Engine resolves the challenge's tutor.
        markAi(challenge, null, null, null);
        assertNull(evaluate(challenge).aiPolicy());
        assertTrue(evaluate(challenge).aiAllowed());
        markAi(challenge, false, null, null);
        assertEquals(AiPolicy.NONE, evaluate(challenge).aiPolicy());
        assertFalse(evaluate(challenge).aiAllowed());
    }

    /** A cohort with the AI off yields NONE whatever the node asks for, and ai_allowed stays false. */
    @Test
    void eligibilityReportsNoPolicyWhenTheCohortTurnsTheAiOff() throws Exception {
        String section = createSection();
        String challenge = create(API + "/sections/" + section + "/nodes", challengeNode(LivesPolicy.STANDARD));
        enroll();
        markAi(challenge, true, AiMode.AGENT, AgentLevel.AGENTIC);
        when(courseAiPolicy.isAiEnabled(course)).thenReturn(false);

        GateEvaluation result = evaluate(challenge);

        assertFalse(result.aiAllowed());
        assertEquals(AiPolicy.NONE, result.aiPolicy());
    }

    /** Fail-closed: when Courses does not answer, the policy is NONE. */
    @Test
    void eligibilityReportsNoPolicyWhenCoursesIsDown() throws Exception {
        String section = createSection();
        String challenge = create(API + "/sections/" + section + "/nodes", challengeNode(LivesPolicy.STANDARD));
        enroll();
        markAi(challenge, true, AiMode.AGENT, AgentLevel.ASSISTED);
        when(courseAiPolicy.isAiEnabled(course))
                .thenThrow(new CourseAiPolicyUnavailableException(new IllegalStateException("courses down")));

        GateEvaluation result = evaluate(challenge);

        assertTrue(result.eligible());
        assertFalse(result.aiAllowed());
        assertEquals(AiPolicy.NONE, result.aiPolicy());
    }

    private void markAi(String nodeId, Boolean usesAi, AiMode mode, AgentLevel level) {
        NodeEntity node = nodes.findById(UUID.fromString(nodeId)).orElseThrow();
        node.setUsesAi(usesAi);
        node.setAiMode(mode);
        node.setAgentLevel(level);
        nodes.saveAndFlush(node);
    }

    private void markUsesAi(String nodeId, Boolean usesAi) {
        NodeEntity node = nodes.findById(UUID.fromString(nodeId)).orElseThrow();
        node.setUsesAi(usesAi);
        nodes.save(node);
    }

    private GateEvaluation evaluate(String nodeId) {
        return gate.evaluate(course, UUID.fromString(nodeId), student);
    }

    private void enroll() {
        StudentCourseEntity state = new StudentCourseEntity();
        state.setCourseCohortId(course);
        state.setStudentId(student);
        state.setActive(true);
        studentCourses.save(state);
    }

    private void addPrerequisite(String nodeId, String prerequisiteNodeId) {
        NodePrerequisiteEntity edge = new NodePrerequisiteEntity();
        edge.setNodeId(UUID.fromString(nodeId));
        edge.setPrerequisiteNodeId(UUID.fromString(prerequisiteNodeId));
        prerequisites.save(edge);
    }

    private String createSection() throws Exception {
        return create(API + "/courses/" + course + "/sections", "{\"name\":\"Intro\",\"sort_order\":1}");
    }

    private String create(String url, String json) throws Exception {
        String body = mvc.perform(post(url).with(actingAs(Roles.COURSE_PROFESSOR, professor))
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    private String eligibilityUrl(String nodeId) {
        return API + "/courses/" + course + "/students/" + student + "/nodes/" + nodeId + "/eligibility";
    }

    private static String mandatoryContentNode() {
        return "{\"type\":\"CONTENT\",\"name\":\"Reading\",\"sort_order\":1,\"mandatory\":true,"
                + "\"lives_policy\":\"STANDARD\"}";
    }

    private static String challengeNode(LivesPolicy livesPolicy) {
        return "{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"n-" + UUID.randomUUID()
                + "\",\"sort_order\":2,\"challenge_id\":\"" + UUID.randomUUID()
                + "\",\"lives_policy\":\"" + livesPolicy + "\"}";
    }

    /** Headers de usuario inyectados por Gateway. */
    private static RequestPostProcessor actingAs(String role, UUID userId) {
        return RoadmapTestSupport.actingAs(role, userId);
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
