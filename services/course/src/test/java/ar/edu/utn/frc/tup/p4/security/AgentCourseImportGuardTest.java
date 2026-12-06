package ar.edu.utn.frc.tup.p4.security;

import ar.edu.utn.frc.tup.p4.repositories.CourseCohortProfessorRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseSectionRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/** Agent rules on the canonical course import: validated raw, before the asynchronous worker. */
class AgentCourseImportGuardTest {

    private static final String BASE = "/api/course";
    private static final UUID ACTOR = UUID.randomUUID();
    private static final UUID IMPORT = UUID.randomUUID();

    private final ObjectMapper mapper = new ObjectMapper();
    private final FilterChain chain = mock(FilterChain.class);
    private final AgentRequestGuardFilter filter = new AgentRequestGuardFilter(mapper,
            mock(CourseSectionRepository.class), mock(CourseCohortRepository.class),
            mock(CourseCohortProfessorRepository.class), BASE);

    @AfterEach
    void clearAgentContext() {
        AgentContext.clear();
    }

    /** A canonical document that satisfies every agent rule, with explicit hidden flags. */
    private ObjectNode valid() throws Exception {
        return (ObjectNode) mapper.readTree("""
                {"import_id":"%s","payload":{"format":"tpi.course-create/v1","schema_version":1,
                 "subject":{"id":"%s"},
                 "cohort":{"display_name":"C","start_date":"2026-03-01","end_date":"2026-07-01",
                           "visibility":"PRIVATE","ai_enabled":false,"professors":[],"professor_ids":[]},
                 "units":[{"ref":"u1","name":"U","is_visible":false,"sections":[
                   {"ref":"s1","name":"S","is_visible":false,
                    "materials":[{"ref":"m1","type":"LINK","title":"L","url":"https://example.org/a"},
                                 {"ref":"m2","type":"VIDEO_EXTERNAL","title":"V","url":"https://example.org/v"}],
                    "quizzes":[{"ref":"q1","title":"Q","is_visible":false,"questions":[]}]}]}]}}
                """.formatted(UUID.randomUUID(), UUID.randomUUID()));
    }

    private MockHttpServletRequest request(String method, String path, String body, boolean agent) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, BASE + path);
        request.addHeader(IdentityHeaders.USER_ID, ACTOR.toString());
        if (agent) {
            AgentContext.set("claude-code");
        }
        if (body != null) {
            request.setContentType("application/json");
            request.setContent(body.getBytes(StandardCharsets.UTF_8));
        }
        return request;
    }

    private MockHttpServletResponse run(MockHttpServletRequest request) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, chain);
        return response;
    }

    private List<String> postAndCollectCodes(ObjectNode body) throws Exception {
        MockHttpServletResponse response = run(request("POST", "/course-imports", body.toString(), true));
        assertEquals(400, response.getStatus());
        verify(chain, never()).doFilter(any(), any());
        List<String> codes = new ArrayList<>();
        mapper.readTree(response.getContentAsString()).get("errors")
                .forEach(e -> codes.add(e.get("field").asText() + ":" + e.get("code").asText()));
        return codes;
    }

    private void assertRejected(Consumer<ObjectNode> mutation, String expected) throws Exception {
        ObjectNode body = valid();
        mutation.accept(body);
        assertTrue(postAndCollectCodes(body).contains(expected), expected);
    }

    private static ObjectNode payload(ObjectNode body) {
        return (ObjectNode) body.get("payload");
    }

    private static ObjectNode unit(ObjectNode body) {
        return (ObjectNode) payload(body).get("units").get(0);
    }

    private static ObjectNode section(ObjectNode body) {
        return (ObjectNode) unit(body).get("sections").get(0);
    }

    private JsonNode forwarded() throws Exception {
        ArgumentCaptor<ServletRequest> captor = ArgumentCaptor.forClass(ServletRequest.class);
        verify(chain).doFilter(captor.capture(), any());
        return mapper.readTree(captor.getValue().getInputStream().readAllBytes());
    }

    // ---- allowed path ----

    @Test
    void acceptsAValidDocumentAndForwardsIt() throws Exception {
        ObjectNode body = valid();

        MockHttpServletRequest dryRun = request("POST", "/course-imports", body.toString(), true);
        dryRun.setParameter("dryRun", "true");
        MockHttpServletResponse response = run(dryRun);

        assertEquals(200, response.getStatus());
        assertEquals(body, forwarded());
    }

    // Omitted unit and section visibility is no longer written as hidden: the worker hides them anyway.
    // Quizzes keep the hidden default, and the cohort stays PRIVATE.
    @Test
    void omittedUnitAndSectionVisibilityIsLeftToTheDocumentAndQuizzesStayHidden() throws Exception {
        ObjectNode body = valid();
        unit(body).remove("is_visible");
        section(body).remove("is_visible");
        ((ObjectNode) section(body).get("quizzes").get(0)).remove("is_visible");
        ((ObjectNode) payload(body).get("cohort")).remove("visibility");

        run(request("POST", "/course-imports", body.toString(), true));

        JsonNode sent = forwarded().get("payload");
        assertFalse(sent.get("units").get(0).has("is_visible"));
        assertFalse(sent.get("units").get(0).get("sections").get(0).has("is_visible"));
        assertFalse(sent.get("units").get(0).get("sections").get(0).get("quizzes").get(0)
                .get("is_visible").asBoolean(true));
        assertEquals("PRIVATE", sent.get("cohort").get("visibility").asText());
    }

    // Spring's String converter reads exactly Content-Length bytes: a rewritten (longer) body that still
    // announced the client's length was truncated and answered "The body is not valid JSON".
    @Test
    void theRewrittenBodyIsForwardedWithItsOwnLength() throws Exception {
        ObjectNode body = valid();
        ((ObjectNode) payload(body).get("cohort")).remove("visibility");
        unit(body).remove("is_visible");
        byte[] sent = body.toString().getBytes(StandardCharsets.UTF_8);
        MockHttpServletRequest request = request("POST", "/course-imports", body.toString(), true);
        request.addHeader("Content-Length", String.valueOf(sent.length));

        run(request);

        ArgumentCaptor<ServletRequest> captor = ArgumentCaptor.forClass(ServletRequest.class);
        verify(chain).doFilter(captor.capture(), any());
        HttpServletRequest forwarded = (HttpServletRequest) captor.getValue();
        byte[] replayed = forwarded.getInputStream().readAllBytes();
        assertTrue(replayed.length > sent.length);
        assertEquals(replayed.length, forwarded.getContentLength());
        assertEquals(replayed.length, forwarded.getContentLengthLong());
        assertEquals(String.valueOf(replayed.length), forwarded.getHeader("content-length"));
        assertEquals(String.valueOf(replayed.length), forwarded.getHeaders("Content-Length").nextElement());
        assertEquals(replayed.length, forwarded.getIntHeader("Content-Length"));
        byte[] bounded = forwarded.getInputStream().readNBytes(forwarded.getContentLength());
        assertEquals(payload(body).get("subject"), mapper.readTree(bounded).get("payload").get("subject"));
    }

    @Test
    void acceptsEmptyChallengesAndEmptyPendingFiles() throws Exception {
        ObjectNode body = valid();
        unit(body).putArray("challenges");
        section(body).putArray("pending_files");

        assertEquals(200, run(request("POST", "/course-imports", body.toString(), true)).getStatus());
    }

    @ParameterizedTest
    @CsvSource({"GET,/course-imports", "GET,/course-imports/11111111-1111-1111-1111-111111111101"})
    void letsTheImportReadsThrough(String method, String path) throws Exception {
        assertEquals(200, run(request(method, path, null, true)).getStatus());
        verify(chain).doFilter(any(), any());
    }

    // ---- rejections ----

    @Test
    void rejectsCreatingTheSubject() throws Exception {
        assertRejected(b -> payload(b).putObject("subject").putObject("create").put("name", "N"),
                "payload.subject.create:agent.import_subject_must_exist");
    }

    @Test
    void rejectsGithubRepoMaterials() throws Exception {
        assertRejected(b -> ((ObjectNode) section(b).get("materials").get(0))
                .put("type", "GITHUB_REPO").put("url", "https://github.com/o/r"),
                "payload.units[0].sections[0].materials[0].type:agent.content_type_not_allowed");
    }

    @Test
    void rejectsPlainHttpMaterials() throws Exception {
        assertRejected(b -> ((ObjectNode) section(b).get("materials").get(0)).put("url", "http://example.org"),
                "payload.units[0].sections[0].materials[0].url:agent.url_must_be_https");
    }

    @Test
    void acceptsAValidDocumentWithATheoreticalAndAPracticalChallenge() throws Exception {
        ObjectNode body = valid();
        ArrayNode challenges = unit(body).putArray("challenges");
        challenges.add(theoretical());
        challenges.add(practical());

        assertEquals(200, run(request("POST", "/course-imports", body.toString(), true)).getStatus());
        assertEquals(body, forwarded());
    }

    @Test
    void rejectsAChallengeTypeOutsideTheAllowList() throws Exception {
        assertRejected(b -> unit(b).putArray("challenges").add(theoretical().put("type", "OPEN")),
                "payload.units[0].challenges[0].type:agent.challenge_type_not_allowed");
    }

    @Test
    void rejectsAPracticalChallengeWithoutItsTemplate() throws Exception {
        assertRejected(b -> {
            ObjectNode challenge = practical();
            challenge.remove("template");
            unit(b).putArray("challenges").add(challenge);
        }, "payload.units[0].challenges[0].template:agent.practical_template_required");
    }

    @Test
    void rejectsAPracticalTypeOtherThanTheTemplateOne() throws Exception {
        assertRejected(b -> unit(b).putArray("challenges").add(practical().put("practical_type", "SQL_QUERY")),
                "payload.units[0].challenges[0].practical_type:agent.practical_type_not_allowed");
    }

    @Test
    void rejectsATemplateOnATheoreticalChallenge() throws Exception {
        assertRejected(b -> {
            ObjectNode challenge = theoretical();
            challenge.putObject("template");
            unit(b).putArray("challenges").add(challenge);
        }, "payload.units[0].challenges[0].template:agent.template_not_allowed");
    }

    /** Sends a template file under {@code group} with this path and expects the allow-list to refuse it. */
    private void assertTemplatePathRejected(String group, String path) throws Exception {
        assertRejected(b -> replaceTemplateFile(b, group, path),
                "payload.units[0].challenges[0].template." + group + "[0].path:agent.template_path_not_allowed");
    }

    /** Sends a template file under {@code group} with this path and expects the allow-list to accept it. */
    private void assertTemplatePathAccepted(String group, String path) throws Exception {
        ObjectNode body = valid();
        replaceTemplateFile(body, group, path);
        MockHttpServletResponse response = run(request("POST", "/course-imports", body.toString(), true));
        assertFalse(response.getContentAsString().contains("agent.template_path_not_allowed"), path);
    }

    private void replaceTemplateFile(ObjectNode body, String group, String path) {
        ArrayNode files = (ArrayNode) template(body).get(group);
        files.removeAll();
        files.addObject().put("path", path).put("content", "class A {}");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "./.github/workflows/ci.yml", ".github/workflows/ci.yml", "./tests/grading.yml", "tests//grading.yml",
            "tests/./grading.yml", "tests/grading.yml", ".mvn/extensions.xml", ".mvn/wrapper/maven-wrapper.properties",
            "Jenkinsfile", ".gitlab-ci.yml", "buildSrc/build.gradle.kts", "scripts/run.sh", "pom.xml",
            "src/main/java/../../pom.xml", "/src/main/java/A.java", "src\\main\\java\\A.java", "src/main/java/a.txt",
            "src/main/java/A.java/", "src/main/java//A.java", "src/main/java/./A.java", "src/main/java/.hidden/A.java",
            "src/main/java/A B.java", "C:/src/main/java/A.java", "src/main/java/A.java."})
    void rejectsStarterPathsOutsideItsAllowList(String path) throws Exception {
        assertTemplatePathRejected("starter_files", path);
    }

    @Test
    void rejectsAHiddenTestUnderTheVisibleRoot() throws Exception {
        assertTemplatePathRejected("hidden_tests", "src/test/java/ar/edu/utn/hidden/HiddenTest.java");
    }

    @Test
    void rejectsAStarterFileUnderTheTestRoot() throws Exception {
        assertTemplatePathRejected("starter_files", "src/test/java/ar/edu/utn/Main.java");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "tests/src/test/java/../Hidden.java", "tests/src/test/java/ar/./HiddenTest.java",
            "tests/src/test/java/ar//HiddenTest.java", "tests/src/test/java/ar/.HiddenTest.java",
            "tests/src/test/java/ar/HiddenTest.java/", "tests/src/test/java/ar\\HiddenTest.java",
            "tests/src/test/java/ar/HiddenTest.txt", "tests/grading.yml"})
    void rejectsHiddenPathsOutsideItsAllowList(String path) throws Exception {
        assertTemplatePathRejected("hidden_tests", path);
    }

    @ParameterizedTest
    @ValueSource(strings = {"src/main/java/ar/edu/utn/Palindromes.java", "src/main/java/Palindromes.java"})
    void acceptsStarterPathsInsideItsAllowList(String path) throws Exception {
        assertTemplatePathAccepted("starter_files", path);
    }

    @Test
    void acceptsVisibleAndHiddenPathsInTheirOwnRoots() throws Exception {
        assertTemplatePathAccepted("visible_tests", "src/test/java/ar/edu/utn/visible/PalindromesTest.java");
        assertTemplatePathAccepted("hidden_tests", "tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java");
    }

    @ParameterizedTest
    @ValueSource(strings = {"access_token", "password", "githubToken", "client_secret", "api_key"})
    void rejectsCredentialKeysAnywhereInTheDocument(String key) throws Exception {
        assertRejected(b -> ((ObjectNode) payload(b).get("cohort")).put(key, "x"),
                "payload.cohort." + key + ":agent.credential_field_not_allowed");
    }

    @ParameterizedTest
    @ValueSource(strings = {"max_tokens", "tokenizer_hint", "description"})
    void acceptsKeysThatOnlyContainTokenAsPartOfAWord(String key) throws Exception {
        ObjectNode body = valid();
        ((ObjectNode) payload(body).get("cohort")).put(key, "x");
        MockHttpServletResponse response = run(request("POST", "/course-imports", body.toString(), true));
        assertFalse(response.getContentAsString().contains("agent.credential_field_not_allowed"), key);
    }

    @Test
    void rejectsAVisibilityFlagThatIsNotABoolean() throws Exception {
        assertRejected(b -> unit(b).put("is_visible", "yes"),
                "payload.units[0].is_visible:agent.visibility_must_be_boolean");
        assertRejected(b -> section(b).put("is_visible", 1),
                "payload.units[0].sections[0].is_visible:agent.visibility_must_be_boolean");
    }

    @Test
    void anAgentErrorCarriesNoDocument() throws Exception {
        ObjectNode body = valid();
        unit(body).putArray("challenges").add(theoretical().put("type", "OPEN"));

        MockHttpServletResponse response = run(request("POST", "/course-imports", body.toString(), true));

        assertEquals(400, response.getStatus());
        JsonNode problem = mapper.readTree(response.getContentAsString());
        assertTrue(problem.has("payload"));
        assertTrue(problem.get("payload").isNull());
    }

    private ObjectNode theoretical() {
        return json("""
                {"ref":"d1","type":"THEORETICAL","title":"Quiz","difficulty":"BASIC","retries":2,
                 "approval_threshold":60,"questions":[{"ref":"q1","type":"MULTIPLE_CHOICE","statement":"Bean?",
                 "options":[{"text":"@Service","correct":true},{"text":"@Entity","correct":false}]}]}
                """);
    }

    private ObjectNode practical() {
        return json("""
                {"ref":"d2","type":"PRACTICAL","title":"Tasks","difficulty":"BASIC","retries":0,
                 "approval_threshold":60,"statement":"Build a CRUD","language":"JAVA",
                 "practical_type":"ALGORITHMS_WITH_AUTOMATIC_TESTS",
                 "template":{"starter_files":[{"path":"src/main/java/ar/edu/utn/Main.java",
                   "content":"package ar.edu.utn;class Main {}"}],"visible_tests":[],
                   "hidden_tests":[{"path":"tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java",
                   "content":"package ar.edu.utn.hidden;class HiddenTest { @Test void t() {} }"}]}}
                """);
    }

    private ObjectNode json(String raw) {
        try {
            return (ObjectNode) mapper.readTree(raw);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** Adds a practical challenge to the first unit and returns its template, to be edited in place. */
    private ObjectNode template(ObjectNode body) {
        ObjectNode challenge = practical();
        unit(body).putArray("challenges").add(challenge);
        return (ObjectNode) challenge.get("template");
    }

    @Test
    void rejectsProfessorsByEmailAndById() throws Exception {
        assertRejected(b -> ((ObjectNode) payload(b).get("cohort")).putArray("professors").add("a@b.c"),
                "payload.cohort.professors:agent.field_not_allowed");
        assertRejected(b -> ((ObjectNode) payload(b).get("cohort")).putArray("professor_ids").add(ACTOR.toString()),
                "payload.cohort.professor_ids:agent.field_not_allowed");
    }

    @ParameterizedTest
    @ValueSource(strings = {"true", "\"false\""})
    void rejectsAiEnabledOtherThanFalse(String value) throws Exception {
        assertRejected(b -> ((ObjectNode) payload(b).get("cohort")).set("ai_enabled", jsonOf(value)),
                "payload.cohort.ai_enabled:agent.field_not_allowed");
    }

    private JsonNode jsonOf(String raw) {
        try {
            return mapper.readTree(raw);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void rejectsGitOrganization() throws Exception {
        assertRejected(b -> ((ObjectNode) payload(b).get("cohort")).put("git_organization", "acme"),
                "payload.cohort.git_organization:agent.field_not_allowed");
    }

    @ParameterizedTest
    @ValueSource(strings = {"PUBLIC", "private"})
    void rejectsVisibilityOtherThanPrivate(String value) throws Exception {
        assertRejected(b -> ((ObjectNode) payload(b).get("cohort")).put("visibility", value),
                "payload.cohort.visibility:agent.field_not_allowed");
    }

    @Test
    void rejectsPendingFiles() throws Exception {
        assertRejected(b -> section(b).putArray("pending_files").addObject().put("name", "f.pdf"),
                "payload.units[0].sections[0].pending_files:agent.field_not_allowed");
    }

    // Units and sections may ask to be visible: that is the agent's intent, applied later by the frontend.
    @Test
    void acceptsVisibilityIntentOnUnitsAndSections() throws Exception {
        ObjectNode body = valid();
        unit(body).put("is_visible", true);
        section(body).put("is_visible", true);

        assertEquals(200, run(request("POST", "/course-imports", body.toString(), true)).getStatus());
        assertTrue(forwarded().get("payload").get("units").get(0).get("is_visible").asBoolean());
    }

    @ParameterizedTest
    @ValueSource(strings = {"true", "\"false\"", "1"})
    void rejectsVisibleQuizzes(String value) throws Exception {
        assertRejected(b -> ((ObjectNode) section(b).get("quizzes").get(0)).set("is_visible", jsonOf(value)),
                "payload.units[0].sections[0].quizzes[0].is_visible:agent.import_must_be_hidden");
    }

    @Test
    void rejectsABodyWithoutPayload() throws Exception {
        MockHttpServletResponse response = run(request("POST", "/course-imports", "{\"import_id\":\"x\"}", true));

        assertEquals(400, response.getStatus());
        verify(chain, never()).doFilter(any(), any());
    }

    // ---- everything else stays closed ----

    @ParameterizedTest
    @CsvSource({
        "PUT,/course-imports/11111111-1111-1111-1111-111111111101/steps/challenge:c1",
        "PUT,/course-imports/11111111-1111-1111-1111-111111111101/steps/publish:c1",
        "POST,/course-imports/11111111-1111-1111-1111-111111111101/complete",
        "POST,/course-imports/11111111-1111-1111-1111-111111111101",
        "DELETE,/course-imports/11111111-1111-1111-1111-111111111101",
        "PUT,/course-imports", "PATCH,/course-imports/11111111-1111-1111-1111-111111111101",
        "GET,/course-imports/11111111-1111-1111-1111-111111111101/steps",
        "GET,/course-imports/me", "POST,/course-imports/",
        "POST,/course-imports/validate",
    })
    void keepsEveryOtherImportRouteForbidden(String method, String path) throws Exception {
        MockHttpServletResponse response = run(request(method, path, "{}", true));

        assertEquals(403, response.getStatus());
        verify(chain, never()).doFilter(any(), any());
    }

    // ---- humans unchanged ----

    @Test
    void leavesHumanImportsUntouched() throws Exception {
        ObjectNode body = valid();
        unit(body).remove("is_visible");
        unit(body).putArray("challenges").addObject().put("type", "PRACTICAL");
        ((ObjectNode) payload(body).get("cohort")).put("visibility", "PUBLIC").put("ai_enabled", true);
        payload(body).putObject("subject").putObject("create").put("name", "N");
        MockHttpServletRequest create = request("POST", "/course-imports", body.toString(), false);
        MockHttpServletRequest step = request("PUT", "/course-imports/" + IMPORT + "/steps/x", "{}", false);
        MockHttpServletRequest complete = request("POST", "/course-imports/" + IMPORT + "/complete", null, false);

        run(create);
        run(step);
        run(complete);

        verify(chain).doFilter(eq(create), any());
        verify(chain).doFilter(eq(step), any());
        verify(chain).doFilter(eq(complete), any());
    }
}
