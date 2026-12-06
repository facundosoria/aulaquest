package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.support.TokenStubs;
import ar.edu.utn.frc.tup.p4.configs.CourseClientProperties;
import ar.edu.utn.frc.tup.p4.dtos.course.CourseCohortItemResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.course.StudentCohortEnrollmentResponseDto;
import ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.models.CohortStudent;
import ar.edu.utn.frc.tup.p4.models.CohortStudentRoster;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;
import org.springframework.web.client.RestClient;

import java.time.Clock;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * End-to-end HTTP tests of {@link CourseCohortClient} against {@link FakeCursosServer} (US-7382 T01).
 * Verifies wire queries, token interception, pagination traversal and Mercado domain filtering.
 */
class CourseCohortClientHttpTest {

    private static final String AUDIENCE = "course-service";
    private static final String SCOPE = "course.enrollment.read";
    private static final String STUB_TOKEN = "stub-token";
    private static final String JSON = "application/json";
    private static final int OK = 200;

    @RegisterExtension
    final FakeCursosServer fake = new FakeCursosServer();

    private final ServiceTokenProvider provider = mock(ServiceTokenProvider.class);

    private CourseCohortClient client() {
        return client(new CourseClientProperties());
    }

    private CourseCohortClient client(CourseClientProperties properties) {
        when(TokenStubs.token(provider, AUDIENCE, SCOPE)).thenReturn(STUB_TOKEN);
        ServiceTokenBearerInterceptor tokenInterceptor =
                new ServiceTokenBearerInterceptor(provider, AUDIENCE, SCOPE);
        RestClient gatewayClient = RestClient.builder()
                .baseUrl(fake.baseUrl())
                .requestInterceptor((request, body, execution) -> {
                    request.getHeaders().set(HttpHeaders.AUTHORIZATION, "Bearer wrong");
                    return execution.execute(request, body);
                })
                .build();
        return new GatewayCourseCohortClient(gatewayClient, tokenInterceptor, properties,
                new CohortRosterCache(properties, Clock.systemUTC()));
    }

    private void respondWithTwoPages() {
        fake.respondWith(req -> {
            boolean first = req.query() != null && req.query().contains("page=0");
            return "{\"content\":[{\"user_id\":\"" + (first ? "student-1" : "student-2")
                    + "\",\"role\":\"STUDENT\",\"status\":\"VALIDATED\"}],"
                    + "\"page\":" + (first ? 0 : 1) + ",\"size\":100,\"total_elements\":2,\"total_pages\":2}";
        });
    }

    @Test
    @DisplayName("listCohortStudents twice for the same course walks the pages of Cursos only once")
    void listCohortStudents_twiceSameCourse_walksThePagesOnce() {
        respondWithTwoPages();
        CourseCohortClient client = client();

        CohortStudentRoster first = client.listCohortStudents(TestOrganizations.ORG_A, "cohort-42");
        CohortStudentRoster second = client.listCohortStudents(TestOrganizations.ORG_A, "cohort-42");

        assertThat(fake.requestCount()).isEqualTo(2);
        assertThat(second).isEqualTo(first);
        assertThat(second.students()).extracting(CohortStudent::studentId).containsExactly("student-1", "student-2");
    }

    @Test
    @DisplayName("listCohortStudents with a cache TTL of 0 walks the pages on every call")
    void listCohortStudents_ttlZero_walksThePagesEveryTime() {
        respondWithTwoPages();
        CourseClientProperties properties = new CourseClientProperties();
        properties.setRosterCacheTtlSeconds(0);
        CourseCohortClient client = client(properties);

        client.listCohortStudents(TestOrganizations.ORG_A, "cohort-42");
        client.listCohortStudents(TestOrganizations.ORG_A, "cohort-42");

        assertThat(fake.requestCount()).isEqualTo(4);
    }

    @Test
    @DisplayName("listCohortStudents does not cache a failure of Cursos")
    void listCohortStudents_failureIsNotCached() {
        fake.respond(500, JSON, "{}");
        CourseCohortClient client = client();

        catchThrowable(() -> client.listCohortStudents(TestOrganizations.ORG_A, "cohort-42"));
        catchThrowable(() -> client.listCohortStudents(TestOrganizations.ORG_A, "cohort-42"));

        assertThat(fake.requestCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("listStudentEnrollments over HTTP filters only VALIDATED enrollments in ACTIVE cohorts")
    void listStudentEnrollments_againstFakeServer_filtersOnlyValidatedAndActive() {
        fake.respond(OK, JSON, "["
                + "{\"enrollment_id\":\"en-1\",\"cohort_id\":\"c-1\",\"course_base_name\":\"Course 1\","
                + "\"cohort_status\":\"ACTIVE\",\"enrollment_status\":\"VALIDATED\"},"
                + "{\"enrollment_id\":\"en-2\",\"cohort_id\":\"c-2\",\"course_base_name\":\"Course 2\","
                + "\"cohort_status\":\"ACTIVE\",\"enrollment_status\":\"PENDING\"},"
                + "{\"enrollment_id\":\"en-3\",\"cohort_id\":\"c-3\",\"course_base_name\":\"Course 3\","
                + "\"cohort_status\":\"DRAFT\",\"enrollment_status\":\"VALIDATED\"}"
                + "]");

        List<StudentCohortEnrollmentResponseDto> result = client().listStudentEnrollments("stu-42");

        assertThat(result).hasSize(1);
        assertThat(result.get(0).enrollmentId()).isEqualTo("en-1");
        assertThat(result.get(0).cohortStatus()).isEqualTo("ACTIVE");
        assertThat(result.get(0).enrollmentStatus()).isEqualTo("VALIDATED");

        assertThat(fake.requests()).singleElement().satisfies(req -> {
            assertThat(req.method()).isEqualTo("GET");
            assertThat(req.path()).isEqualTo("/api/course/enrollments");
            assertThat(req.query()).isEqualTo("student_id=stu-42");
            assertThat(req.authorization()).isEqualTo("Bearer " + STUB_TOKEN);
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   "})
    @DisplayName("listStudentEnrollments with blank studentId makes no HTTP request")
    void listStudentEnrollments_blankStudentId_makesNoRequest(String blankId) {
        assertThat(client().listStudentEnrollments(blankId)).isEmpty();
        assertThat(fake.requestCount()).isZero();
    }

    @Test
    @DisplayName("listStudentEnrollments on HTTP 500 throws CourseServiceUnavailableException")
    void listStudentEnrollments_http500_throwsUnavailable() {
        fake.respond(500, JSON, "{}");

        Throwable thrown = catchThrowable(() -> client().listStudentEnrollments("stu-1"));

        assertThat(thrown).isExactlyInstanceOf(CourseServiceUnavailableException.class);
    }

    @Test
    @DisplayName("listProfessorCohorts over HTTP traverses all pages and accumulates cohorts")
    void listProfessorCohorts_multiplePagesAgainstFakeServer_traversesAllPages() {
        fake.respondWith(req -> {
            if (req.query() != null && req.query().contains("page=0")) {
                return "{"
                        + "\"content\":[{\"id\":\"cohort-1\",\"course_base_name\":\"Intro\",\"status\":\"ACTIVE\",\"professor_role\":\"PROFESSOR\"}],"
                        + "\"page\":0,\"size\":50,\"total_elements\":2,\"total_pages\":2"
                        + "}";
            } else {
                return "{"
                        + "\"content\":[{\"id\":\"cohort-2\",\"course_base_name\":\"Advanced\",\"status\":\"ACTIVE\",\"professor_role\":\"PROFESSOR_READ_ONLY\"}],"
                        + "\"page\":1,\"size\":50,\"total_elements\":2,\"total_pages\":2"
                        + "}";
            }
        });

        List<CourseCohortItemResponseDto> result = client().listProfessorCohorts("prof-99");

        assertThat(result).hasSize(2);
        assertThat(result.get(0).id()).isEqualTo("cohort-1");
        assertThat(result.get(1).id()).isEqualTo("cohort-2");
        assertThat(fake.requestCount()).isEqualTo(2);

        assertThat(fake.requests().get(0)).satisfies(req -> {
            assertThat(req.method()).isEqualTo("GET");
            assertThat(req.path()).isEqualTo("/api/course/course-cohorts");
            assertThat(req.query()).isEqualTo("professor_id=prof-99&status=ACTIVE&page=0&size=50");
            assertThat(req.authorization()).isEqualTo("Bearer " + STUB_TOKEN);
        });
        assertThat(fake.requests().get(1)).satisfies(req -> {
            assertThat(req.method()).isEqualTo("GET");
            assertThat(req.path()).isEqualTo("/api/course/course-cohorts");
            assertThat(req.query()).isEqualTo("professor_id=prof-99&status=ACTIVE&page=1&size=50");
            assertThat(req.authorization()).isEqualTo("Bearer " + STUB_TOKEN);
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   "})
    @DisplayName("listProfessorCohorts with blank professorId makes no HTTP request")
    void listProfessorCohorts_blankProfessorId_makesNoRequest(String blankId) {
        assertThat(client().listProfessorCohorts(blankId)).isEmpty();
        assertThat(fake.requestCount()).isZero();
    }

    @Test
    @DisplayName("listProfessorCohorts on HTTP 500 throws CourseServiceUnavailableException")
    void listProfessorCohorts_http500_throwsUnavailable() {
        fake.respond(500, JSON, "{}");

        Throwable thrown = catchThrowable(() -> client().listProfessorCohorts("prof-1"));

        assertThat(thrown).isExactlyInstanceOf(CourseServiceUnavailableException.class);
    }

    @Test
    @DisplayName("listCohortStudents over HTTP traverses all pages, filters out non-validated and deduplicates")
    void listCohortStudents_multiplePagesAgainstFakeServer_traversesPagesFiltersAndDeduplicates() {
        fake.respondWith(req -> {
            if (req.query() != null && req.query().contains("page=0")) {
                return "{"
                        + "\"content\":["
                        + "{\"user_id\":\"student-1\",\"role\":\"STUDENT\",\"status\":\"VALIDATED\"},"
                        + "{\"user_id\":\"student-2\",\"role\":\"STUDENT\",\"status\":\"PENDING\"},"
                        + "{\"user_id\":\"student-3\",\"role\":\"STUDENT\",\"status\":\"VALIDATED\"}"
                        + "],"
                        + "\"page\":0,\"size\":100,\"total_elements\":5,\"total_pages\":2"
                        + "}";
            } else {
                return "{"
                        + "\"content\":["
                        + "{\"user_id\":\"student-1\",\"role\":\"STUDENT\",\"status\":\"VALIDATED\"},"
                        + "{\"user_id\":\"student-4\",\"role\":\"STUDENT\",\"status\":\"REJECTED\"},"
                        + "{\"user_id\":\"student-5\",\"role\":\"STUDENT\",\"status\":\"VALIDATED\"}"
                        + "],"
                        + "\"page\":1,\"size\":100,\"total_elements\":5,\"total_pages\":2"
                        + "}";
            }
        });

        List<String> result = client().listCohortStudents(TestOrganizations.ORG_A, "cohort-42").students().stream()
                .map(CohortStudent::studentId).toList();

        assertThat(result).containsExactly("student-1", "student-3", "student-5");
        assertThat(fake.requestCount()).isEqualTo(2);

        assertThat(fake.requests().get(0)).satisfies(req -> {
            assertThat(req.method()).isEqualTo("GET");
            assertThat(req.path()).isEqualTo("/api/course/course-cohorts/cohort-42/participants");
            assertThat(req.query())
                    .isEqualTo("organization_id=" + TestOrganizations.ORG_A + "&role=STUDENT&page=0&size=100");
            assertThat(req.authorization()).isEqualTo("Bearer " + STUB_TOKEN);
        });
        assertThat(fake.requests().get(1)).satisfies(req -> {
            assertThat(req.method()).isEqualTo("GET");
            assertThat(req.path()).isEqualTo("/api/course/course-cohorts/cohort-42/participants");
            assertThat(req.query())
                    .isEqualTo("organization_id=" + TestOrganizations.ORG_A + "&role=STUDENT&page=1&size=100");
            assertThat(req.authorization()).isEqualTo("Bearer " + STUB_TOKEN);
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   "})
    @DisplayName("listCohortStudents with blank courseId makes no HTTP request")
    void listCohortStudents_blankCourseId_makesNoRequest(String blankId) {
        CohortStudentRoster roster = client().listCohortStudents(TestOrganizations.ORG_A, blankId);

        assertThat(roster.available()).isTrue();
        assertThat(roster.students()).isEmpty();
        assertThat(fake.requestCount()).isZero();
    }

    @Test
    @DisplayName("listCohortStudents maps full_name to the display name and keeps the first of a repeated user")
    void listCohortStudents_mapsFullNameAsDisplayName() {
        fake.respondWith(req -> "{"
                + "\"content\":["
                + "{\"user_id\":\"student-1\",\"full_name\":\"Ana Perez\",\"role\":\"STUDENT\",\"status\":\"VALIDATED\"},"
                + "{\"user_id\":\"student-2\",\"role\":\"STUDENT\",\"status\":\"VALIDATED\"},"
                + "{\"user_id\":\"student-1\",\"full_name\":\"Otro Nombre\",\"role\":\"STUDENT\",\"status\":\"VALIDATED\"}"
                + "],"
                + "\"page\":0,\"size\":100,\"total_elements\":3,\"total_pages\":1"
                + "}");

        CohortStudentRoster roster = client().listCohortStudents(TestOrganizations.ORG_A, "cohort-42");

        assertThat(roster.available()).isTrue();
        assertThat(roster.students()).containsExactly(
                new CohortStudent("student-1", "Ana Perez"),
                new CohortStudent("student-2", null));
    }

    @Test
    @DisplayName("listCohortStudents on HTTP 500 throws CourseServiceUnavailableException")
    void listCohortStudents_http500_throwsUnavailable() {
        fake.respond(500, JSON, "{}");

        Throwable thrown = catchThrowable(() -> client().listCohortStudents(TestOrganizations.ORG_A, "cohort-42"));

        assertThat(thrown).isExactlyInstanceOf(CourseServiceUnavailableException.class);
    }

    @Test
    @DisplayName("listCohortStudents when second page fails throws CourseServiceUnavailableException without returning partial list")
    void listCohortStudents_secondPageFails_throwsUnavailableWithoutPartialList() {
        fake.respondInSequence(
                FakeCursosServer.reply(200, JSON, "{"
                        + "\"content\":[{\"user_id\":\"student-1\",\"role\":\"STUDENT\",\"status\":\"VALIDATED\"}],"
                        + "\"page\":0,\"size\":100,\"total_elements\":2,\"total_pages\":2"
                        + "}"),
                FakeCursosServer.reply(500, JSON, "{\"error\":\"Internal Server Error\"}")
        );

        Throwable thrown = catchThrowable(() -> client().listCohortStudents(TestOrganizations.ORG_A, "cohort-42"));

        assertThat(thrown).isExactlyInstanceOf(CourseServiceUnavailableException.class);
        assertThat(fake.requestCount()).isEqualTo(2);
    }
}
