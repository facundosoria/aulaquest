package ar.edu.utn.frc.tup.p4.workspace.web;

import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.ServiceTokenClient;
import ar.edu.utn.frc.tup.p4.enginestub.StubEngineChallengeEntity;
import ar.edu.utn.frc.tup.p4.enginestub.StubEngineChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.enums.Difficulty;
import ar.edu.utn.frc.tup.p4.support.AttemptFixture;
import ar.edu.utn.frc.tup.p4.workspace.application.port.StudentIdentityProvider;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.AttemptProvisioningDispatcher;

import com.github.tomakehurst.wiremock.http.Fault;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Proves the real Courses adapter answers the attempt controller: a peer 409
 * reaches the port as "not configured", a 404 or disabled cohort as
 * "not configured", and an outage or transport failure as "provider
 * unavailable", so the preflight rejects the attempt before the identity
 * lookup and writes or dispatches nothing.
 */
@SpringBootTest(properties = {
        "app.git.course-source=courses",
        "app.git.default-provider=github",
        "app.git.github.base-template-repository=https://git.test/org/base-template",
        "app.git.github.base-template-commit-sha=aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
        "app.challenges.provisioning.sweeper-interval=PT1H",
        "app.attempts.provisioning.sweeper-interval=PT1H",
        "app.attempts.provisioning.sync-wait=PT3S",
        "app.assessment.pairing-pepper-ref=inline:test-pepper"
})
@AutoConfigureMockMvc
@SuppressWarnings("PMD.CommentSize")
class StudentGitCourseConfigPreflightIntegrationTest {

    private static final String ATTEMPTS = "/api/practical-challenge/attempts";
    private static final String STUDENT_ID = "b5d151f1-9f08-45fd-b067-3bb163021b10";
    private static final String ORGANIZATION_ID = "7e570000-0000-4000-8000-000000000001";

    @org.junit.jupiter.api.extension.RegisterExtension
    static WireMockExtension gateway = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort()).build();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ApplicationContext context;

    @Autowired
    private StubEngineChallengeJpaRepository engineChallenges;

    @MockitoBean
    private StudentIdentityProvider identities;

    @MockitoBean
    private ServiceTokenClient tokens;

    @MockitoBean
    private AttemptProvisioningDispatcher dispatcher;

    private AttemptEntity seeded;
    private String challengeId;
    private String cohortId;

    @DynamicPropertySource
    static void gatewayLocation(DynamicPropertyRegistry registry) {
        registry.add("app.gateway-url", gateway::baseUrl);
    }

    @BeforeEach
    void seedAnExistingAttemptAndAConflictingCourseConfiguration() {
        seeded = new AttemptFixture(context).createAttempt(STUDENT_ID);
        challengeId = seeded.getPracticalChallenge().getId();
        cohortId = seeded.getCourseCohortId();
        engineChallenges.save(StubEngineChallengeEntity.builder()
                .id(challengeId)
                .title("Add two numbers")
                .difficulty(Difficulty.BASIC)
                .build());
        when(tokens.tokenForGatewayPeer("course-service", "course.git-config.read",
                UUID.fromString(ORGANIZATION_ID))).thenReturn("opaque");
        gateway.stubFor(get(urlPathEqualTo("/api/course/course-cohorts/" + cohortId + "/git"))
                .withQueryParam("organization_id", equalTo(ORGANIZATION_ID))
                .willReturn(aResponse().withStatus(409)));
    }

    @Test
    void aRealCoursesConflictIsTheWorkspaceNotConfiguredProblemAndSkipsTheIdentity() throws Exception {
        String attemptId = UUID.randomUUID().toString();

        assertRejected(attemptId, "workspace-not-configured", "PRACTICAL_WORKSPACE_NOT_CONFIGURED");
        gateway.verify(getRequestedFor(urlPathEqualTo("/api/course/course-cohorts/" + cohortId + "/git"))
                .withQueryParam("organization_id", equalTo(ORGANIZATION_ID))
                .withHeader("Authorization", equalTo("Bearer opaque")));
    }

    @Test
    void aRealCoursesNotFoundIsTheWorkspaceNotConfiguredProblemAndSkipsTheIdentity() throws Exception {
        gateway.stubFor(get(urlPathEqualTo("/api/course/course-cohorts/" + cohortId + "/git"))
                .withQueryParam("organization_id", equalTo(ORGANIZATION_ID))
                .willReturn(aResponse().withStatus(404)));
        String attemptId = UUID.randomUUID().toString();

        assertRejected(attemptId, "workspace-not-configured", "PRACTICAL_WORKSPACE_NOT_CONFIGURED");
        gateway.verify(getRequestedFor(urlPathEqualTo("/api/course/course-cohorts/" + cohortId + "/git"))
                .withQueryParam("organization_id", equalTo(ORGANIZATION_ID))
                .withHeader("Authorization", equalTo("Bearer opaque")));
    }

    @Test
    void aDisabledCoursesConfigurationIsTheWorkspaceNotConfiguredProblemAndSkipsTheIdentity() throws Exception {
        gateway.stubFor(get(urlPathEqualTo("/api/course/course-cohorts/" + cohortId + "/git"))
                .withQueryParam("organization_id", equalTo(ORGANIZATION_ID))
                .willReturn(aResponse().withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"provider":"GITHUB","organization":"cohort-org","configured":true,
                                 "enabled":false,"api_base_url":"https://api.github.com"}
                                """)));
        String attemptId = UUID.randomUUID().toString();

        assertRejected(attemptId, "workspace-not-configured", "PRACTICAL_WORKSPACE_NOT_CONFIGURED");
        gateway.verify(getRequestedFor(urlPathEqualTo("/api/course/course-cohorts/" + cohortId + "/git"))
                .withQueryParam("organization_id", equalTo(ORGANIZATION_ID))
                .withHeader("Authorization", equalTo("Bearer opaque")));
    }

    @Test
    void aCoursesServerErrorIsTheProviderUnavailableProblemAndSkipsTheIdentity() throws Exception {
        gateway.stubFor(get(urlPathEqualTo("/api/course/course-cohorts/" + cohortId + "/git"))
                .withQueryParam("organization_id", equalTo(ORGANIZATION_ID))
                .willReturn(aResponse().withStatus(503)));
        String attemptId = UUID.randomUUID().toString();

        assertRejected(attemptId, "provider-unavailable", "SERVICE_UNAVAILABLE");
        gateway.verify(getRequestedFor(urlPathEqualTo("/api/course/course-cohorts/" + cohortId + "/git"))
                .withQueryParam("organization_id", equalTo(ORGANIZATION_ID))
                .withHeader("Authorization", equalTo("Bearer opaque")));
    }

    @Test
    void aCoursesTransportFailureIsTheProviderUnavailableProblemAndSkipsTheIdentity() throws Exception {
        gateway.stubFor(get(urlPathEqualTo("/api/course/course-cohorts/" + cohortId + "/git"))
                .withQueryParam("organization_id", equalTo(ORGANIZATION_ID))
                .willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)));
        String attemptId = UUID.randomUUID().toString();

        assertRejected(attemptId, "provider-unavailable", "SERVICE_UNAVAILABLE");
        gateway.verify(getRequestedFor(urlPathEqualTo("/api/course/course-cohorts/" + cohortId + "/git"))
                .withQueryParam("organization_id", equalTo(ORGANIZATION_ID))
                .withHeader("Authorization", equalTo("Bearer opaque")));
    }

    private void assertRejected(String attemptId, String type, String code) throws Exception {
        int attemptsBefore = attemptCount();

        mockMvc.perform(post(ATTEMPTS).headers(service())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(attemptId)))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/" + type))
                .andExpect(jsonPath("$.status").value(503))
                .andExpect(jsonPath("$.code").value(code))
                .andExpect(jsonPath("$.errors").isEmpty())
                .andExpect(jsonPath("$.instance").value(ATTEMPTS))
                .andExpect(jsonPath("$.timestamp").isNotEmpty());

        verifyNoInteractions(identities, dispatcher);
        assertThat(attemptCount()).isEqualTo(attemptsBefore);
        assertThat(jdbcTemplate.queryForObject(
                "select count(*) from attempts where attempt_id = ?", Integer.class, attemptId)).isZero();
        gateway.verify(getRequestedFor(urlPathEqualTo("/api/course/course-cohorts/" + cohortId + "/git"))
                .withQueryParam("organization_id", equalTo(ORGANIZATION_ID))
                .withHeader("Authorization", equalTo("Bearer opaque")));
    }

    private int attemptCount() {
        Integer count = jdbcTemplate.queryForObject("select count(*) from attempts", Integer.class);
        return count == null ? 0 : count;
    }

    private String body(String attemptId) {
        return "{\"attempt_id\":\"" + attemptId + "\",\"practical_challenge_id\":\"" + challengeId + "\","
                + "\"student_id\":\"" + STUDENT_ID + "\",\"course_cohort_id\":\"" + cohortId + "\"}";
    }

    private HttpHeaders service() {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "service");
        headers.add(IdentityHeaders.SERVICE_ID, "attempts-service");
        headers.add(IdentityHeaders.SERVICE_SCOPES, "MS,practical-challenge.attempt.write");
        headers.add(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        return headers;
    }
}
