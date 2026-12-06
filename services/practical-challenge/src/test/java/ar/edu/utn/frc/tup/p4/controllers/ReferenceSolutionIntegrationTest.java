package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.ProvisionedChallenges;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.dtos.PracticalChallengeRequest;
import ar.edu.utn.frc.tup.p4.dtos.ReferenceSolutionRequest;
import ar.edu.utn.frc.tup.p4.dtos.ReferenceSolutionResponse;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.Difficulty;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.exceptions.ReferenceSolutionException;
import ar.edu.utn.frc.tup.p4.repositories.ReferenceSolutionJpaRepository;
import ar.edu.utn.frc.tup.p4.services.ReferenceSolutionService;
import ar.edu.utn.frc.tup.p4.support.TestRequestIdentity;
import ar.edu.utn.frc.tup.p4.workspace.support.TestGitProviderConfiguration;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Real HTTP security and durable private authoring, with unique fixtures per scenario. */
@SpringBootTest(properties = {"app.git.default-provider=local",
        "app.git.github.base-template-repository=https://git.test/org/base-template",
        "app.git.github.base-template-commit-sha=aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"})
@AutoConfigureMockMvc
@Import(TestGitProviderConfiguration.class)
class ReferenceSolutionIntegrationTest {
    private static final String BASE = "/api/practical-challenge/challenges";
    private static final String PRIVATE_TEXT = "private-reference-marker: return left + right;\n";
    private static final ObjectMapper JSON = new ObjectMapper().findAndRegisterModules();
    @Autowired private MockMvc mvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private ReferenceSolutionService service;
    @MockitoSpyBean private ReferenceSolutionJpaRepository revisions;

    private TestRequestIdentity requestIdentity;

    @BeforeEach
    void bindsOrganizationForDirectServiceCalls() {
        requestIdentity = TestRequestIdentity.inheritableService(
                UUID.fromString("7e570000-0000-4000-8000-000000000001"));
    }

    @AfterEach
    void clearsOrganizationForDirectServiceCalls() {
        requestIdentity.close();
    }

    @ParameterizedTest
    @EnumSource(value = ChallengeType.class, names = {"ALGORITHMS_WITH_AUTOMATIC_TESTS", "BUG_HUNTING", "CODE_COMPLETION"})
    void authoringIsOptionalAndAvailableForEveryModality(ChallengeType modality) throws Exception {
        String teacher = UUID.randomUUID().toString();
        String challenge = createChallenge(teacher, modality);
        ReferenceSolutionResponse unconfigured = service.get(challenge, teacher);
        assertThat(unconfigured.state()).isEqualTo("UNCONFIGURED");
        assertThat(service.confirm(challenge, teacher, request(unconfigured, PRIVATE_TEXT)).state()).isEqualTo("READY");
    }

    @Test
    void confirmsImmutableRevisionsAndDoesNotPublishThePrivateContent() throws Exception {
        String teacher = UUID.randomUUID().toString();
        String challenge = createChallenge(teacher);
        ReferenceSolutionResponse empty = service.get(challenge, teacher);
        assertThat(empty.state()).isEqualTo("UNCONFIGURED");
        assertThat(empty.revision()).isNull();
        ReferenceSolutionRequest firstRequest = request(empty, PRIVATE_TEXT);
        String result = mvc.perform(post(path(challenge) + "/revisions").headers(user(teacher, "PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(firstRequest)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        assertThat(JSON.readTree(result).path("revision").path("content").asText()).isEqualTo(PRIVATE_TEXT);
        ReferenceSolutionResponse first = service.get(challenge, teacher);
        ReferenceSolutionResponse second = service.confirm(challenge, teacher, request(first, "different reference"));
        assertThat(second.revision().revisionNumber()).isEqualTo(2);
        assertThat(revisions.findById(first.revision().revisionId()).orElseThrow().getContent()).isEqualTo(PRIVATE_TEXT);
        assertThat(second.revision().createdBy()).isEqualTo(teacher);
        assertThat(first.revision().contentHash()).hasSize(64);
        String publicResult = mvc.perform(get(BASE + "/" + challenge).headers(user("10000000-0000-4000-8000-000000000003", "STUDENT")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(publicResult).doesNotContain(PRIVATE_TEXT, "reference_solution", "content_hash", "revision_id");
        assertThat(mvc.perform(get(path(challenge)).headers(user(teacher, "PROFESSOR")))
                .andExpect(status().isOk()).andReturn().getResponse().getHeader("Cache-Control")).isEqualTo("no-store");
    }

    @Test
    void restrictsReadAndWriteToTheCreatorExceptForAdmins() throws Exception {
        String teacher = UUID.randomUUID().toString();
        String challenge = createChallenge(teacher);
        String body = JSON.writeValueAsString(request(service.get(challenge, teacher), PRIVATE_TEXT));
        for (var headers : java.util.List.of(user(teacher, "STUDENT"), serviceHeaders())) {
            mvc.perform(get(path(challenge)).headers(headers)).andExpect(status().isForbidden());
            mvc.perform(post(path(challenge) + "/revisions").headers(headers)
                    .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
        }
        String admin = "30000000-0000-4000-8000-000000000001";
        mvc.perform(get(path(challenge)).headers(user(admin, "ADMIN"))).andExpect(status().isOk());
        mvc.perform(post(path(challenge) + "/revisions").headers(user(admin, "ADMIN"))
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isCreated());
        // A professor without a teaching role in a cohortless challenge is not its creator: the challenge is hidden.
        mvc.perform(get(path(challenge)).headers(user("30000000-0000-4000-8000-000000000009", "PROFESSOR"))).andExpect(status().isNotFound());
        mvc.perform(post(path(challenge) + "/revisions").headers(user("30000000-0000-4000-8000-000000000009", "PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isNotFound());
        mvc.perform(get(path(challenge))).andExpect(status().isUnauthorized());
        mvc.perform(post(path(challenge) + "/revisions").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        mvc.perform(get(path(UUID.randomUUID().toString())).headers(user(teacher, "PROFESSOR")))
                .andExpect(status().isNotFound());
        // Only the ADMIN write above is accepted; the refused attempts save nothing.
        assertThat(count(challenge)).isOne();
        jdbc.update("update practical_challenges set user_creator_id = null where practical_challenge_id = ?", challenge);
        mvc.perform(get(path(challenge)).headers(user(teacher, "PROFESSOR"))).andExpect(status().isNotFound());
    }

    @Test
    void rejectsStaleRevisionAndChallengeVersionsWithoutSaving() throws Exception {
        String teacher = UUID.randomUUID().toString();
        String challenge = createChallenge(teacher);
        ReferenceSolutionRequest old = request(service.get(challenge, teacher), PRIVATE_TEXT);
        service.confirm(challenge, teacher, old);
        assertRejected(challenge, teacher, old, 409);
        ReferenceSolutionResponse current = service.get(challenge, teacher);
        assertRejected(challenge, teacher, new ReferenceSolutionRequest(PRIVATE_TEXT, UUID.randomUUID(),
                current.templateCommitSha(), current.statementHash()), 409);
        jdbc.update("update practical_challenges set statement = ? where practical_challenge_id = ?", "changed", challenge);
        assertRejected(challenge, teacher, request(current, PRIVATE_TEXT), 409);
        ReferenceSolutionResponse changed = service.get(challenge, teacher);
        assertThat(changed.state()).isEqualTo("REQUIRES_REVIEW");
        jdbc.update("update practical_challenges set version_commit_sha = ? where practical_challenge_id = ?", "new-sha", challenge);
        assertRejected(challenge, teacher, request(changed, PRIVATE_TEXT), 409);
        ReferenceSolutionResponse reviewed = service.confirm(challenge, teacher,
                request(service.get(challenge, teacher), PRIVATE_TEXT));
        assertThat(reviewed.state()).isEqualTo("READY");
        assertThat(count(challenge)).isEqualTo(2);
    }

    @Test
    void boundsExactUtf8ContentAndDoesNotEchoRejectedInput() throws Exception {
        String teacher = UUID.randomUUID().toString();
        String challenge = createChallenge(teacher);
        ReferenceSolutionResponse snapshot = service.get(challenge, teacher);
        for (String content : new String[]{null, " \n", "x".repeat(65537), "é".repeat(32769), "invalid\0text"}) {
            assertRejected(challenge, teacher, request(snapshot, content), 400);
        }
        assertThatThrownBy(() -> service.confirm(challenge, teacher, request(snapshot, "\uD800")))
                .isInstanceOf(ReferenceSolutionException.class);
        assertThat(count(challenge)).isZero();
        String text = "é".repeat(32768);
        assertThat(service.confirm(challenge, teacher, request(snapshot, text)).revision().content()).isEqualTo(text);
    }

    @Test
    void malformedJsonAndStorageFailuresReturnSafeProblems() throws Exception {
        String teacher = UUID.randomUUID().toString();
        String challenge = createChallenge(teacher);
        String invalid = JSON.writeValueAsString(java.util.Map.of("content", PRIVATE_TEXT,
                "base_revision_id", "not-a-uuid"));
        String failure = mvc.perform(post(path(challenge) + "/revisions").headers(user(teacher, "PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON).content(invalid)).andExpect(status().isBadRequest())
                .andReturn().getResponse().getContentAsString();
        assertThat(failure).doesNotContain("private-reference-marker", "not-a-uuid");
        doThrow(new DataAccessResourceFailureException(PRIVATE_TEXT))
                .when(revisions).findFirstByChallengeIdOrderByRevisionNumberDesc(challenge);
        String unavailable = mvc.perform(get(path(challenge)).headers(user(teacher, "PROFESSOR")))
                .andExpect(status().isServiceUnavailable()).andReturn().getResponse().getContentAsString();
        assertThat(unavailable).doesNotContain("private-reference-marker");
    }

    @Test
    void concurrentConfirmationsWithTheSameBaseCannotOverwriteEachOther() throws Exception {
        String teacher = UUID.randomUUID().toString();
        String challenge = createChallenge(teacher);
        ReferenceSolutionRequest base = request(service.get(challenge, teacher), PRIVATE_TEXT);
        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> confirmAfter(start, challenge, teacher, base));
            var second = executor.submit(() -> confirmAfter(start, challenge, teacher, base));
            start.countDown();
            assertThat(java.util.List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(HttpStatus.CREATED, HttpStatus.CONFLICT);
        }
        assertThat(count(challenge)).isEqualTo(1);
    }

    @Test
    void wireKeysAreSnakeCaseAndDiagnosticsDoNotContainContent() throws Exception {
        String teacher = UUID.randomUUID().toString();
        String challenge = createChallenge(teacher);
        ReferenceSolutionRequest input = request(service.get(challenge, teacher), PRIVATE_TEXT);
        ReferenceSolutionResponse output = service.confirm(challenge, teacher, input);
        assertSnakeCase(JSON.valueToTree(input));
        assertSnakeCase(JSON.valueToTree(output));
        assertThat(input.toString()).doesNotContain(PRIVATE_TEXT);
        assertThat(output.toString()).doesNotContain(PRIVATE_TEXT);
        assertThat(output.revision().toString()).doesNotContain(PRIVATE_TEXT);
        assertThat(revisions.findById(output.revision().revisionId()).orElseThrow().toString()).doesNotContain(PRIVATE_TEXT);
        assertThat(ar.edu.utn.frc.tup.p4.entities.ReferenceSolutionEntity.builder().content(PRIVATE_TEXT).toString())
                .doesNotContain(PRIVATE_TEXT);
    }

    private HttpStatus confirmAfter(CountDownLatch start, String challenge, String teacher,
            ReferenceSolutionRequest request) throws InterruptedException {
        assertThat(start.await(5, TimeUnit.SECONDS)).isTrue();
        try {
            service.confirm(challenge, teacher, request);
            return HttpStatus.CREATED;
        } catch (ReferenceSolutionException conflict) {
            return conflict.getStatus();
        }
    }

    private void assertSnakeCase(JsonNode node) {
        node.fieldNames().forEachRemaining(name -> {
            assertThat(name).matches("[a-z][a-z0-9_]*");
            if (node.get(name).isObject()) {
                assertSnakeCase(node.get(name));
            }
        });
    }

    private void assertRejected(String challenge, String teacher, ReferenceSolutionRequest request, int code) throws Exception {
        String body = mvc.perform(post(path(challenge) + "/revisions").headers(user(teacher, "PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(request)))
                .andExpect(status().is(code)).andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("private-reference-marker");
    }

    private ReferenceSolutionRequest request(ReferenceSolutionResponse snapshot, String content) {
        return new ReferenceSolutionRequest(content, snapshot.revision() == null ? null : snapshot.revision().revisionId(),
                snapshot.templateCommitSha(), snapshot.statementHash());
    }

    protected String createChallenge(String teacher) throws Exception {
        return createChallenge(teacher, ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS);
    }

    protected String createChallenge(String teacher, ChallengeType modality) throws Exception {
        String id = UUID.randomUUID().toString();
        PracticalChallengeRequest request = new PracticalChallengeRequest(id, "Add numbers", "Print the sum",
                Difficulty.BASIC, modality, ProgrammingLanguage.JAVA, "course-1");
        mvc.perform(post(BASE).headers(user(teacher, "PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(request))).andExpect(status().isCreated());
        ProvisionedChallenges.awaitReady(mvc, id);
        return id;
    }

    private int count(String challenge) {
        return jdbc.queryForObject("select count(*) from reference_solution_revisions where challenge_id = ?",
                Integer.class, challenge);
    }

    private String path(String challenge) {
        return BASE + "/" + challenge + "/reference-solution";
    }

    private org.springframework.http.HttpHeaders user(String id, String roles) {
        var headers = new org.springframework.http.HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, id);
        headers.add(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        headers.add(IdentityHeaders.USER_ROLES, roles);
        return headers;
    }

    private org.springframework.http.HttpHeaders serviceHeaders() {
        var headers = new org.springframework.http.HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "service");
        headers.add(IdentityHeaders.SERVICE_ID, "engine-service");
        headers.add(IdentityHeaders.SERVICE_SCOPES, "MS");
        return headers;
    }
}
