package ar.edu.utn.frc.tup.p4.attempts.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.worker.PracticalProvisioningWorker;
import ar.edu.utn.frc.tup.p4.platform.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.platform.job.JwksRefreshJob;
import ar.edu.utn.frc.tup.p4.progress.ProgressParametersFixtures;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.error.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParametersProvider;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

/** Exercises the Roadmap next-attempt stake contract against persisted challenges and attempts (#536). */
@SpringBootTest(properties = {
    "spring.kafka.listener.auto-startup=false",
    "app.outbox.publisher-enabled=false",
    "app.correction.expiration-enabled=false",
    "app.challenge.opening.enabled=false",
    "app.marketplace.copy.enabled=false",
    "app.practical-challenge.reconciliation.enabled=false",
    "app.theoretical-challenge.reconciliation.enabled=false"
})
@AutoConfigureMockMvc
@MockitoBean(types = {JwksRefreshJob.class, PracticalProvisioningWorker.class})
@Transactional
class NextAttemptStakesControllerTest {

    private static final String SCOPE = "engine-challenge.attempt.stakes.read";
    private static final UUID STUDENT = UUID.randomUUID();
    private static final UUID COURSE = UUID.randomUUID();
    private static final LocalDateTime CREATED_AT = LocalDateTime.of(2026, 10, 20, 10, 0);
    private static final int COHORT_CEILING = 3;

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ChallengeRepository challenges;
    @Autowired
    private ChallengeVersionRepository versions;
    @Autowired
    private AttemptRepository attempts;
    @MockitoBean
    private CourseParametersProvider parameters;
    @Value("${app.api.private-path}")
    private String privatePath;

    @BeforeEach
    void cohort() {
        when(parameters.forCourse(COURSE, TestOrganizations.TEST_ORGANIZATION))
                .thenReturn(ProgressParametersFixtures.cohort(COHORT_CEILING));
    }

    @Test
    void answersPerChallengeInRequestOrderWithNullForUnknownChallenges() throws Exception {
        UUID withinRetries = challenge(1);
        closedAttempt(withinRetries, 1, 1);
        UUID lastRetry = challenge(1);
        closedAttempt(lastRetry, 1, 1);
        UUID unknown = UUID.randomUUID();

        mockMvc.perform(serviceRequest("{\"challenges\":["
                        + "{\"challenge_id\":\"" + withinRetries + "\",\"allowed_retries\":2},"
                        + "{\"challenge_id\":\"" + unknown + "\",\"allowed_retries\":null},"
                        + "{\"challenge_id\":\"" + lastRetry + "\",\"allowed_retries\":null}]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.challenges.length()").value(3))
                .andExpect(jsonPath("$.data.challenges[0].challenge_id").value(withinRetries.toString()))
                .andExpect(jsonPath("$.data.challenges[0].life_at_stake").value(false))
                .andExpect(jsonPath("$.data.challenges[0].attempt_number").value(2))
                .andExpect(jsonPath("$.data.challenges[0].effective_retries").value(2))
                .andExpect(jsonPath("$.data.challenges[1].challenge_id").value(unknown.toString()))
                .andExpect(jsonPath("$.data.challenges[1].life_at_stake").isEmpty())
                .andExpect(jsonPath("$.data.challenges[1].attempt_number").isEmpty())
                .andExpect(jsonPath("$.data.challenges[1].effective_retries").isEmpty())
                .andExpect(jsonPath("$.data.challenges[2].life_at_stake").value(true))
                .andExpect(jsonPath("$.data.challenges[2].attempt_number").value(2))
                .andExpect(jsonPath("$.data.challenges[2].effective_retries").value(1));
    }

    @Test
    void foreignChallengeAnswersNull() throws Exception {
        UUID foreign = challenge(1);
        ChallengeEntity challenge = challenges.findById(foreign).orElseThrow();
        challenge.setOrganizationId(UUID.randomUUID());
        challenges.saveAndFlush(challenge);

        mockMvc.perform(serviceRequest("{\"challenges\":[{\"challenge_id\":\"" + foreign + "\"}]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.challenges[0].life_at_stake").isEmpty());
    }

    @Test
    void unavailableCoursesParametersFailTheRequest() throws Exception {
        when(parameters.forCourse(any(), any())).thenThrow(new CourseServiceUnavailableException());

        mockMvc.perform(serviceRequest("{\"challenges\":[{\"challenge_id\":\"" + UUID.randomUUID() + "\"}]}"))
                .andExpect(status().isServiceUnavailable());
    }

    @Test
    void missingCoursesParametersFailTheRequestAsUnavailable() throws Exception {
        when(parameters.forCourse(any(), any())).thenReturn(null);

        mockMvc.perform(serviceRequest("{\"challenges\":[{\"challenge_id\":\"" + UUID.randomUUID() + "\"}]}"))
                .andExpect(status().isServiceUnavailable());
    }

    @Test
    void rejectsUnauthenticatedAndUnauthorizedCallers() throws Exception {
        String payload = "{\"challenges\":[{\"challenge_id\":\"" + UUID.randomUUID() + "\"}]}";
        mockMvc.perform(post(url()).contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post(url()).header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.SERVICE_ID, "roadmap-service")
                        .header(IdentityHeaders.SERVICE_SCOPES, "engine-challenge.attempt.status.read")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                        .contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(url()).header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, UUID.randomUUID().toString())
                        .header(IdentityHeaders.USER_ROLES, "ADMIN")
                        .header(IdentityHeaders.SERVICE_SCOPES, SCOPE)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                        .contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isForbidden());
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"challenges\":null}", "{\"challenges\":[]}", "{\"challenges\":[null]}",
            "{\"challenges\":[{}]}", "{\"challenges\":[{\"challenge_id\":\"not-a-uuid\"}]}",
            "{\"challenges\":[{\"challenge_id\":\"00000000-0000-4000-8000-000000000001\",\"allowed_retries\":-1}]}"})
    void rejectsInvalidPayloads(String payload) throws Exception {
        mockMvc.perform(serviceRequest(payload)).andExpect(status().isBadRequest());
    }

    @Test
    void enforcesBatchLimit() throws Exception {
        String hundred = IntStream.range(0, 100)
                .mapToObj(i -> "{\"challenge_id\":\"" + UUID.randomUUID() + "\"}")
                .collect(Collectors.joining(","));
        mockMvc.perform(serviceRequest("{\"challenges\":[" + hundred + "]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.challenges.length()").value(100));
        mockMvc.perform(serviceRequest("{\"challenges\":[" + hundred
                        + ",{\"challenge_id\":\"" + UUID.randomUUID() + "\"}]}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void openApiDescribesTheBatchBoundsAndNullableResults() throws Exception {
        String body = mockMvc.perform(get("/v3/api-docs")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, UUID.randomUUID().toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        DocumentContext document = JsonPath.parse(body);
        String operation = "$.paths['" + privatePath
                + "/courses/{courseId}/students/{studentId}/next-attempt-stakes'].post";
        assertThat(document.<String>read(operation + ".operationId")).isEqualTo("getNextAttemptStakes");
        assertThat(document.<Integer>read(
                "$.components.schemas.NextAttemptStakesRequest.properties.challenges.maxItems")).isEqualTo(100);
        assertThat(document.<List<String>>read("$.components.schemas.NextAttemptStake.required"))
                .containsExactlyInAnyOrder("challenge_id", "life_at_stake", "attempt_number", "effective_retries");
        for (String field : List.of("life_at_stake", "attempt_number", "effective_retries")) {
            assertThat(document.<List<String>>read("$.components.schemas.NextAttemptStake.properties."
                    + field + ".type")).as(field).contains("null");
        }
    }

    private UUID challenge(int retries) {
        UUID challengeId = UUID.randomUUID();
        challenges.saveAndFlush(ChallengeEntity.builder().id(challengeId)
                .organizationId(TestOrganizations.TEST_ORGANIZATION).authorId(STUDENT)
                .type(ChallengeType.THEORETICAL).status(ChallengeStatus.PUBLISHED).currentVersion(1)
                .createdBy(STUDENT).createdAt(CREATED_AT).build());
        versions.saveAndFlush(ChallengeVersionEntity.builder().id(UUID.randomUUID())
                .challengeId(challengeId).versionNumber(1).title("Stakes")
                .difficulty(ChallengeDifficulty.MEDIUM).mandatory(true).retries(retries)
                .approvalThreshold(60).createdBy(STUDENT).createdAt(CREATED_AT).build());
        return challengeId;
    }

    private void closedAttempt(UUID challengeId, int number, int effectiveRetries) {
        attempts.saveAndFlush(AttemptEntity.builder().id(UUID.randomUUID())
                .organizationId(TestOrganizations.TEST_ORGANIZATION).studentId(STUDENT)
                .challengeId(challengeId).courseId(COURSE).category(ChallengeCategory.NORMAL)
                .attemptNumber(number).effectiveRetries(effectiveRetries)
                .status(AttemptStatus.FAILED).completedAt(CREATED_AT.plusMinutes(1))
                .createdBy(STUDENT).createdAt(CREATED_AT).build());
    }

    private MockHttpServletRequestBuilder serviceRequest(String payload) {
        return post(url()).header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                .header(IdentityHeaders.SERVICE_ID, "roadmap-service")
                .header(IdentityHeaders.SERVICE_SCOPES, SCOPE)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                .contentType(MediaType.APPLICATION_JSON).content(payload);
    }

    private String url() {
        return privatePath + "/courses/" + COURSE + "/students/" + STUDENT + "/next-attempt-stakes";
    }
}
