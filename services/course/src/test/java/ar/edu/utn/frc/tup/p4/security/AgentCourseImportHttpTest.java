package ar.edu.utn.frc.tup.p4.security;

import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.repositories.CourseBaseRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseSectionRepository;
import ar.edu.utn.frc.tup.p4.repositories.InstitutionRepository;
import ar.edu.utn.frc.tup.p4.services.kafka.KafkaEventPublisher;
import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Sends an agent course import over real HTTP (embedded server, fixed Content-Length) through
 * {@link AgentRequestGuardFilter} and the raw body parsing of the import controller. The guard rewrites
 * the document (an omitted cohort visibility becomes PRIVATE), so the forwarded body is longer than
 * the one the client sent; the controller must still read all of it. An agent never receives the
 * document back, in any response.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AgentCourseImportHttpTest {

    private final ObjectMapper mapper = new ObjectMapper();

    private final UUID professor = UUID.randomUUID();

    @LocalServerPort
    private int port;

    @Autowired
    private InstitutionRepository institutions;

    @Autowired
    private CourseBaseRepository bases;

    @Autowired
    private CourseSectionRepository sections;

    @MockitoBean
    private KafkaEventPublisher eventPublisher;

    private CourseBase base;

    @BeforeEach
    void setUp() {
        Institution institution = institutions.save(new Institution("UTN " + UUID.randomUUID(), true));
        base = bases.save(TestOrganization.courseBase(institution, "Prog " + UUID.randomUUID(), null));
    }

    // No visibility flag anywhere: the guard adds cohort.visibility and every is_visible.
    private String body(UUID importId) {
        String start = LocalDate.now().plusDays(10).toString();
        String end = LocalDate.now().plusDays(90).toString();
        return "{\"import_id\":\"" + importId + "\",\"payload\":{\"format\":\"tpi.course-create/v1\","
                + "\"subject\":{\"id\":\"" + base.getId() + "\"},\"cohort\":{\"display_name\":\"Agent "
                + importId.toString().substring(0, 8) + "\",\"start_date\":\"" + start + "\",\"end_date\":\""
                + end + "\",\"modality\":\"VIRTUAL\"},"
                + "\"units\":[{\"ref\":\"u1\",\"name\":\"Unit one\",\"sections\":[{\"ref\":\"u1s1\",\"name\":\"Basics\","
                + "\"materials\":[{\"ref\":\"m1\",\"type\":\"LINK\",\"title\":\"Guide\",\"url\":\"https://spring.io\"}]}]}]}}";
    }

    private HttpResponse<String> post(String query, String body, boolean agent)
            throws IOException, InterruptedException {
        return send("POST", query, body, agent);
    }

    private HttpResponse<String> send(String method, String path, String body, boolean agent)
            throws IOException, InterruptedException {
        return sendAs(professor, method, path, body, agent);
    }

    private HttpResponse<String> sendAs(UUID user, String method, String path, String body, boolean agent)
            throws IOException, InterruptedException {
        URI uri = URI.create("http://localhost:" + port + "/api/course/course-imports" + path);
        HttpRequest.Builder request = HttpRequest.newBuilder(uri)
                .header("Content-Type", "application/json")
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, user.toString())
                .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                .header("X-Organization-Id", TestOrganization.ID.toString())
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(body));
        if (agent) {
            request.header(IdentityHeaders.AGENT_CLIENT_ID, "claude-code")
                    .header("X-Agent-Scopes", "agent.read agent.draft");
        }
        return HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    /** What the cohort General tab reads to show the "Importación incompleta" banner. */
    private JsonNode openImports(String cohortId) throws IOException, InterruptedException {
        HttpResponse<String> response = send("GET", "?cohortId=" + cohortId + "&status=IN_PROGRESS,INCOMPLETE",
                null, false);
        assertEquals(200, response.statusCode(), response.body());
        return mapper.readTree(response.body());
    }

    @Test
    void anAgentDryRunOfARewrittenDocumentIsParsedWhole() throws Exception {
        HttpResponse<String> response = post("?dryRun=true", body(UUID.randomUUID()), true);

        assertEquals(200, response.statusCode(), response.body());
        assertTrue(mapper.readTree(response.body()).path("valid").asBoolean(), response.body());
    }

    @Test
    void anAgentImportOfARewrittenDocumentCreatesAHiddenDraftAndReturnsNoDocument() throws Exception {
        HttpResponse<String> response = post("", body(UUID.randomUUID()), true);

        assertEquals(201, response.statusCode(), response.body());
        JsonNode created = mapper.readTree(response.body());
        assertFalse(created.path("cohort_id").isMissingNode(), response.body());
        assertTrue(created.path("payload").isNull(), response.body());
        assertTrue(created.path("created_by_agent").asBoolean(), response.body());
        UUID sectionId = UUID.fromString(created.path("section_ids").path("u1s1").asText());
        assertFalse(sections.findById(sectionId).orElseThrow().isVisible());
    }

    @Test
    void aTeacherReadsTheDocumentOfAnAgentImportAndAnAgentDoesNot() throws Exception {
        UUID importId = UUID.randomUUID();
        JsonNode created = mapper.readTree(post("", body(importId), true).body());
        String cohortId = created.path("cohort_id").asText();

        JsonNode teacher = mapper.readTree(send("GET", "/" + importId, null, false).body());
        assertFalse(teacher.path("payload").isNull(), teacher.toString());
        assertTrue(teacher.path("created_by_agent").asBoolean(), teacher.toString());

        HttpResponse<String> agentRead = send("GET", "/" + importId, null, true);
        assertEquals(200, agentRead.statusCode(), agentRead.body());
        assertTrue(mapper.readTree(agentRead.body()).path("payload").isNull(), agentRead.body());

        JsonNode agentList = mapper.readTree(send("GET", "?cohortId=" + cohortId, null, true).body());
        assertEquals(1, agentList.size(), agentList.toString());
        assertTrue(agentList.get(0).path("payload").isNull(), agentList.toString());
        assertTrue(agentList.get(0).path("created_by_agent").asBoolean(), agentList.toString());
    }

    @Test
    void anAgentReplayOfItsImportReturnsNoDocument() throws Exception {
        UUID importId = UUID.randomUUID();
        assertEquals(201, post("", body(importId), true).statusCode());

        HttpResponse<String> replay = post("", body(importId), true);

        assertEquals(200, replay.statusCode(), replay.body());
        assertTrue(mapper.readTree(replay.body()).path("payload").isNull(), replay.body());
    }

    @Test
    void anotherTeacherCannotReadTheImportOfAnAgent() throws Exception {
        UUID importId = UUID.randomUUID();
        assertEquals(201, post("", body(importId), true).statusCode());

        HttpResponse<String> other = sendAs(UUID.randomUUID(), "GET", "/" + importId, null, false);

        assertEquals(403, other.statusCode(), other.body());
        assertFalse(mapper.readTree(other.body()).path("payload").isObject(), other.body());
    }

    @Test
    void anAgentImportWithOnlyCourseStepsStaysInProgressForTheTeacher() throws Exception {
        UUID importId = UUID.randomUUID();
        HttpResponse<String> response = post("", body(importId), true);

        assertEquals(201, response.statusCode(), response.body());
        JsonNode created = mapper.readTree(response.body());
        assertEquals("IN_PROGRESS", created.path("status").asText(), response.body());
        assertEquals("COMPLETED", created.path("steps").path(0).path("status").asText(), response.body());
        assertEquals(1, openImports(created.path("cohort_id").asText()).size());

        // Replaying the same import_id returns the stored import, still open for the teacher.
        HttpResponse<String> replay = post("", body(importId), true);
        assertEquals(200, replay.statusCode(), replay.body());
        assertEquals("IN_PROGRESS", mapper.readTree(replay.body()).path("status").asText(), replay.body());

        // The agent guard still keeps the client-side routes closed.
        assertEquals(403, send("POST", "/" + importId + "/complete", null, true).statusCode());
        assertEquals(403, send("PUT", "/" + importId + "/steps/material:m1", "{\"status\":\"COMPLETED\"}", true)
                .statusCode());
    }

    @Test
    void aHumanImportOfTheSameDocumentStaysInProgressUntilTheFrontendCompletesIt() throws Exception {
        UUID importId = UUID.randomUUID();
        HttpResponse<String> response = post("", body(importId), false);

        assertEquals(201, response.statusCode(), response.body());
        JsonNode created = mapper.readTree(response.body());
        assertEquals("IN_PROGRESS", created.path("status").asText(), response.body());
        String cohortId = created.path("cohort_id").asText();
        assertEquals(1, openImports(cohortId).size());

        HttpResponse<String> completed = send("POST", "/" + importId + "/complete", null, false);
        assertEquals(200, completed.statusCode(), completed.body());
        assertEquals("COMPLETED", mapper.readTree(completed.body()).path("status").asText());
        assertEquals(0, openImports(cohortId).size());
    }

    @Test
    void aHumanImportWithAStepTheFrontendOwnsStaysInProgress() throws Exception {
        UUID importId = UUID.randomUUID();
        String body = body(importId).replace("\"url\":\"https://spring.io\"}]",
                "\"url\":\"https://spring.io\"},{\"ref\":\"m2\",\"type\":\"GITHUB_REPO\",\"title\":\"Repo\","
                        + "\"url\":\"https://github.com/a/b\"}],\"pending_files\":[{\"name\":\"notes.pdf\"}]");
        HttpResponse<String> response = post("", body, false);

        assertEquals(201, response.statusCode(), response.body());
        JsonNode created = mapper.readTree(response.body());
        assertEquals("IN_PROGRESS", created.path("status").asText(), response.body());
        assertEquals(1, openImports(created.path("cohort_id").asText()).size());
    }

    @Test
    void aHumanImportIsLeftUntouched() throws Exception {
        HttpResponse<String> response = post("?dryRun=true", body(UUID.randomUUID()), false);

        assertEquals(200, response.statusCode(), response.body());
        assertTrue(mapper.readTree(response.body()).path("valid").asBoolean(), response.body());
    }
}
