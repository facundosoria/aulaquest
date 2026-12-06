package ar.edu.utn.frc.tup.p4.integration.local;

import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.support.ProvisionedChallenges;
import ar.edu.utn.frc.tup.p4.workspace.support.TemplateSyncRequests;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPairGenerator;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Cross-repository connected scenario, Practical phase.
 *
 * <p>It runs the real in-scope implementation: the gateway/Backoffice/Cursos
 * adapters, the global template provisioning job, the authoring sanitization,
 * the cohort attempt provisioning job with the split source/destination Git
 * tokens, the student save/submit path and the real Sandbox dispatch client.
 * The only fake is the HTTP platform edge in FakePlatformServer (a stateful
 * GitHub backed by real local git, the gateway, Backoffice, Cursos and a
 * Sandbox sink). The scenario writes a handoff so the Sandbox phase consumes
 * the exact persisted identities and the same fake GitHub state.</p>
 *
 * <p>Run it with {@code -Dlocal.fake.url} and {@code -Dlocal.handoff} as
 * run-local-integrated-scenario.sh does. It is not a real operational smoke.</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "app.challenges.provisioning.sweeper-interval=PT1H",
        "app.attempts.provisioning.sweeper-interval=PT1H",
        "app.attempts.provisioning.sync-wait=PT3S",
        "app.assessment.pairing-pepper-ref=inline:test-pepper"
})
@AutoConfigureMockMvc
class LocalGlobalTemplateCohortAttemptIT {

    private static final String GLOBAL_ORG = "global-templates-org";
    private static final String COHORT_ORG = "cohort-org-2026";
    private static final String COHORT_ID = "0d4680bb-8249-4c33-b468-307b55bd0031";
    private static final String CHALLENGES = "/api/practical-challenge/challenges";
    private static final String ATTEMPTS = "/api/practical-challenge/attempts";
    private static final String GRADING_CONFIG = """
            schemaVersion: 1
            profile: java21-junit
            suites:
              - id: basicos
                name: "Casos basicos"
                points: 100
                select: { classes: ["ej4.BasicTest"] }
                scoring: proportional
            """;
    private static final String PRIVATE_TEST = "tests/src/test/java/ar/edu/utn/hidden/SolutionTest.java";
    private static final String PUBLIC_SOLUTION = "src/main/java/ar/edu/utn/Main.java";

    private static final String FAKE = required("local.fake.url");
    private static final String HANDOFF = required("local.handoff");
    private static final String FIXTURE = required("local.fixture");
    private static final String PRODUCER_HEAD = required("local.producer.head");
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static final String BASE_TEMPLATE = GLOBAL_ORG + "/base-template";
    private static final String BASE_TEMPLATE_SHA = readBaseTemplateSha();
    private static final String PRIVATE_KEY_PEM = generatedPrivateKey();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @DynamicPropertySource
    static void platformProperties(final DynamicPropertyRegistry registry) {
        registry.add("app.gateway-url", () -> FAKE);
        registry.add("app.client-id", () -> "practical-challenge-service");
        registry.add("app.client-secret", () -> "local-secret");
        registry.add("app.git.course-source", () -> "courses");
        registry.add("app.git.properties-fixture-enabled", () -> "false");
        registry.add("app.git.github.app-id", () -> "123456");
        registry.add("app.git.github.private-key", () -> PRIVATE_KEY_PEM);
        registry.add("app.git.github.organization", () -> "");
        registry.add("app.git.github.base-url", () -> FAKE + "/api/github");
        registry.add("app.git.github.git-base-url", () -> FAKE + "/git");
        registry.add("app.git.github.base-template-repository", () -> BASE_TEMPLATE);
        registry.add("app.git.github.base-template-commit-sha", () -> BASE_TEMPLATE_SHA);
        registry.add("app.engine.sandbox.mode", () -> "kafka");
        registry.add("app.events.kafka.enabled", () -> "false");
        registry.add("spring.kafka.listener.auto-startup", () -> "false");
        registry.add("spring.kafka.bootstrap-servers", () -> "127.0.0.1:1");
    }

    @Test
    void globalTemplateBecomesAnImmutableSanitizedCohortAttemptAndDispatchesThePersistedIdentity() throws Exception {
        String professor = UUID.randomUUID().toString();
        String student = UUID.randomUUID().toString();
        String challengeId = UUID.randomUUID().toString();
        String attemptId = UUID.randomUUID().toString();

        createChallenge(professor, challengeId);
        ProvisionedChallenges.awaitReady(mockMvc, challengeId);

        Map<String, Object> challengeAfterProvisioning = challengeRow(challengeId);
        String templateRepository = fullName(text(challengeAfterProvisioning.get("repository_url")));
        assertThat(templateRepository).startsWith(GLOBAL_ORG + "/");
        assertThat(report().at("/backoffice_calls").size()).isGreaterThanOrEqualTo(1);

        syncTemplate(professor, challengeId, "first");
        Map<String, Object> certified = challengeRow(challengeId);
        String certifiedMain = text(certified.get("sanitized_template_commit_sha"));
        String certifiedTests = text(certified.get("tests_version_commit_sha"));
        assertThat(certifiedMain).matches("[0-9a-f]{40}");
        assertThat(certifiedTests).matches("[0-9a-f]{40}");
        assertThat(text(certified.get("version_commit_sha"))).isEqualTo(certifiedMain);
        JsonNode templateState = atRepo(report(), templateRepository);
        assertThat(paths(templateState.at("/main_paths"))).doesNotContain(PRIVATE_TEST, "tests/grading.yml");
        assertThat(paths(templateState.at("/tests_paths"))).contains(PRIVATE_TEST, "tests/grading.yml");

        createAttempt(attemptId, challengeId, student);
        awaitAttemptReady(attemptId);
        Map<String, Object> binding = bindingRow(attemptId);
        assertThat(text(binding.get("template_commit_sha"))).isEqualTo(certifiedMain);
        assertThat(text(binding.get("sanitized_template_commit_sha"))).isEqualTo(certifiedMain);

        Map<String, Object> attempt = attemptRow(attemptId);
        String studentRepository = fullName(text(attempt.get("repository_url")));
        assertThat(studentRepository).startsWith(COHORT_ORG + "/");
        assertThat(text(attempt.get("course_cohort_id"))).isEqualTo(COHORT_ID);
        JsonNode studentState = atRepo(report(), studentRepository);
        assertThat(paths(studentState.at("/main_paths"))).doesNotContain(PRIVATE_TEST, "tests/grading.yml");
        assertThat(text(studentState.at("/ref_trees/main"))).isEqualTo(text(templateState.at("/ref_trees/main")));

        // A later template revision must not move an already bound attempt.
        syncTemplate(professor, challengeId, "second");
        Map<String, Object> afterSecondSync = challengeRow(challengeId);
        String finalMain = text(afterSecondSync.get("version_commit_sha"));
        String finalTests = text(afterSecondSync.get("tests_version_commit_sha"));
        assertThat(finalMain).isNotEqualTo(certifiedMain);
        assertThat(text(afterSecondSync.get("sanitized_template_commit_sha"))).isEqualTo(finalMain);
        assertThat(text(bindingRow(attemptId).get("template_commit_sha"))).isEqualTo(certifiedMain);
        assertThat(text(atRepo(report(), studentRepository).at("/ref_trees/main")))
                .isEqualTo(text(templateState.at("/ref_trees/main")));

        save(attemptId, student);
        String submitted = submit(attemptId, student);

        JsonNode report = report();
        JsonNode dispatch = report.at("/dispatch");
        assertThat(dispatch.at("/attempt_id").asText()).isEqualTo(attemptId);
        assertThat(dispatch.at("/student_id").asText()).isEqualTo(student);
        assertThat(dispatch.at("/course_id").asText()).isEqualTo(COHORT_ID);
        assertThat(dispatch.at("/profile_id").asText()).isNotBlank();
        assertThat(dispatch.at("/source/repo").asText()).isEqualTo(studentRepository);
        assertThat(dispatch.at("/source/sha").asText()).isEqualTo(submitted);
        assertThat(dispatch.at("/tests/repo").asText()).isEqualTo(templateRepository);
        assertThat(dispatch.at("/tests/sha").asText()).isEqualTo(finalTests);
        assertThat(dispatch.at("/tests/path").asText()).isEqualTo("tests");

        writeHandoff(attemptId, student, templateRepository, studentRepository, certifiedMain,
                finalMain, finalTests, submitted, report);
    }

    // ------------------------------------------------------------------
    // flow helpers
    // ------------------------------------------------------------------

    private void createChallenge(final String professor, final String challengeId) throws Exception {
        mockMvc.perform(post(CHALLENGES).headers(user(professor, "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"challenge_id\":\"" + challengeId + "\",\"title\":\"Add two numbers\","
                                + "\"statement\":\"Read two numbers and print their sum.\","
                                + "\"difficulty\":\"BASIC\",\"type\":\"ALGORITHMS_WITH_AUTOMATIC_TESTS\","
                                + "\"language\":\"JAVA\",\"course_id\":\"course-1\"}"))
                .andExpect(status().isCreated());
    }

    private void syncTemplate(final String professor, final String challengeId, final String revision)
            throws Exception {
        String files = "["
                + "{\"path\":\"README.md\",\"content\":\"# Add two numbers " + revision + "\\n\"},"
                + "{\"path\":\"" + PUBLIC_SOLUTION + "\",\"content\":\"class Main {}\\n\"},"
                + "{\"path\":\"tests/grading.yml\",\"content\":" + JSON.writeValueAsString(GRADING_CONFIG) + "},"
                + "{\"path\":\"" + PRIVATE_TEST + "\",\"content\":\"class SolutionTest {}\\n\"}]";
        HttpHeaders headers = user(professor, "PROFESSOR");
        mockMvc.perform(post(CHALLENGES + "/" + challengeId + "/template/sync")
                        .headers(headers)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(TemplateSyncRequests.body(mockMvc, CHALLENGES, challengeId, headers, files)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.commit_sha").isNotEmpty());
    }

    private void createAttempt(final String attemptId, final String challengeId, final String student)
            throws Exception {
        mockMvc.perform(post(ATTEMPTS).headers(service("MS")).header("Prefer", "respond-async")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"attempt_id\":\"" + attemptId + "\",\"practical_challenge_id\":\""
                                + challengeId + "\",\"student_id\":\"" + student + "\","
                                + "\"course_cohort_id\":\"" + COHORT_ID + "\"}"))
                .andExpect(status().isCreated());
    }

    private void save(final String attemptId, final String student) throws Exception {
        mockMvc.perform(post(ATTEMPTS + "/" + attemptId + "/workspace/sync")
                        .headers(user(student, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"files\":[{\"path\":\"" + PUBLIC_SOLUTION
                                + "\",\"content\":\"class Main { int sum(int a, int b) { return a + b; } }\\n\"}]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.commit_sha").isNotEmpty());
    }

    private String submit(final String attemptId, final String student) throws Exception {
        return JSON.readTree(mockMvc.perform(post(ATTEMPTS + "/" + attemptId + "/submit")
                        .headers(user(student, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"files\":[{\"path\":\"" + PUBLIC_SOLUTION
                                + "\",\"content\":\"class Main { int sum(int a, int b) { return a + b; } }\\n\"}]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attempt_id").value(attemptId))
                .andReturn().getResponse().getContentAsString()).at("/commit_sha").asText();
    }

    private void awaitAttemptReady(final String attemptId) {
        await().atMost(Duration.ofSeconds(60)).pollInterval(Duration.ofMillis(100))
                .untilAsserted(() -> assertThat(text(attemptRow(attemptId).get("provisioning_status")))
                        .as("attempt %s never reached READY", attemptId)
                        .isEqualTo("READY"));
    }

    // ------------------------------------------------------------------
    // handoff and fake server
    // ------------------------------------------------------------------

    private void writeHandoff(final String attemptId, final String student, final String templateRepository,
            final String studentRepository, final String certifiedMain, final String finalMain,
            final String finalTests, final String submitted, final JsonNode report) throws Exception {
        JsonNode templateState = atRepo(report, templateRepository);
        JsonNode studentState = atRepo(report, studentRepository);
        List<String> studentFiles = paths(studentState.at("/main_paths"));
        List<String> templateMainFiles = paths(templateState.at("/main_paths"));
        List<String> templateTestsFiles = paths(templateState.at("/tests_paths"));
        List<String> privatePaths = templateTestsFiles.stream()
                .filter(path -> path.startsWith("tests/"))
                .toList();
        @SuppressWarnings("unchecked")
        Map<String, Object> dispatch = new LinkedHashMap<>(
                JSON.convertValue(report.at("/dispatch"), Map.class));
        dispatch.remove("idempotency_key");
        Map<String, Object> handoff = new LinkedHashMap<>();
        handoff.put("fake_base_url", FAKE);
        handoff.put("attempt_id", attemptId);
        handoff.put("student_id", student);
        handoff.put("cohort_id", COHORT_ID);
        handoff.put("profile_id", dispatch.get("profile_id"));
        handoff.put("source_repo", studentRepository);
        handoff.put("source_sha", submitted);
        handoff.put("tests_repo", templateRepository);
        handoff.put("tests_sha", finalTests);
        handoff.put("tests_path", "tests");
        handoff.put("sanitized_template_commit_sha", certifiedMain);
        handoff.put("template_version_commit_sha", finalMain);
        handoff.put("student_files", studentFiles);
        handoff.put("template_main_files", templateMainFiles);
        handoff.put("template_tests_files", templateTestsFiles);
        handoff.put("private_test_paths", privatePaths);
        handoff.put("dispatch", dispatch);
        Path target = Path.of(HANDOFF);
        Files.createDirectories(target.getParent());
        Files.writeString(target, JSON.writeValueAsString(handoff), StandardCharsets.UTF_8);
        assertThat(studentFiles).doesNotContainAnyElementsOf(privatePaths);
        assertThat(templateMainFiles).doesNotContainAnyElementsOf(privatePaths);

        writeDurableFixture(templateRepository, studentRepository, certifiedMain,
                finalTests, submitted, privatePaths);
    }

    /**
     * Produces the durable, self-contained handoff consumed by the Sandbox
     * phase. The tarballs are the actual bytes of the same run, only the
     * gateway and installation tokens are synthetic fixture values because the
     * Sandbox test owns its own local token server.
     */
    private void writeDurableFixture(final String templateRepository, final String studentRepository,
            final String certifiedMain,
            final String testsRef, final String submitted, final List<String> privatePaths) throws Exception {
        String serviceToken = gatewayToken();
        JsonNode sourceToken = installationToken(serviceToken, studentRepository);
        JsonNode testsToken = installationToken(serviceToken, templateRepository);
        JsonNode sourceTarball = fakeTarball(studentRepository, submitted);
        JsonNode testsTarball = fakeTarball(templateRepository, testsRef);
        List<String> sourcePaths = paths(sourceTarball.at("/entry_paths"));
        List<String> testsPaths = paths(testsTarball.at("/entry_paths"));
        assertThat(sourceTarball.at("/contains_private_tests").asBoolean()).isFalse();
        assertThat(testsTarball.at("/contains_private_tests").asBoolean()).isTrue();
        assertThat(sourcePaths).doesNotContainAnyElementsOf(privatePaths);
        assertThat(testsPaths).containsAll(privatePaths);

        Map<String, Object> sourceMaterial = new LinkedHashMap<>();
        sourceMaterial.put("tarball_base64", sourceTarball.at("/tarball_base64").asText());
        sourceMaterial.put("sha256", sourceTarball.at("/sha256").asText());
        sourceMaterial.put("entry_paths", sourcePaths);
        sourceMaterial.put("contains_private_tests", false);
        Map<String, Object> testsMaterial = new LinkedHashMap<>();
        testsMaterial.put("tarball_base64", testsTarball.at("/tarball_base64").asText());
        testsMaterial.put("sha256", testsTarball.at("/sha256").asText());
        testsMaterial.put("entry_paths", testsPaths);
        testsMaterial.put("contains_private_tests", true);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("status", "COMPLETED");
        result.put("compilation", map("status", "OK"));
        result.put("suites", List.of(map("id", "basicos", "status", "COMPLETED",
                "discovered", List.of(map("class_name", "ar.edu.utn.hidden.SolutionTest",
                        "method_name", "solutionAdds")))));
        result.put("tests", List.of(map("suite", "basicos", "class_name", "ar.edu.utn.hidden.SolutionTest",
                "method_name", "solutionAdds", "tags", List.of(), "status", "PASSED")));

        Map<String, Object> fixture = new LinkedHashMap<>();
        fixture.put("schema_version", 1);
        fixture.put("producer", map(
                "repository", "tpi-practical-challenge",
                "branch", "feature/practical-global-cohort-prod-smoke",
                "head", PRODUCER_HEAD,
                "test", "ar.edu.utn.frc.tup.p4.integration.local.LocalGlobalTemplateCohortAttemptIT"));
        fixture.put("cohort", map(
                "cohort_id", COHORT_ID,
                "organization", COHORT_ORG,
                "installation_id", 202,
                "source_repository", studentRepository,
                "source_ref", submitted));
        fixture.put("global", map(
                "organization", GLOBAL_ORG,
                "installation_id", 201,
                "template_repository", templateRepository,
                "template_ref", certifiedMain,
                "tests_repository", templateRepository,
                "tests_ref", testsRef));
        fixture.put("materials", map("source", sourceMaterial, "tests", testsMaterial));
        fixture.put("gateway", map(
                "client_id", "sandbox-service",
                "client_secret", "local-secret",
                "audience", "practical-challenge-service",
                "scope", "practical-challenge.workspace.read-token",
                "access_token", serviceToken,
                "expires_in", 3600));
        fixture.put("installation_tokens", List.of(
                map("repository", studentRepository, "installation_id", 202,
                        "token", sourceToken.at("/token").asText(),
                        "expires_at", "2035-01-01T00:00:00Z"),
                map("repository", templateRepository, "installation_id", 201,
                        "token", testsToken.at("/token").asText(),
                        "expires_at", "2035-01-01T00:00:00Z")));
        assertThat(sourceToken.at("/token").asText()).isNotEqualTo(testsToken.at("/token").asText());
        fixture.put("evaluation", map(
                "status", "COMPLETED",
                "source_sha256", sourceTarball.at("/sha256").asText(),
                "tests_sha256", testsTarball.at("/sha256").asText(),
                "score_earned", 100,
                "score_max", 100,
                "result", result));

        String encoded = JSON.writeValueAsString(fixture);
        Path target = Path.of(FIXTURE);
        Files.createDirectories(target.getParent());
        Files.writeString(target, encoded, StandardCharsets.UTF_8);
        Files.writeString(Path.of(HANDOFF), encoded, StandardCharsets.UTF_8);
        Path nested = target.toAbsolutePath().normalize().getParent()
                .resolve("local-integration/handoff/global-template-cohort-handoff.json");
        if (!nested.equals(target.toAbsolutePath().normalize())) {
            Files.createDirectories(nested.getParent());
            Files.writeString(nested, encoded, StandardCharsets.UTF_8);
        }
    }

    private static String gatewayToken() {
        try {
            String body = JSON.writeValueAsString(map(
                    "client_id", "sandbox-service",
                    "client_secret", "local-secret",
                    "grant_type", "client_credentials",
                    "scope", "practical-challenge.workspace.read-token",
                    "audience", "practical-challenge-service"));
            HttpResponse<String> response = HTTP.send(HttpRequest.newBuilder()
                    .uri(URI.create(FAKE + "/api/users/public/auth/token"))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body)).build(),
                    HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).as("fake gateway token").isEqualTo(200);
            return JSON.readTree(response.body()).at("/access_token").asText();
        } catch (Exception failure) {
            throw new IllegalStateException("Cannot obtain the fake gateway service token", failure);
        }
    }

    private static JsonNode installationToken(final String serviceToken, final String repository) {
        try {
            String body = JSON.writeValueAsString(map("repository", repository));
            HttpResponse<String> response = HTTP.send(HttpRequest.newBuilder()
                    .uri(URI.create(FAKE + "/api/practical-challenge/workspace/github/installation-tokens"))
                    .header("Authorization", "Bearer " + serviceToken)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body)).build(),
                    HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).as("fake installation token for %s", repository).isEqualTo(200);
            return JSON.readTree(response.body());
        } catch (Exception failure) {
            throw new IllegalStateException("Cannot obtain the fake installation token for " + repository, failure);
        }
    }

    private static JsonNode fakeTarball(final String repository, final String sha) {
        try {
            String uri = FAKE + "/__admin/tarball?repo="
                    + java.net.URLEncoder.encode(repository, StandardCharsets.UTF_8) + "&sha=" + sha;
            HttpResponse<String> response = HTTP.send(HttpRequest.newBuilder()
                    .uri(URI.create(uri)).GET().build(), HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).as("fake tarball of %s", repository).isEqualTo(200);
            return JSON.readTree(response.body());
        } catch (Exception failure) {
            throw new IllegalStateException("Cannot read the fake tarball of " + repository, failure);
        }
    }

    private static Map<String, Object> map(final Object... values) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (int index = 0; index + 1 < values.length; index += 2) {
            result.put(String.valueOf(values[index]), values[index + 1]);
        }
        return result;
    }

    private JsonNode report() {
        try {
            HttpResponse<String> response = HTTP.send(HttpRequest.newBuilder()
                    .uri(URI.create(FAKE + "/__admin/report")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).as("fake platform report").isEqualTo(200);
            return JSON.readTree(response.body());
        } catch (Exception failure) {
            throw new IllegalStateException("Cannot read the fake platform report", failure);
        }
    }

    private static String readBaseTemplateSha() {
        JsonNode report;
        try {
            HttpResponse<String> response = HTTP.send(HttpRequest.newBuilder()
                    .uri(URI.create(FAKE + "/__admin/report")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            report = JSON.readTree(response.body());
        } catch (Exception failure) {
            throw new IllegalStateException("The fake platform is not running at " + FAKE, failure);
        }
        String sha = atRepo(report, BASE_TEMPLATE).at("/refs/main").asText();
        if (sha == null || !sha.matches("[0-9a-f]{40}")) {
            throw new IllegalStateException("The fake platform did not seed " + BASE_TEMPLATE);
        }
        return sha;
    }

    private static String generatedPrivateKey() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            byte[] encoded = generator.generateKeyPair().getPrivate().getEncoded();
            return "-----BEGIN PRIVATE KEY-----\n"
                    + Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.UTF_8)).encodeToString(encoded)
                    + "\n-----END PRIVATE KEY-----";
        } catch (Exception failure) {
            throw new IllegalStateException("Cannot generate the local test GitHub App key", failure);
        }
    }

    // ------------------------------------------------------------------
    // rows and headers
    // ------------------------------------------------------------------

    private Map<String, Object> challengeRow(final String challengeId) {
        return jdbc.queryForMap("select repository_url, version_commit_sha, tests_version_commit_sha, "
                + "sanitized_template_commit_sha from practical_challenges where practical_challenge_id = ?",
                challengeId);
    }

    private Map<String, Object> attemptRow(final String attemptId) {
        return jdbc.queryForMap("select repository_url, course_cohort_id, provisioning_status "
                + "from attempts where attempt_id = ?", attemptId);
    }

    private Map<String, Object> bindingRow(final String attemptId) {
        return jdbc.queryForMap("select template_commit_sha, sanitized_template_commit_sha, tree_sha "
                + "from attempt_template_bindings where attempt_id = ?", attemptId);
    }

    private static JsonNode atRepo(final JsonNode report, final String repository) {
        String pointer = repository.replace("~", "~0").replace("/", "~1");
        return report.at("/repos/" + pointer);
    }

    private static List<String> paths(final JsonNode array) {
        List<String> result = new ArrayList<>();
        array.forEach(node -> result.add(node.asText()));
        return result;
    }

    private static String fullName(final String repositoryUrl) {
        return URI.create(repositoryUrl).getPath().substring(1);
    }

    private static String text(final Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private static String required(final String property) {
        String value = System.getProperty(property);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Missing -D" + property + " (run run-local-integrated-scenario.sh)");
        }
        return value;
    }

    private static HttpHeaders user(final String userId, final String roles) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, userId);
        headers.add(IdentityHeaders.USER_ROLES, roles);
        return headers;
    }

    private static HttpHeaders service(final String scopes) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "service");
        headers.add(IdentityHeaders.SERVICE_ID, "practical-challenge-service");
        headers.add(IdentityHeaders.SERVICE_SCOPES, scopes);
        return headers;
    }
}
