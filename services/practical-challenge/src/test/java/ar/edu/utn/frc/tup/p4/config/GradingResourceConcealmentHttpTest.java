package ar.edu.utn.frc.tup.p4.config;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.services.ChallengeAccessPolicy;
import ar.edu.utn.frc.tup.p4.services.RequestTeachingMemberships;
import ar.edu.utn.frc.tup.p4.authz.AuthzAutoConfiguration;
import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.PermissionCache;
import ar.edu.utn.frc.tup.p4.authz.PermissionSnapshot;
import ar.edu.utn.frc.tup.p4.authz.PermissionSource;
import ar.edu.utn.frc.tup.p4.controllers.EvaluationRubricController;
import ar.edu.utn.frc.tup.p4.controllers.GradingPlanController;
import ar.edu.utn.frc.tup.p4.controllers.ReferenceSolutionController;
import ar.edu.utn.frc.tup.p4.engine.EngineService;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalyzerRegistry;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanVersionEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationProfileJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanLlmProjectionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanSelectionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanVersionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProfileDimensionWeightJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ReferenceSolutionJpaRepository;
import ar.edu.utn.frc.tup.p4.services.CriteriaRubricSupport;
import ar.edu.utn.frc.tup.p4.services.EvaluationProfileMapper;
import ar.edu.utn.frc.tup.p4.services.EvaluationRubricService;
import ar.edu.utn.frc.tup.p4.services.GradingPlanAuthoringService;
import ar.edu.utn.frc.tup.p4.services.GradingPlanNormalizer;
import ar.edu.utn.frc.tup.p4.services.GradingPlanProjectionService;
import ar.edu.utn.frc.tup.p4.services.GradingPlanPromptApprovals;
import ar.edu.utn.frc.tup.p4.services.GradingPlanPromptDraftService;
import ar.edu.utn.frc.tup.p4.services.GradingPlanPromptService;
import ar.edu.utn.frc.tup.p4.services.GradingPlanSimulationService;
import ar.edu.utn.frc.tup.p4.services.LlmGradingPromptReviewService;
import ar.edu.utn.frc.tup.p4.services.ReferenceSolutionService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Real grading/reference services must conceal foreign and missing roots with the same problem response. */
@WebMvcTest({ReferenceSolutionController.class, EvaluationRubricController.class, GradingPlanController.class})
@ImportAutoConfiguration({SecurityFilterAutoConfiguration.class, AuthzAutoConfiguration.class})
@Import({SecurityConfig.class, GatewayIdentityFilter.class, AuthzConfiguration.class, OrganizationAccess.class,
        ReferenceSolutionService.class, EvaluationRubricService.class, GradingPlanAuthoringService.class,
        GradingPlanPromptService.class, GradingPlanPromptDraftService.class, GradingPlanSimulationService.class,
        ChallengeAccessPolicy.class, RequestTeachingMemberships.class})
class GradingResourceConcealmentHttpTest {
    private static final UUID USER = UUID.fromString("95000000-0000-4000-8000-000000000001");
    private static final UUID OWN = UUID.fromString("95000000-0000-4000-8000-000000000002");
    private static final UUID FOREIGN = UUID.fromString("95000000-0000-4000-8000-000000000003");
    private static final UUID VERSION = UUID.fromString("95000000-0000-4000-8000-000000000004");
    private static final String ROOT = "/api/practical-challenge/challenges/challenge/";
    private static final String DOCUMENT = "{\"schema_version\":1,\"language\":\"JAVA\",\"passing_threshold\":60,"
            + "\"items\":[{\"item_id\":\"quality\",\"source\":\"NON_DETERMINISTIC\",\"ref_type\":\"LLM_CRITERION\","
            + "\"ref_id\":\"quality\",\"weight\":100,\"priority\":1,\"configuration\":{\"label\":\"Quality\","
            + "\"description\":\"Request-provided expectations\",\"params\":{}}}],\"instruction_sections\":[]}";
    @Autowired private MockMvc mvc;
    @Autowired private AuthzProperties authz;
    @Autowired private PermissionCache cache;
    @MockitoBean private OrganizationProperties organizations;
    @MockitoBean private TeachingMembershipPort teachingMemberships;
    @MockitoBean private PermissionSource permissions;
    @MockitoBean private PracticalChallengeJpaRepository challenges;
    @MockitoBean private ReferenceSolutionJpaRepository references;
    @MockitoBean private EvaluationProfileJpaRepository profiles;
    @MockitoBean private ProfileDimensionWeightJpaRepository weights;
    @MockitoBean private AttemptJpaRepository attempts;
    @MockitoBean private EngineCorrectionJpaRepository corrections;
    @MockitoBean private EvaluationProfileMapper mapper;
    @MockitoBean private StaticAnalyzerRegistry analyzers;
    @MockitoBean private EngineService engine;
    @MockitoBean private ToolchainRegistry toolchains;
    @MockitoBean private CriteriaRubricSupport criteria;
    @MockitoBean private GradingPlanVersionJpaRepository versions;
    @MockitoBean private GradingPlanSelectionJpaRepository selections;
    @MockitoBean private GradingPlanLlmProjectionJpaRepository promptBindings;
    @MockitoBean private EntityManager entityManager;
    @MockitoBean private GradingPlanNormalizer normalizer;
    @MockitoBean private GradingPlanProjectionService projections;
    @MockitoBean private GradingPlanPromptApprovals approvals;
    @MockitoBean private LlmGradingPromptReviewService reviews;

    @TestConfiguration
    @EnableWebSecurity
    static class Configuration { }

    @BeforeEach
    void setup() {
        authz.setMode(AuthzProperties.Mode.ON);
        mode(MultiOrgMode.ON);
        seed(true);
    }

    static Stream<String> routes() {
        return Stream.of("reference-read", "reference-write", "rubric-read", "rubric-write", "plan-read",
                "plan-write", "draft", "simulation", "saved-prompts", "approval");
    }

    @ParameterizedTest
    @MethodSource("routes")
    void foreignAndAbsentParentsHaveIdenticalGenericProblems(String route) throws Exception {
        for (AuthzProperties.Mode permissionMode : AuthzProperties.Mode.values()) {
            authz.setMode(permissionMode);
            seed(true);
            String foreign = mvc.perform(request(route, FOREIGN)).andExpect(status().isNotFound())
                    .andReturn().getResponse().getContentAsString();
            seed(false);
            String missing = mvc.perform(request(route, FOREIGN)).andExpect(status().isNotFound())
                    .andReturn().getResponse().getContentAsString();
            assertThat(withoutTimestamp(foreign)).isEqualTo(withoutTimestamp(missing));
            assertThat(missing).contains("\"code\":\"ROUTE_NOT_FOUND\"");
        }
        assertNoPrivateAccess();
    }

    @ParameterizedTest
    @MethodSource("routes")
    void missingOrganizationIsDeniedEvenWithPermissionModeOff(String route) throws Exception {
        authz.setMode(AuthzProperties.Mode.OFF);
        mvc.perform(request(route, null)).andExpect(status().isForbidden());
        assertNoPrivateAccess();
    }

    @ParameterizedTest
    @MethodSource("routes")
    void permissionDenialStillPrecedesResourceLookup(String route) throws Exception {
        var request = request(route, OWN);
        when(permissions.load(USER)).thenReturn(new PermissionSnapshot(USER, OWN, 1, Set.of()));
        mvc.perform(request).andExpect(status().isForbidden());
        verifyNoInteractions(challenges);
        assertNoPrivateAccess();
    }

    @ParameterizedTest
    @MethodSource("routes")
    void offAndShadowRetainLegacyMissingResponses(String route) throws Exception {
        seed(false);
        for (MultiOrgMode rollout : new MultiOrgMode[]{MultiOrgMode.OFF, MultiOrgMode.SHADOW}) {
            mode(rollout);
            String body = mvc.perform(request(route, FOREIGN)).andExpect(status().isNotFound())
                    .andReturn().getResponse().getContentAsString();
            assertThat(body).contains("\"code\":\"ROUTE_NOT_FOUND\"");
        }
        assertNoPrivateAccess();
    }

    @ParameterizedTest
    @ValueSource(strings = {"reference-read", "plan-read", "draft", "saved-prompts"})
    void ownOrganizationAndLegacyModesRetainAuthorizedReads(String route) throws Exception {
        when(versions.findById(VERSION)).thenReturn(Optional.of(new GradingPlanVersionEntity(
                VERSION, "challenge", 1, "{}", "hash", USER.toString(), "policy")));
        for (MultiOrgMode rollout : MultiOrgMode.values()) {
            mode(rollout);
            mvc.perform(request(route, rollout == MultiOrgMode.ON ? OWN : FOREIGN))
                    .andExpect(status().is(rollout == MultiOrgMode.ON ? 200 : 404));
        }
    }

    private void assertNoPrivateAccess() {
        verifyNoInteractions(references, profiles, weights, attempts, corrections, versions, selections,
                promptBindings, normalizer, projections, approvals, reviews, engine);
    }

    private void mode(MultiOrgMode mode) {
        when(organizations.enforced()).thenReturn(mode == MultiOrgMode.ON);
        when(organizations.shadow()).thenReturn(mode == MultiOrgMode.SHADOW);
    }

    private void seed(boolean exists) {
        var challenge = PracticalChallengeEntity.builder().id("challenge").organizationId(OWN)
                .userCreatorId(USER.toString()).statement("Example statement").build();
        var result = exists ? Optional.of(challenge) : Optional.<PracticalChallengeEntity>empty();
        when(challenges.findById("challenge")).thenReturn(result);
        when(challenges.findByIdWithType("challenge")).thenReturn(result);
        when(challenges.findByIdForReferenceUpdate("challenge")).thenReturn(result);
    }

    private MockHttpServletRequestBuilder request(String route, UUID organization) {
        cache.invalidateAll();
        when(permissions.load(USER)).thenReturn(new PermissionSnapshot(USER, organization == null ? OWN : organization, 1, Set.of(
                "practical-challenge.reference-solution.read", "practical-challenge.reference-solution.write",
                "practical-challenge.rubric.read", "practical-challenge.rubric.write")));
        var request = switch (route) {
            case "reference-read" -> get(ROOT + "reference-solution");
            case "reference-write" -> post(ROOT + "reference-solution/revisions").content("{}");
            case "rubric-read" -> get(ROOT + "evaluation-rubric");
            case "rubric-write" -> put(ROOT + "evaluation-rubric").content("{\"mode\":\"preset\",\"preset_name\":\"introductory\",\"preset_version\":1}");
            case "plan-read" -> get(ROOT + "grading-plan");
            case "plan-write" -> put(ROOT + "grading-plan").content("{\"document\":" + DOCUMENT + "}");
            case "draft" -> post(ROOT + "grading-plan/prompt-previews").content("{\"document\":" + DOCUMENT + "}");
            case "simulation" -> post(ROOT + "grading-plan/simulations").content("{\"document\":" + DOCUMENT
                    + ",\"cases\":[{\"case_id\":\"case-1\",\"items\":[{\"item_id\":\"quality\",\"state\":\"EVALUATED\",\"score\":80}]}]}");
            case "saved-prompts" -> get(ROOT + "grading-plan/versions/" + VERSION + "/prompts");
            case "approval" -> put(ROOT + "grading-plan/versions/" + VERSION + "/items/quality/prompt/approval")
                    .content("{\"rubric_version_id\":\"" + VERSION + "\",\"preview_sha256\":\"" + "0".repeat(64) + "\"}");
            default -> throw new IllegalArgumentException(route);
        };
        request.contentType(MediaType.APPLICATION_JSON).header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, USER.toString()).header(IdentityHeaders.USER_ROLES, "PROFESSOR");
        return organization == null ? request : request.header(IdentityHeaders.ORGANIZATION_ID, organization.toString());
    }

    private static String withoutTimestamp(String problem) {
        return problem.replaceAll("\"timestamp\":\"[^\"]*\"", "\"timestamp\":\"ignored\"");
    }
}
