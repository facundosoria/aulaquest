package ar.edu.utn.frc.tup.p4.security;

import ar.edu.utn.frc.tup.p4.clients.UsersDirectoryClient;
import ar.edu.utn.frc.tup.p4.clients.UsersProfileClient;
import ar.edu.utn.frc.tup.p4.dtos.external.UserBatchRosterResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.external.UserRosterByIdDto;
import ar.edu.utn.frc.tup.p4.entities.CohortProfessorRole;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import ar.edu.utn.frc.tup.p4.entities.Enrollment;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentStatus;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.entities.InvitationStatus;
import ar.edu.utn.frc.tup.p4.entities.StudentRoster;
import ar.edu.utn.frc.tup.p4.repositories.CourseBaseRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortProfessorRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import ar.edu.utn.frc.tup.p4.repositories.InstitutionRepository;
import ar.edu.utn.frc.tup.p4.repositories.StudentRosterRepository;
import ar.edu.utn.frc.tup.p4.services.kafka.KafkaEventPublisher;
import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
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
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.when;

/**
 * The students of a cohort read by the professor's agent over real HTTP, through every servlet filter
 * (identity, the agent guard) and the real participants query: only students, only name and status,
 * only with the read scope, only for a cohort the professor teaches and never with a query parameter.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AgentCohortRosterHttpTest {

    private static final String READ_SCOPE = "agent.read";

    private final ObjectMapper mapper = new ObjectMapper();

    private final UUID professor = UUID.randomUUID();

    private final UUID colleague = UUID.randomUUID();

    private final String tag = UUID.randomUUID().toString().substring(0, 8);

    @LocalServerPort
    private int port;

    @Autowired
    private InstitutionRepository institutions;

    @Autowired
    private CourseBaseRepository bases;

    @Autowired
    private CourseCohortRepository cohorts;

    @Autowired
    private CourseCohortProfessorRepository professors;

    @Autowired
    private StudentRosterRepository rosters;

    @Autowired
    private EnrollmentRepository enrollments;

    @MockitoBean
    private UsersProfileClient profileClient;

    @MockitoBean
    private UsersDirectoryClient directoryClient;

    @MockitoBean
    private KafkaEventPublisher eventPublisher;

    private Institution institution;

    private CourseBase base;

    private CourseCohort taught;

    private CourseCohort notTaught;

    @BeforeEach
    void setUp() {
        institution = institutions.save(new Institution("UTN roster " + tag, true));
        base = bases.save(TestOrganization.courseBase(institution, "Roster " + tag, null));
        taught = cohorts.save(new CourseCohort(base, LocalDate.now(), LocalDate.now().plusMonths(4)));
        notTaught = cohorts.save(new CourseCohort(base, LocalDate.now(), LocalDate.now().plusMonths(4)));
        professors.save(new CourseCohortProfessor(taught, professor, CohortProfessorRole.PROFESSOR));
        professors.save(new CourseCohortProfessor(taught, colleague, CohortProfessorRole.PROFESSOR));
        professors.save(new CourseCohortProfessor(notTaught, colleague, CohortProfessorRole.PROFESSOR));
        student(taught, "ana." + tag + "@test.com", EnrollmentStatus.VALIDATED);
        student(taught, "bruno." + tag + "@test.com", EnrollmentStatus.PENDING);
        student(taught, "carla." + tag + "@test.com", EnrollmentStatus.REJECTED);
        student(notTaught, "other." + tag + "@test.com", EnrollmentStatus.VALIDATED);
        when(profileClient.fetchProfilesByEmails(anyList(), any())).thenReturn(List.of(
                account("ana." + tag + "@test.com", "Ana", "Alonso"),
                account("bruno." + tag + "@test.com", "Bruno", "Zapata"),
                account("carla." + tag + "@test.com", "Carla", "Mendez")));
        // The teaching staff resolves to a name too: it must still never appear in the roster.
        when(profileClient.fetchRosterByIds(anyCollection(), any())).thenReturn(List.of(
                new UserRosterByIdDto(professor, true, "Pablo", "Profesor", "pablo." + tag + "@test.com", null),
                new UserRosterByIdDto(colleague, true, "Paula", "Colega", "paula." + tag + "@test.com", null)));
    }

    @AfterEach
    void tearDown() {
        for (CourseCohort cohort : List.of(taught, notTaught)) {
            enrollments.deleteAll(enrollments.findAll().stream()
                    .filter(e -> cohort.getId().equals(e.getCourseCohort().getId())).toList());
            rosters.deleteAll(rosters.findAll().stream()
                    .filter(r -> cohort.getId().equals(r.getCourseCohort().getId())).toList());
            professors.deleteAll(professors.findAll().stream()
                    .filter(p -> cohort.getId().equals(p.getCourseCohort().getId())).toList());
            cohorts.deleteById(cohort.getId());
        }
        bases.deleteById(base.getId());
        institutions.deleteById(institution.getId());
    }

    private void student(CourseCohort cohort, String email, EnrollmentStatus status) {
        UUID studentId = UUID.randomUUID();
        rosters.save(StudentRoster.builder()
                .courseCohort(cohort)
                .studentId(studentId)
                .studentNumber("legajo-" + tag)
                .institutionalEmail(email)
                .invitationStatus(InvitationStatus.ENROLLED)
                .active(true)
                .build());
        enrollments.save(Enrollment.builder()
                .courseCohort(cohort)
                .studentId(studentId)
                .studentNumber("legajo-" + tag)
                .institutionalEmail(email)
                .enrollmentType("ROSTER_MATCH")
                .status(status)
                .active(true)
                .build());
    }

    private static UserBatchRosterResponseDto account(String email, String first, String last) {
        return new UserBatchRosterResponseDto(UUID.randomUUID(), email, first, last, first + " " + last,
                "STUDENT", "ACTIVE", Instant.parse("2026-11-10T10:00:00Z"), "REGISTERED");
    }

    private HttpResponse<String> get(String path, String scopes) throws IOException, InterruptedException {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port
                        + "/api/course/course-cohorts/" + path))
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, professor.toString())
                .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                .header("X-Organization-Id", TestOrganization.ID.toString())
                .GET();
        if (scopes != null) {
            request.header(IdentityHeaders.AGENT_CLIENT_ID, "claude-code")
                    .header(IdentityHeaders.AGENT_SCOPES, scopes);
        }
        return HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private List<String> codes(HttpResponse<String> response) throws IOException {
        List<String> codes = new ArrayList<>();
        mapper.readTree(response.body()).path("errors")
                .forEach(e -> codes.add(e.get("field").asText() + ":" + e.get("code").asText()));
        return codes;
    }

    private static Set<String> fieldNames(JsonNode node) {
        Set<String> names = new TreeSet<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }

    @Test
    void anAgentWithTheReadScopeReadsOnlyTheNameAndStatusOfTheStudents() throws Exception {
        HttpResponse<String> response = get(taught.getId() + "/roster", READ_SCOPE);

        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        JsonNode body = mapper.readTree(response.body());
        assertThat(fieldNames(body)).containsExactly("students", "total", "truncated");
        assertThat(body.get("total").asInt()).isEqualTo(3);
        assertThat(body.get("truncated").asBoolean()).isFalse();
        List<String> rows = new ArrayList<>();
        for (JsonNode student : body.get("students")) {
            assertThat(fieldNames(student)).containsExactly("name", "status");
            rows.add(student.get("name").asText() + "=" + student.get("status").asText());
        }
        assertThat(rows).containsExactly("Ana Alonso=ACTIVE", "Carla Mendez=REJECTED", "Bruno Zapata=PENDING");
        assertThat(response.body()).doesNotContain("Pablo", "Paula", "@", "legajo", professor.toString());
    }

    @Test
    void anAgentTokenWithoutTheReadScopeIsRejected() throws Exception {
        HttpResponse<String> response = get(taught.getId() + "/roster", "agent.draft");

        assertThat(response.statusCode()).isEqualTo(403);
        assertThat(codes(response)).containsExactly("scope:agent.scope_missing");
        assertThat(response.body()).doesNotContain("Ana", "Bruno");
    }

    @Test
    void aCohortTheProfessorDoesNotTeachIsRejectedLikeTheOtherAgentCohortReads() throws Exception {
        HttpResponse<String> roster = get(notTaught.getId() + "/roster", READ_SCOPE);
        HttpResponse<String> summary = get(notTaught.getId() + "/summary", "agent.read");
        HttpResponse<String> unknown = get(UUID.randomUUID() + "/roster", READ_SCOPE);

        for (HttpResponse<String> response : List.of(roster, summary, unknown)) {
            assertThat(response.statusCode()).isEqualTo(403);
            assertThat(codes(response)).containsExactly("course_cohort_id:agent.cohort_not_taught");
        }
        assertThat(roster.body()).doesNotContain("other." + tag);
    }

    @Test
    void anAgentCannotWidenTheRosterWithQueryParameters() throws Exception {
        for (String query : List.of("size=1000", "expand=email", "fields=email", "role=PROFESSOR",
                "status=WITHDRAWN", "sort=NEWEST_CONNECTION", "focus_user_id=" + professor)) {
            HttpResponse<String> response = get(taught.getId() + "/roster?" + query, READ_SCOPE);

            assertThat(response.statusCode()).as(query).isEqualTo(400);
            assertThat(codes(response)).as(query).containsExactly("query:agent.field_not_allowed");
        }
    }

    @Test
    void theFullParticipantsListStaysClosedToAgentsEvenWithTheReadScope() throws Exception {
        HttpResponse<String> response = get(taught.getId() + "/participants", READ_SCOPE);

        assertThat(response.statusCode()).isEqualTo(403);
        assertThat(response.body()).doesNotContain("@test.com");
    }

    @Test
    void theHumanParticipantsListIsUnchangedAndStillCarriesEveryField() throws Exception {
        HttpResponse<String> response = get(taught.getId() + "/participants?role=STUDENT&sort=NAME", null);

        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        JsonNode first = mapper.readTree(response.body()).at("/content/0");
        assertThat(first.get("email").asText()).isEqualTo("ana." + tag + "@test.com");
        assertThat(first.has("student_number")).isTrue();
        assertThat(first.has("user_id")).isTrue();
    }
}
