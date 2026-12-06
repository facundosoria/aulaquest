package ar.edu.utn.frc.tup.p4.workspace.web;

import ar.edu.utn.frc.tup.p4.support.ProvisionedChallenges;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.GitProviderFactory;
import ar.edu.utn.frc.tup.p4.workspace.support.InMemoryGitProviderAdapter;
import ar.edu.utn.frc.tup.p4.workspace.support.TestGitProviderConfiguration;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end repro of the template provisioning rule: the student repository
 * must be generated from the template the professor authored for the
 * challenge, not from the base scaffolding of the challenge type. It runs the
 * real security chain, the real services, the real persistence and the
 * in-memory provider, so it covers the whole path from the professor template
 * sync to the student projection.
 */
@SpringBootTest(properties = {
        "app.git.default-provider=local",
        "app.git.github.base-template-repository=https://git.test/org/base-template",
        "app.git.github.base-template-commit-sha=aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
})
@AutoConfigureMockMvc
@Import(TestGitProviderConfiguration.class)
class AttemptTemplateProvisioningIntegrationTest {

    private static final String CHALLENGES = "/api/practical-challenge/challenges";

    private static final String ATTEMPTS = "/api/practical-challenge/attempts";

    private static final String MARKER_PATH = "src/main/java/ar/edu/utn/Marker.java";

    private static final String MARKER_CONTENT = "class Marker {}";

    private static final String STUDENT_ID = "b5d151f1-9f08-45fd-b067-3bb163021b10";

    private static final String COURSE_ID = "course-1";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AttemptJpaRepository attemptRepository;

    @Autowired
    private ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository challengeRepository;

    @Autowired
    private GitProviderFactory gitProviderFactory;

    @Test
    void theStudentRepositoryIsGeneratedFromTheTemplateAuthoredByTheProfessor() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createChallengeAs(professor);

        mockMvc.perform(syncTemplate(challengeId, user(professor, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.commit_sha").value(matchesPattern("[0-9a-f]{40}")));

        InMemoryGitProviderAdapter provider = (InMemoryGitProviderAdapter)
                gitProviderFactory.getProvider(GitProviderType.LOCAL);
        String templateUrl = challengeRepository.findById(challengeId).orElseThrow().getRepositoryUrl();
        assertThat(provider.getFiles(null, templateUrl, "main", true))
                .extracting(file -> file.path())
                .doesNotContain("tests/grading.yml", "tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java",
                        "tests/src/test/java/ar/edu/utn/hidden/HiddenTestHelper.java");
        assertThat(provider.getFiles(null, templateUrl, "tests", true))
                .extracting(file -> file.path())
                .contains("tests/grading.yml", "tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java",
                        "tests/src/test/java/ar/edu/utn/hidden/HiddenTestHelper.java");

        String attemptId = UUID.randomUUID().toString();
        mockMvc.perform(post(ATTEMPTS)
                        .headers(service("MS,practical-challenge.attempt.write"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(attemptBody(attemptId, challengeId)))
                .andExpect(status().isCreated());

        mockMvc.perform(get(ATTEMPTS + "/" + attemptId + "/workspace/files")
                        .headers(user(STUDENT_ID, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(MARKER_PATH)))
                .andExpect(content().string(containsString(MARKER_CONTENT)));
    }

    @Test
    void separateAttemptsForOneStudentGetIsolatedRepositoriesOnMain() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createChallengeAs(professor);
        mockMvc.perform(syncTemplate(challengeId, user(professor, "PROFESSOR"))).andExpect(status().isOk());
        InMemoryGitProviderAdapter provider = (InMemoryGitProviderAdapter)
                gitProviderFactory.getProvider(GitProviderType.LOCAL);
        int before = provider.repositoryCount();
        String firstAttempt = UUID.randomUUID().toString();
        String secondAttempt = UUID.randomUUID().toString();
        for (String attemptId : java.util.List.of(firstAttempt, secondAttempt)) {
            mockMvc.perform(post(ATTEMPTS).headers(service("MS,practical-challenge.attempt.write"))
                    .contentType(MediaType.APPLICATION_JSON).content(attemptBody(attemptId, challengeId)))
                    .andExpect(status().isCreated());
        }
        var first = attemptRepository.findById(firstAttempt).orElseThrow();
        var second = attemptRepository.findById(secondAttempt).orElseThrow();
        assertThat(first.getRepositoryUrl()).isNotEqualTo(second.getRepositoryUrl());
        assertThat(first.getStudentLegajo()).isNotBlank();
        assertThat(second.getStudentLegajo()).isEqualTo(first.getStudentLegajo());
        assertThat(provider.repositoryCount()).isGreaterThanOrEqualTo(before + 2);
        assertThat(provider.branchCount(first.getRepositoryName())).isEqualTo(1);
    }

    @Test
    void attemptCreationPersistsIdentitySnapshotAndUsesIsolatedRepository() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createChallengeAs(professor);
        mockMvc.perform(syncTemplate(challengeId, user(professor, "PROFESSOR")))
                .andExpect(status().isOk());
        InMemoryGitProviderAdapter provider = (InMemoryGitProviderAdapter)
                gitProviderFactory.getProvider(GitProviderType.LOCAL);
        int before = provider.repositoryCount();
        String attemptId = UUID.randomUUID().toString();
        String body = attemptBody(attemptId, challengeId);
        mockMvc.perform(post(ATTEMPTS).headers(service("MS,practical-challenge.attempt.write"))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated());
        assertThat(attemptRepository.findById(attemptId).orElseThrow().getStudentLegajo()).isNotBlank();
        assertThat(provider.repositoryCount()).isGreaterThanOrEqualTo(before + 1);
    }

    @Test
    void preparingTheSameAttemptTwiceDoesNotCreateASecondRepository() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createChallengeAs(professor);
        mockMvc.perform(syncTemplate(challengeId, user(professor, "PROFESSOR")))
                .andExpect(status().isOk());

        String attemptId = UUID.randomUUID().toString();
        String attemptRequest = attemptBody(attemptId, challengeId);
        mockMvc.perform(post(ATTEMPTS)
                        .headers(service("MS,practical-challenge.attempt.write"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(attemptRequest))
                .andExpect(status().isCreated());
        String repositoryUrl = attemptRepository.findById(attemptId).orElseThrow().getRepositoryUrl();

        // Replaying the same attempt request answers the existing attempt and must reuse the repository the first
        // preparation produced instead of generating a second one: the attempt
        // row is the persistent reference, so its repository URL cannot move.
        mockMvc.perform(post(ATTEMPTS)
                        .headers(service("MS,practical-challenge.attempt.write"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(attemptRequest))
                .andExpect(status().isCreated());

        assertThat(attemptRepository.findById(attemptId).orElseThrow().getRepositoryUrl())
                .isEqualTo(repositoryUrl);

        InMemoryGitProviderAdapter provider = (InMemoryGitProviderAdapter)
                gitProviderFactory.getProvider(GitProviderType.LOCAL);
        var persistedAttempt = attemptRepository.findById(attemptId).orElseThrow();
        String repositoryName = persistedAttempt.getRepositoryName();
        assertThat(provider.repositoryCount(repositoryName)).isEqualTo(1);
        assertThat(provider.branchCount(repositoryName)).isEqualTo(1);
        assertThat(provider.repositoryUrl(repositoryName)).isEqualTo(repositoryUrl);
    }

    @Test
    void aTemplateSyncMovesTheChallengeVersionCommitSha() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createChallengeAs(professor);

        mockMvc.perform(get(CHALLENGES + "/" + challengeId).headers(user(professor, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version_commit_sha").value("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"));

        mockMvc.perform(syncTemplate(challengeId, user(professor, "PROFESSOR")))
                .andExpect(status().isOk());

        mockMvc.perform(get(CHALLENGES + "/" + challengeId).headers(user(professor, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version_commit_sha").value(matchesPattern("[0-9a-f]{40}")));
    }

    private MockHttpServletRequestBuilder syncTemplate(String challengeId, HttpHeaders headers) throws Exception {
        String files = "["
                + "{\"path\":\"README.md\",\"content\":\"# Challenge\"},"
                + "{\"path\":\"pom.xml\",\"content\":\"<project/>\"},"
                + "{\"path\":\"src/main/java/ar/edu/utn/Main.java\",\"content\":\"package ar.edu.utn; class Main {}\"},"
                + "{\"path\":\"" + MARKER_PATH + "\",\"content\":\"" + MARKER_CONTENT + "\"},"
                + "{\"path\":\"tests/grading.yml\",\"content\":\"profile: java21-junit\\n# fixture only; no Sandbox settings asserted\"},"
                + "{\"path\":\"tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java\",\"content\":\"class HiddenTest {}\"},"
                + "{\"path\":\"tests/src/test/java/ar/edu/utn/hidden/HiddenTestHelper.java\",\"content\":\"class HiddenTestHelper {}\"}]";
        return post(CHALLENGES + "/" + challengeId + "/template/sync")
                .headers(headers)
                .contentType(MediaType.APPLICATION_JSON)
                .content(ar.edu.utn.frc.tup.p4.workspace.support.TemplateSyncRequests.body(
                        mockMvc, CHALLENGES, challengeId, headers, files));
    }

    private String createChallengeAs(String professorId) throws Exception {
        String challengeId = UUID.randomUUID().toString();
        mockMvc.perform(post(CHALLENGES)
                        .headers(user(professorId, "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                .content("{\"challenge_id\":\"" + challengeId + "\",\"title\":\"Add two numbers\","
                        + "\"statement\":\"Read two numbers and print their sum.\","
                        + "\"difficulty\":\"BASIC\",\"type\":\"ALGORITHMS_WITH_AUTOMATIC_TESTS\","
                        + "\"language\":\"JAVA\",\"course_id\":\"" + COURSE_ID + "\"}"))
                .andExpect(status().isCreated());
        ProvisionedChallenges.awaitReady(mockMvc, challengeId);
        return challengeId;
    }

    private String attemptBody(String attemptId, String challengeId) {
        return "{\"attempt_id\":\"" + attemptId + "\",\"practical_challenge_id\":\"" + challengeId
                + "\",\"student_id\":\"" + STUDENT_ID + "\","
                + "\"course_cohort_id\":\"0d4680bb-8249-4c33-b468-307b55bd0031\"}";
    }

    private HttpHeaders user(String userId, String roles) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, userId);
        headers.add(IdentityHeaders.USER_ROLES, roles);
        headers.add(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        return headers;
    }

    private HttpHeaders service(String scopes) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "service");
        headers.add(IdentityHeaders.SERVICE_ID, "attempts-service");
        headers.add(IdentityHeaders.SERVICE_SCOPES, scopes);
        headers.add(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        return headers;
    }
}
