package ar.edu.utn.frc.tup.p4.workspace.web;

import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.enginestub.StubEngineChallengeEntity;
import ar.edu.utn.frc.tup.p4.enginestub.StubEngineChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.enums.Difficulty;
import ar.edu.utn.frc.tup.p4.support.AttemptFixture;
import ar.edu.utn.frc.tup.p4.workspace.application.port.CourseGitConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.application.port.StudentIdentityProvider;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.StudentIdentity;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.StudentIdentityUnavailableException;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.AttemptProvisioningDispatcher;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end check of the attempt preflight through the real security chain,
 * the real services, H2 and the real exception advice: a student without the
 * course provider Git account, a Users dependency outage and a missing course
 * Git configuration are answered as problem+json, write no attempt and dispatch
 * no provisioning, while an existing attempt still replays untouched.
 */
@SpringBootTest(properties = {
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
class StudentGitPreflightIntegrationTest {

    private static final String ATTEMPTS = "/api/practical-challenge/attempts";
    private static final String STUDENT_ID = "b5d151f1-9f08-45fd-b067-3bb163021b10";
    private static final UUID ORGANIZATION_ID = UUID.fromString("7e570000-0000-4000-8000-000000000001");
    private static final String STUDENT_GIT_NOT_CONFIGURED_TYPE =
            "https://tpi.utn.frc/errors/student-git-not-configured";
    private static final String IDENTITY_UNAVAILABLE_TYPE =
            "https://tpi.utn.frc/errors/identity-unavailable";
    private static final String WORKSPACE_NOT_CONFIGURED_TYPE =
            "https://tpi.utn.frc/errors/workspace-not-configured";
    private static final String STUDENT_GIT_NOT_CONFIGURED_DETAIL =
            "The student has no Git account configured for the course provider";
    private static final String IDENTITY_UNAVAILABLE_DETAIL = "The student identity could not be resolved";
    private static final GitCourseConfig COURSE_CONFIG =
            new GitCourseConfig(GitProviderType.GITHUB, "org", "https://api.github.com");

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
    private CourseGitConfigPort courseGitConfigs;

    @MockitoBean
    private AttemptProvisioningDispatcher dispatcher;

    private AttemptEntity seeded;
    private String challengeId;
    private String cohortId;

    @BeforeEach
    void seedAnExistingAttemptAndTheCourseProvider() {
        seeded = new AttemptFixture(context).createAttempt(STUDENT_ID);
        challengeId = seeded.getPracticalChallenge().getId();
        cohortId = seeded.getCourseCohortId();
        engineChallenges.save(StubEngineChallengeEntity.builder()
                .id(challengeId)
                .title("Add two numbers")
                .difficulty(Difficulty.BASIC)
                .build());
        when(courseGitConfigs.findByCohortId(any())).thenReturn(Optional.of(COURSE_CONFIG));
        when(courseGitConfigs.findByCohortId(any(), any())).thenReturn(Optional.of(COURSE_CONFIG));
        when(courseGitConfigs.findByCourseId(any())).thenReturn(Optional.of(COURSE_CONFIG));
        when(identities.studentIdentityFor(STUDENT_ID, ORGANIZATION_ID))
                .thenReturn(new StudentIdentity("12345678", "student-login", "student@example.edu", "42"));
    }

    @Test
    void aStudentWithoutTheGitAccountIsUnprocessableAndWritesNothing() throws Exception {
        when(identities.studentIdentityFor(STUDENT_ID, ORGANIZATION_ID))
                .thenReturn(new StudentIdentity("12345678", null, "student@example.edu", "42"));
        int attemptsBefore = attemptCount();
        String attemptId = UUID.randomUUID().toString();

        expectStudentGitNotConfigured(start(attemptId, null));

        assertNothingWritten(attemptId, attemptsBefore);
    }

    @Test
    void aStudentWithoutTheGitEmailIsUnprocessableAndWritesNothing() throws Exception {
        when(identities.studentIdentityFor(STUDENT_ID, ORGANIZATION_ID))
                .thenReturn(new StudentIdentity("12345678", "student-login", null, "42"));
        int attemptsBefore = attemptCount();
        String attemptId = UUID.randomUUID().toString();

        expectStudentGitNotConfigured(start(attemptId, null));

        assertNothingWritten(attemptId, attemptsBefore);
    }

    @Test
    void respondAsyncDoesNotHideTheSameStudentGitRejection() throws Exception {
        when(identities.studentIdentityFor(STUDENT_ID, ORGANIZATION_ID))
                .thenReturn(new StudentIdentity("12345678", null, null, null));
        int attemptsBefore = attemptCount();
        String attemptId = UUID.randomUUID().toString();

        expectStudentGitNotConfigured(start(attemptId, "respond-async"))
                .andExpect(header().doesNotExist("Preference-Applied"));

        assertNothingWritten(attemptId, attemptsBefore);
    }

    @Test
    void aUsersOutageIsAServiceUnavailableDependencyFailureAndWritesNothing() throws Exception {
        when(identities.studentIdentityFor(STUDENT_ID, ORGANIZATION_ID))
                .thenThrow(new StudentIdentityUnavailableException("The Users student identity is unavailable"));
        int attemptsBefore = attemptCount();
        String attemptId = UUID.randomUUID().toString();

        start(attemptId, null)
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value(IDENTITY_UNAVAILABLE_TYPE))
                .andExpect(jsonPath("$.title").value("Service Unavailable"))
                .andExpect(jsonPath("$.status").value(503))
                .andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"))
                .andExpect(jsonPath("$.params.dependency").value("identity"))
                .andExpect(jsonPath("$.errors").isEmpty())
                .andExpect(jsonPath("$.detail").value(IDENTITY_UNAVAILABLE_DETAIL))
                .andExpect(jsonPath("$.message").value(IDENTITY_UNAVAILABLE_DETAIL))
                .andExpect(jsonPath("$.instance").value(ATTEMPTS))
                .andExpect(jsonPath("$.timestamp").isNotEmpty());

        assertNothingWritten(attemptId, attemptsBefore);
    }

    @Test
    void aMissingCourseGitConfigurationKeepsItsOwnProblemAndSkipsTheIdentity() throws Exception {
        when(courseGitConfigs.findByCohortId(any())).thenReturn(Optional.empty());
        when(courseGitConfigs.findByCohortId(any(), any())).thenReturn(Optional.empty());
        when(courseGitConfigs.findByCourseId(any())).thenReturn(Optional.empty());
        int attemptsBefore = attemptCount();
        String attemptId = UUID.randomUUID().toString();

        start(attemptId, null)
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value(WORKSPACE_NOT_CONFIGURED_TYPE))
                .andExpect(jsonPath("$.status").value(503))
                .andExpect(jsonPath("$.code").value("PRACTICAL_WORKSPACE_NOT_CONFIGURED"))
                .andExpect(jsonPath("$.errors").isEmpty())
                .andExpect(jsonPath("$.instance").value(ATTEMPTS))
                .andExpect(jsonPath("$.timestamp").isNotEmpty());

        verifyNoInteractions(identities);
        assertNothingWritten(attemptId, attemptsBefore);
    }

    @Test
    void whenTheCourseAndTheStudentBothMissGitTheCourseProblemWins() throws Exception {
        when(courseGitConfigs.findByCohortId(any())).thenReturn(Optional.empty());
        when(courseGitConfigs.findByCohortId(any(), any())).thenReturn(Optional.empty());
        when(courseGitConfigs.findByCourseId(any())).thenReturn(Optional.empty());
        when(identities.studentIdentityFor(STUDENT_ID, ORGANIZATION_ID))
                .thenReturn(new StudentIdentity("12345678", null, null, null));
        int attemptsBefore = attemptCount();
        String attemptId = UUID.randomUUID().toString();

        start(attemptId, null)
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.type").value(WORKSPACE_NOT_CONFIGURED_TYPE))
                .andExpect(jsonPath("$.code").value("PRACTICAL_WORKSPACE_NOT_CONFIGURED"));

        verifyNoInteractions(identities);
        assertNothingWritten(attemptId, attemptsBefore);
    }

    @Test
    void aReplayOfAnExistingAttemptNeverRevalidatesTheIdentity() throws Exception {
        // The Engine knows the Motor id of the attempt's challenge, which the fixture keeps apart from the row id.
        if (!seeded.motorChallengeId().equals(challengeId)) {
            engineChallenges.save(StubEngineChallengeEntity.builder()
                    .id(seeded.motorChallengeId())
                    .title("Add two numbers")
                    .difficulty(Difficulty.BASIC)
                    .build());
        }
        when(identities.studentIdentityFor(STUDENT_ID, ORGANIZATION_ID))
                .thenThrow(new StudentIdentityUnavailableException("The Users student identity is unavailable"));
        int attemptsBefore = attemptCount();

        mockMvc.perform(post(ATTEMPTS).headers(service())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(seeded.getId())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(seeded.getId()));

        verifyNoInteractions(identities, dispatcher);
        assertThat(attemptCount()).isEqualTo(attemptsBefore);
    }

    @Test
    void anotherRejectionAfterARejectedPreflightStillLeavesNoAttempt() throws Exception {
        when(identities.studentIdentityFor(STUDENT_ID, ORGANIZATION_ID))
                .thenReturn(new StudentIdentity("12345678", null, "student@example.edu", "42"));
        int attemptsBefore = attemptCount();
        String attemptId = UUID.randomUUID().toString();

        expectStudentGitNotConfigured(start(attemptId, null));
        expectStudentGitNotConfigured(start(attemptId, "respond-async"));

        assertNothingWritten(attemptId, attemptsBefore);
    }

    private ResultActions start(String attemptId, String prefer) throws Exception {
        MockHttpServletRequestBuilder request = post(ATTEMPTS).headers(service())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(attemptId));
        if (prefer != null) {
            request.header("Prefer", prefer);
        }
        return mockMvc.perform(request);
    }

    private ResultActions expectStudentGitNotConfigured(ResultActions actions) throws Exception {
        return actions
                .andExpect(status().isUnprocessableEntity())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value(STUDENT_GIT_NOT_CONFIGURED_TYPE))
                .andExpect(jsonPath("$.title").value("Unprocessable Entity"))
                .andExpect(jsonPath("$.status").value(422))
                .andExpect(jsonPath("$.code").value("PRACTICAL_STUDENT_GIT_NOT_CONFIGURED"))
                .andExpect(jsonPath("$.params.provider").value("github"))
                .andExpect(jsonPath("$.errors").isEmpty())
                .andExpect(jsonPath("$.detail").value(STUDENT_GIT_NOT_CONFIGURED_DETAIL))
                .andExpect(jsonPath("$.message").value(STUDENT_GIT_NOT_CONFIGURED_DETAIL))
                .andExpect(jsonPath("$.instance").value(ATTEMPTS))
                .andExpect(jsonPath("$.timestamp").isNotEmpty());
    }

    private void assertNothingWritten(String attemptId, int attemptsBefore) {
        assertThat(attemptCount()).isEqualTo(attemptsBefore);
        assertThat(jdbcTemplate.queryForObject(
                "select count(*) from attempts where attempt_id = ?", Integer.class, attemptId)).isZero();
        verifyNoInteractions(dispatcher);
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
        headers.add(IdentityHeaders.ORGANIZATION_ID, ORGANIZATION_ID.toString());
        return headers;
    }
}
