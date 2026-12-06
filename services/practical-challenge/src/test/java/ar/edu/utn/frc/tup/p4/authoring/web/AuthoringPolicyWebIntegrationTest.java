package ar.edu.utn.frc.tup.p4.authoring.web;

import ar.edu.utn.frc.tup.p4.authoring.application.AuthoringOperationDispatcher;
import ar.edu.utn.frc.tup.p4.authoring.application.WorkspaceSnapshotService;
import ar.edu.utn.frc.tup.p4.authoring.application.WorkspaceSnapshotService.SnapshotFile;
import ar.edu.utn.frc.tup.p4.authoring.application.WorkspaceSnapshotService.WorkspaceSnapshot;
import ar.edu.utn.frc.tup.p4.authoring.infrastructure.HttpCourseAuthoringPolicyAdapter;
import ar.edu.utn.frc.tup.p4.authoring.repository.AuthoringOperationRepository;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.LanguageEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.entities.ProfileEntity;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.repositories.ChallengeTypeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LanguageJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProfileJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.support.TestGitProviderConfiguration;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Public web contract of a denied course policy: the existing 503 problem
 * envelope, its wire code and its fixed detail, with no persisted operation.
 */
@SpringBootTest(properties = {
        "app.git.default-provider=local",
        "app.git.github.base-template-repository=https://git.test/org/base-template",
        "app.git.github.base-template-commit-sha=base-sha",
        "app.authoring.llm.dispatch-enabled=false",
        "app.client-secret=test-secret",
        "app.challenges.provisioning.sweeper-interval=PT1H",
        "app.attempts.provisioning.sweeper-interval=PT1H",
        "spring.jpa.open-in-view=true"
})
@AutoConfigureMockMvc
@Import(TestGitProviderConfiguration.class)
class AuthoringPolicyWebIntegrationTest {

    private static final String CHALLENGES = "/api/practical-challenge/challenges";

    private static final String COHORT_ID = "01890ef0-7f90-4000-8000-000000000001";

    private static final String COHORT_PATH = "/api/course/course-cohorts/" + COHORT_ID;

    private static final String ORGANIZATION_ID = "00000000-0000-4000-8000-000000000002";

    private static final String OTHER_COHORT_ID = "01890ef0-7f90-4000-8000-000000000002";

    @RegisterExtension
    static WireMockExtension gateway = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort()).build();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PracticalChallengeJpaRepository challenges;

    @Autowired
    private AuthoringOperationRepository operations;

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoBean
    private WorkspaceSnapshotService snapshots;

    @MockitoBean
    private AuthoringOperationDispatcher dispatcher;

    @MockitoSpyBean
    private HttpCourseAuthoringPolicyAdapter coursePolicy;

    @Autowired
    private LanguageJpaRepository languages;

    @Autowired
    private ProfileJpaRepository profiles;

    @Autowired
    private ChallengeTypeJpaRepository types;

    private String challengeId;

    private String professor;

    @DynamicPropertySource
    static void gatewayLocation(DynamicPropertyRegistry registry) {
        registry.add("app.gateway-url", gateway::baseUrl);
    }

    @BeforeEach
    void seedsAChallengeAndADeniedPolicy() {
        professor = UUID.randomUUID().toString();
        when(snapshots.snapshotFor(any(PracticalChallengeEntity.class), eq(professor)))
                .thenReturn(new WorkspaceSnapshot("base-revision", "snapshot", "[]",
                        List.of(new SnapshotFile("a.txt", "old", "before"))));
        gateway.stubFor(get(urlPathEqualTo(COHORT_PATH)).willReturn(okJson(
                "{\"id\":\"" + COHORT_ID + "\",\"ai_enabled\":true,\"authoring_enabled\":false}")));
        gateway.stubFor(get(urlPathEqualTo("/api/course/course-cohorts/" + COHORT_ID
                + "/teaching-memberships/" + professor)).willReturn(okJson(
                "{\"course_cohort_id\":\"" + COHORT_ID + "\",\"user_id\":\"" + professor
                        + "\",\"active\":true,\"role\":\"PROFESSOR\"}")));
        challengeId = UUID.randomUUID().toString();
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        LanguageEntity language = languages.saveAndFlush(LanguageEntity.builder()
                .id("language-" + suffix).name("JAVA-" + suffix).build());
        ProfileEntity profile = profiles.saveAndFlush(ProfileEntity.builder()
                .id("profile-" + suffix).name("profile-" + suffix).language(language).version(1).active(true)
                .build());
        ChallengeTypeEntity type = types.saveAndFlush(ChallengeTypeEntity.builder()
                .id("type-" + suffix).profile(profile)
                .modificationDatetime(Instant.parse("2026-10-22T12:00:00Z"))
                .version(1).active(true).allowMultifile(true).build());
        challenges.saveAndFlush(PracticalChallengeEntity.builder()
                .id(challengeId).organizationId(UUID.fromString(ORGANIZATION_ID)).challengeId(challengeId)
                .challengeType(type).statement("statement")
                .repositoryUrl("org/repository").versionCommitSha("base-revision").courseId("course")
                .courseCohortId(COHORT_ID).userCreatorId(professor)
                .creationDatetime(Instant.parse("2026-10-22T12:00:00Z")).version(1)
                .provisioningStatus(ProvisioningStatus.READY).build());
    }

    @Test
    void deniedPolicyAnswersTheExistingExactProblemAndPersistsNothing() throws Exception {
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .post(CHALLENGES + "/" + challengeId + "/authoring/operations")
                        .headers(user(professor))
                        .header("Idempotency-Key", "key-denied-web")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"instruction\":\"Add validation\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("course_authoring_policy_unavailable"))
                .andExpect(jsonPath("$.detail").value("The course authoring policy cannot be confirmed"));

        assertThat(operations.findByTeacherIdAndChallengeIdAndIdempotencyKey(professor, challengeId,
                "key-denied-web")).isEmpty();
        verify(dispatcher, never()).submitAfterCommit(anyString());
    }

    @Test
    void enabledPolicyCreatesTheOperationForThePersistedCohort() throws Exception {
        gateway.stubFor(get(urlPathEqualTo(COHORT_PATH)).willReturn(okJson(
                "{\"id\":\"" + COHORT_ID + "\",\"ai_enabled\":true,"
                        + "\"authoring_enabled\":true,\"name\":\"cohort\"}")));

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .post(CHALLENGES + "/" + challengeId + "/authoring/operations")
                        .headers(user(professor))
                        .header("Idempotency-Key", "key-allowed-web")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"instruction\":\"Add validation\"}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("PENDING_DISPATCH"));

        assertThat(operations.findByTeacherIdAndChallengeIdAndIdempotencyKey(professor, challengeId,
                "key-allowed-web")).hasValueSatisfying(operation ->
                        assertThat(operation.getCourseCohortId()).isEqualTo(COHORT_ID));
        verify(dispatcher).submitAfterCommit(anyString());
    }

    @Test
    void aCohortChangedWhileTheRealGateRunsIsRevalidatedUnderTheLock() throws Exception {
        gateway.stubFor(get(urlPathEqualTo(COHORT_PATH)).willReturn(okJson(
                "{\"id\":\"" + COHORT_ID + "\",\"ai_enabled\":true,\"authoring_enabled\":true}")));
        gateway.stubFor(get(urlPathEqualTo("/api/course/course-cohorts/" + OTHER_COHORT_ID
                + "/teaching-memberships/" + professor)).willReturn(okJson(
                "{\"course_cohort_id\":\"" + OTHER_COHORT_ID + "\",\"user_id\":\"" + professor
                        + "\",\"active\":true,\"role\":\"PROFESSOR\"}")));
        doAnswer(invocation -> {
            invocation.callRealMethod();
            jdbc.update("update practical_challenges set course_cohort_id = ? where practical_challenge_id = ?",
                    OTHER_COHORT_ID, challengeId);
            return null;
        }).when(coursePolicy).requireAuthoringEnabled(COHORT_ID);

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .post(CHALLENGES + "/" + challengeId + "/authoring/operations")
                        .headers(user(professor))
                        .header("Idempotency-Key", "key-stale-context")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"instruction\":\"Add validation\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("course_authoring_policy_unavailable"));

        assertThat(operations.findByTeacherIdAndChallengeIdAndIdempotencyKey(professor, challengeId,
                "key-stale-context")).isEmpty();
        verify(dispatcher, never()).submitAfterCommit(anyString());
    }

    private static HttpHeaders user(String userId) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, userId);
        headers.add(IdentityHeaders.USER_ROLES, "PROFESSOR");
        headers.add(IdentityHeaders.ORGANIZATION_ID, ORGANIZATION_ID);
        return headers;
    }

}
