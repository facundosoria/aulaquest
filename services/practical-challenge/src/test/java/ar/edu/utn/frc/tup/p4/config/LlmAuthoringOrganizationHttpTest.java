package ar.edu.utn.frc.tup.p4.config;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.services.ChallengeAccessPolicy;
import ar.edu.utn.frc.tup.p4.services.RequestTeachingMemberships;
import ar.edu.utn.frc.tup.p4.authz.AuthzAutoConfiguration;
import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.PermissionCache;
import ar.edu.utn.frc.tup.p4.authz.PermissionSnapshot;
import ar.edu.utn.frc.tup.p4.authz.PermissionSource;
import ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.controllers.LlmGradingRubricController;
import ar.edu.utn.frc.tup.p4.dtos.LlmGradingPromptApprovalRequest;
import ar.edu.utn.frc.tup.p4.engine.rubric.DefaultGradingRubric;
import ar.edu.utn.frc.tup.p4.engine.rubric.GradingRubricVersion;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.LlmGradingVersionEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.GradingEvaluator;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LlmGradingPromptApprovalJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LlmGradingVersionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.services.AttemptReadAccessPolicy;
import ar.edu.utn.frc.tup.p4.services.GradingPlanActivation;
import ar.edu.utn.frc.tup.p4.services.GradingPlanPromptApprovals;
import ar.edu.utn.frc.tup.p4.services.LlmGradingPromptApprovalService;
import ar.edu.utn.frc.tup.p4.services.LlmGradingPromptReviewService;
import ar.edu.utn.frc.tup.p4.services.LlmGradingRubricMapper;
import ar.edu.utn.frc.tup.p4.services.LlmGradingRubricService;
import ar.edu.utn.frc.tup.p4.services.LlmGradingVersionService;
import ar.edu.utn.frc.tup.p4.services.PracticalChallengeService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Real authoring services must authorize the persisted organization before private reads or writes. */
@WebMvcTest(LlmGradingRubricController.class)
@ImportAutoConfiguration({SecurityFilterAutoConfiguration.class, AuthzAutoConfiguration.class})
@Import({SecurityConfig.class, GatewayIdentityFilter.class, AuthzConfiguration.class, OrganizationAccess.class,
        LlmGradingVersionService.class, LlmGradingPromptReviewService.class, LlmGradingPromptApprovalService.class,
        LlmGradingRubricService.class, LlmGradingRubricMapper.class,
        ChallengeAccessPolicy.class, RequestTeachingMemberships.class})
class LlmAuthoringOrganizationHttpTest {
    private static final UUID USER = UUID.fromString("92000000-0000-4000-8000-000000000001");
    private static final UUID OWN = UUID.fromString("92000000-0000-4000-8000-000000000002");
    private static final UUID FOREIGN = UUID.fromString("92000000-0000-4000-8000-000000000003");
    private static final UUID VERSION = UUID.fromString("92000000-0000-4000-8000-000000000004");
    private static final String ROOT = "/api/practical-challenge/challenges/challenge/";
    @Autowired private MockMvc mvc;
    @Autowired private AuthzProperties authz;
    @Autowired private PermissionCache cache;
    @Autowired private LlmGradingPromptReviewService reviews;
    @MockitoBean private OrganizationProperties organizations;
    @MockitoBean private TeachingMembershipPort teachingMemberships;
    @MockitoBean private PermissionSource permissions;
    @MockitoBean private PracticalChallengeJpaRepository challenges;
    @MockitoBean private LlmGradingVersionJpaRepository versions;
    @MockitoBean private LlmGradingPromptApprovalJpaRepository approvals;
    @MockitoBean private AttemptJpaRepository attempts;
    @MockitoBean private AttemptReadAccessPolicy attemptAccess;
    @MockitoBean private PracticalChallengeService challengeAccess;
    @MockitoBean private GradingPlanActivation plans;
    @MockitoBean private GradingPlanPromptApprovals planApprovals;
    @MockitoBean private EntityManager entityManager;
    private PracticalChallengeEntity challenge;
    private String previewHash;

    @TestConfiguration
    @EnableWebSecurity
    static class Configuration { }

    @BeforeEach
    void setup() {
        authz.setMode(AuthzProperties.Mode.ON);
        mode(MultiOrgMode.ON);
        var rubric = DefaultGradingRubric.create();
        challenge = PracticalChallengeEntity.builder().id("challenge").organizationId(OWN)
                .userCreatorId(USER.toString()).llmGradingVersionId(VERSION).gradingEvaluator(GradingEvaluator.LLM)
                .challengeType(ChallengeTypeEntity.builder().id("java-algorithms-auto-tests-v1").build()).build();
        var saved = LlmGradingVersionEntity.builder().id(VERSION).practicalChallengeId("challenge").version(1)
                .promptTemplateVersion(DefaultGradingRubric.PROMPT_TEMPLATE_VERSION)
                .rubricContent(JsonMapper.builder().build().writeValueAsString(rubric)).createdAt(Instant.now()).build();
        when(challenges.findById("challenge")).thenReturn(Optional.of(challenge));
        when(challenges.findByIdForReferenceUpdate("challenge")).thenReturn(Optional.of(challenge));
        when(versions.findById(VERSION)).thenReturn(Optional.of(saved));
        when(versions.findByIdAndPracticalChallengeId(VERSION, "challenge")).thenReturn(Optional.of(saved));
        when(versions.saveAndFlush(any())).thenAnswer(call -> {
            LlmGradingVersionEntity allocated = call.getArgument(0);
            when(versions.findById(allocated.getId())).thenReturn(Optional.of(allocated));
            return allocated;
        });
        previewHash = new LlmGradingPromptApprovalService(org.mockito.Mockito.mock(LlmGradingPromptApprovalJpaRepository.class))
                .preview(new GradingRubricVersion(VERSION, "challenge", 1, saved.getPromptTemplateVersion(), rubric)).previewSha256();
    }

    @ParameterizedTest
    @ValueSource(strings = {"rubric", "evaluator", "prompt", "approval"})
    void foreignAndMissingRootsHaveTheSameResponseBeforePrivateAccess(String route) throws Exception {
        for (AuthzProperties.Mode permissionMode : AuthzProperties.Mode.values()) {
            authz.setMode(permissionMode);
            when(challenges.findById("challenge")).thenReturn(Optional.of(challenge));
            when(challenges.findByIdForReferenceUpdate("challenge")).thenReturn(Optional.of(challenge));
            String foreign = mvc.perform(request(route, FOREIGN)).andExpect(status().isNotFound())
                    .andReturn().getResponse().getContentAsString();
            when(challenges.findById("challenge")).thenReturn(Optional.empty());
            when(challenges.findByIdForReferenceUpdate("challenge")).thenReturn(Optional.empty());
            String missing = mvc.perform(request(route, OWN)).andExpect(status().isNotFound())
                    .andReturn().getResponse().getContentAsString();
            assertThat(withoutTimestamp(foreign)).isEqualTo(withoutTimestamp(missing));
        }
        assertNoPrivateAccess();
    }

    @ParameterizedTest
    @ValueSource(strings = {"rubric", "evaluator", "prompt", "approval"})
    void ownOrganizationAndOffShadowKeepCreatorAccess(String route) throws Exception {
        mvc.perform(request(route, OWN)).andExpect(status().isOk());
        for (MultiOrgMode rollout : new MultiOrgMode[]{MultiOrgMode.OFF, MultiOrgMode.SHADOW}) {
            mode(rollout);
            mvc.perform(request(route, FOREIGN)).andExpect(status().isNotFound());
        }
        if ("rubric".equals(route)) {
            verify(versions, org.mockito.Mockito.atLeastOnce()).saveAndFlush(any());
        } else if ("evaluator".equals(route)) {
            assertThat(challenge.getGradingEvaluator()).isEqualTo(GradingEvaluator.INTERNAL);
        } else if ("approval".equals(route)) {
            verify(approvals, org.mockito.Mockito.atLeastOnce()).saveAndFlush(any());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"rubric", "evaluator", "prompt", "approval"})
    void creatorAndPermissionChecksRemainRequired(String route) throws Exception {
        var denied = request(route, OWN);
        when(permissions.load(USER)).thenReturn(new PermissionSnapshot(USER, OWN, 1, Set.of()));
        mvc.perform(denied).andExpect(status().isForbidden());
        ReflectionTestUtils.setField(challenge, "userCreatorId", "other-teacher");
        for (MultiOrgMode rollout : MultiOrgMode.values()) {
            mode(rollout);
            mvc.perform(request(route, OWN)).andExpect(status().isNotFound());
        }
        assertNoPrivateAccess();
    }

    @ParameterizedTest
    @ValueSource(strings = {"rubric", "evaluator", "prompt", "approval"})
    void missingOrganizationIsDeniedEvenWithPermissionModeOff(String route) throws Exception {
        authz.setMode(AuthzProperties.Mode.OFF);
        mvc.perform(request(route, null)).andExpect(status().isForbidden());
        assertNoPrivateAccess();
    }

    @ParameterizedTest
    @ValueSource(strings = {"rubric", "evaluator", "approval"})
    void lockedRefreshCannotReplaceOrganizationAuthority(String route) throws Exception {
        doAnswer(call -> {
            ReflectionTestUtils.setField(challenge, "organizationId", FOREIGN);
            return null;
        }).when(entityManager).refresh(challenge);
        mvc.perform(request(route, OWN)).andExpect(status().isNotFound());
        assertNoPrivateAccess();
    }

    @Test
    void approvalRechecksOrganizationAfterItsSecondLockedRefresh() throws Exception {
        var refreshes = new AtomicInteger();
        doAnswer(call -> {
            if (refreshes.incrementAndGet() == 2) {
                ReflectionTestUtils.setField(challenge, "organizationId", FOREIGN);
            }
            return null;
        }).when(entityManager).refresh(challenge);
        mvc.perform(request("approval", OWN)).andExpect(status().isNotFound());
        assertThat(refreshes.get()).isEqualTo(2);
        assertNoPrivateAccess();
    }

    @Test
    void unconfiguredPromptStillChecksOrganizationBeforeEmptyReturn() throws Exception {
        ReflectionTestUtils.setField(challenge, "llmGradingVersionId", null);
        mvc.perform(request("prompt", FOREIGN)).andExpect(status().isNotFound());
        mvc.perform(request("prompt", OWN)).andExpect(status().isNoContent());
        verifyNoInteractions(versions, approvals);
    }

    @Test
    void exactVersionReviewCannotBypassThePersistedParent() {
        var request = new MockHttpServletRequest();
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "user");
        request.addHeader(IdentityHeaders.USER_ID, USER.toString());
        request.addHeader(IdentityHeaders.ORGANIZATION_ID, FOREIGN.toString());
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        try {
            assertThatThrownBy(() -> reviews.preview("challenge", USER.toString(), VERSION))
                    .isInstanceOf(ResourceNotFoundException.class);
            assertThatThrownBy(() -> reviews.approve("challenge", USER.toString(),
                    new LlmGradingPromptApprovalRequest(VERSION, previewHash))).isInstanceOf(ResourceNotFoundException.class);
            assertNoPrivateAccess();
        } finally {
            RequestContextHolder.resetRequestAttributes();
        }
    }

    private void assertNoPrivateAccess() {
        verifyNoInteractions(versions, approvals, attempts, plans, planApprovals);
        assertThat(challenge.getGradingEvaluator()).isEqualTo(GradingEvaluator.LLM);
        assertThat(challenge.getLlmGradingVersionId()).isEqualTo(VERSION);
    }

    private void mode(MultiOrgMode mode) {
        when(organizations.enforced()).thenReturn(mode == MultiOrgMode.ON);
        when(organizations.shadow()).thenReturn(mode == MultiOrgMode.SHADOW);
    }

    private MockHttpServletRequestBuilder request(String route, UUID organization) {
        cache.invalidateAll();
        when(permissions.load(USER)).thenReturn(new PermissionSnapshot(USER, organization == null ? OWN : organization, 1,
                Set.of("practical-challenge.rubric.read", "practical-challenge.rubric.write")));
        var request = switch (route) {
            case "rubric" -> put(ROOT + "llm-grading-rubric").content("{\"criteria\":[{\"criterion_id\":\"behavior\","
                    + "\"label\":\"Behavior\",\"description\":\"Correct behavior\",\"weight\":100}],\"instruction_sections\":[]}");
            case "evaluator" -> put(ROOT + "llm-grading-evaluator").content("{\"evaluator\":\"INTERNAL\"}");
            case "prompt" -> get(ROOT + "llm-grading-rubric/prompt");
            case "approval" -> put(ROOT + "llm-grading-rubric/prompt/approval")
                    .content("{\"rubric_version_id\":\"" + VERSION + "\",\"preview_sha256\":\"" + previewHash + "\"}");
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
