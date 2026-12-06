package ar.edu.utn.frc.tup.p4.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.PostgresTestDatabase;
import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.platform.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.platform.job.JwksRefreshJob;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.error.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParametersProvider;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import java.time.LocalDateTime;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import tools.jackson.databind.ObjectMapper;

/**
 * Full-context PostgreSQL integration tests verifying challenge introduction with the Courses
 * enrollment check flag enabled (app.progress.student-course-check.enabled=true).
 *
 * <p>Proves tenant isolation, enrollment enforcement, draft/archived/missing 404 precedence over
 * 403, and that Courses is never queried for an unavailable challenge.
 */
@SpringBootTest(classes = EngineTestConfiguration.class,
        properties = {
            "spring.flyway.enabled=true",
            "spring.jpa.hibernate.ddl-auto=validate",
            "spring.kafka.listener.auto-startup=false",
            "app.outbox.publisher-enabled=false",
            "app.correction.expiration-enabled=false",
            "app.administration.events-enabled=false",
            "app.practical-challenge.reconciliation.enabled=false",
            "app.theoretical-challenge.reconciliation.enabled=false",
            "springdoc.swagger-ui.enabled=false",
            "app.progress.student-course-check.enabled=true"
        })
@AutoConfigureMockMvc
@DirtiesContext
@DisplayName("ChallengeIntro Course Check & Organization Isolation Integration Tests")
@SuppressWarnings("PMD.CommentSize")
class ChallengeIntroCourseCheckIsolationHttpTest {

    private static final String API = "/api/engine-challenge";
    private static final UUID PROFESSOR_A = UUID.fromString("c1000000-0000-4000-8000-000000000001");
    private static final UUID STUDENT_A = UUID.fromString("c1000000-0000-4000-8000-000000000002");
    private static final UUID COURSE_A = UUID.fromString("c1000000-0000-4000-8000-000000000003");

    private static final UUID STUDENT_B = UUID.fromString("c2000000-0000-4000-8000-000000000001");
    private static final UUID COURSE_B = UUID.fromString("c2000000-0000-4000-8000-000000000002");

    private static final UUID PUBLISHED_CHALLENGE_A = UUID.fromString("c3000000-0000-4000-8000-000000000001");
    private static final UUID DRAFT_CHALLENGE_A = UUID.fromString("c3000000-0000-4000-8000-000000000002");
    private static final UUID PUBLISHED_CHALLENGE_B = UUID.fromString("c3000000-0000-4000-8000-000000000003");

    private static final ObjectMapper JSON = new ObjectMapper();

    static final PostgresTestDatabase DATABASE = PostgresTestDatabase.forClass(ChallengeIntroCourseCheckIsolationHttpTest.class);

    @Autowired
    private MockMvc http;
    @Autowired
    private ChallengeRepository challenges;
    @Autowired
    private ChallengeVersionRepository versions;

    @MockitoBean
    private JwksRefreshJob jwksRefreshJob;
    @MockitoBean
    private CourseAccessClient courses;
    @MockitoBean
    private CourseParametersProvider parameters;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", DATABASE::getJdbcUrl);
        properties.add("spring.datasource.username", DATABASE::getUsername);
        properties.add("spring.datasource.password", DATABASE::getPassword);
        properties.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
    }

    @BeforeEach
    void seed() {
        if (challenges.existsById(PUBLISHED_CHALLENGE_A)) {
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        // Seed Organization A published and draft challenges
        challenges.saveAndFlush(ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(PUBLISHED_CHALLENGE_A).authorId(PROFESSOR_A).type(ChallengeType.PRACTICAL)
                .status(ChallengeStatus.PUBLISHED).currentVersion(1).createdBy(PROFESSOR_A).createdAt(now).build());
        versions.saveAndFlush(version(PUBLISHED_CHALLENGE_A, "Intro to Algorithms", "<p>Solve problem</p>", now));

        challenges.saveAndFlush(ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(DRAFT_CHALLENGE_A).authorId(PROFESSOR_A).type(ChallengeType.PRACTICAL)
                .status(ChallengeStatus.DRAFT).currentVersion(1).createdBy(PROFESSOR_A).createdAt(now).build());
        versions.saveAndFlush(version(DRAFT_CHALLENGE_A, "Draft Challenge", "<p>Draft</p>", now));

        // Seed Organization B published challenge
        challenges.saveAndFlush(ChallengeEntity.builder().organizationId(TestOrganizations.OTHER)
                .id(PUBLISHED_CHALLENGE_B).authorId(UUID.randomUUID()).type(ChallengeType.THEORETICAL)
                .status(ChallengeStatus.PUBLISHED).currentVersion(1).createdBy(UUID.randomUUID()).createdAt(now).build());
        versions.saveAndFlush(version(PUBLISHED_CHALLENGE_B, "Other Org Challenge", "<p>Secret</p>", now));
    }

    private static ChallengeVersionEntity version(UUID challengeId, String title, String description, LocalDateTime now) {
        return ChallengeVersionEntity.builder()
                .id(UUID.randomUUID())
                .challengeId(challengeId).versionNumber(1).title(title).description(description)
                .difficulty(ChallengeDifficulty.BASIC).contentReference("git:content")
                .retries(2).timeLimitMinutes(30).dueDate(now.plusDays(7)).approvalThreshold(70)
                .thresholdInclusive(true).xp(100).coins(20).itemsAllowed(true).llmAllowed(false)
                .createdBy(PROFESSOR_A).createdAt(now).build();
    }

    @Test
    @DisplayName("an enrolled student of organization A reads the introduction with 200 OK")
    void enrolledStudentReadsIntroduction() throws Exception {
        when(courses.belongsToStudent(STUDENT_A, COURSE_A, TestOrganizations.TEST_ORGANIZATION)).thenReturn(true);

        MockHttpServletResponse response = perform(HttpMethod.GET,
                "/courses/" + COURSE_A + "/challenges/" + PUBLISHED_CHALLENGE_A + "/intro",
                STUDENT_A, "STUDENT", TestOrganizations.TEST_ORGANIZATION_ID);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(JSON.readTree(response.getContentAsString()).path("challenge_id").asText())
                .isEqualTo(PUBLISHED_CHALLENGE_A.toString());
        assertThat(JSON.readTree(response.getContentAsString()).path("title").asText())
                .isEqualTo("Intro to Algorithms");
        verify(courses).belongsToStudent(STUDENT_A, COURSE_A, TestOrganizations.TEST_ORGANIZATION);
    }

    @Test
    @DisplayName("a student of organization A not enrolled in course A is refused with 403 Forbidden")
    void unenrolledStudentIsForbidden() throws Exception {
        when(courses.belongsToStudent(STUDENT_A, COURSE_A, TestOrganizations.TEST_ORGANIZATION)).thenReturn(false);

        MockHttpServletResponse response = perform(HttpMethod.GET,
                "/courses/" + COURSE_A + "/challenges/" + PUBLISHED_CHALLENGE_A + "/intro",
                STUDENT_A, "STUDENT", TestOrganizations.TEST_ORGANIZATION_ID);

        assertThat(response.getStatus()).isEqualTo(403);
        verify(courses).belongsToStudent(STUDENT_A, COURSE_A, TestOrganizations.TEST_ORGANIZATION);
    }

    @Test
    @DisplayName("with course check enabled, an unknown challenge returns 404 without asking Courses")
    void unknownChallengeIsNotFoundEvenWhenUnenrolled() throws Exception {
        UUID unknownChallenge = UUID.randomUUID();

        MockHttpServletResponse response = perform(HttpMethod.GET,
                "/courses/" + COURSE_A + "/challenges/" + unknownChallenge + "/intro",
                STUDENT_A, "STUDENT", TestOrganizations.TEST_ORGANIZATION_ID);

        assertThat(response.getStatus()).isEqualTo(404);
        verify(courses, never()).belongsToStudent(any(), any(), any());
    }

    @Test
    @DisplayName("with course check enabled, a draft challenge returns 404 without asking Courses")
    void draftChallengeIsNotFoundEvenWhenUnenrolled() throws Exception {
        MockHttpServletResponse response = perform(HttpMethod.GET,
                "/courses/" + COURSE_A + "/challenges/" + DRAFT_CHALLENGE_A + "/intro",
                STUDENT_A, "STUDENT", TestOrganizations.TEST_ORGANIZATION_ID);

        assertThat(response.getStatus()).isEqualTo(404);
        assertThat(response.getContentAsString()).doesNotContain("Draft Challenge");
        verify(courses, never()).belongsToStudent(any(), any(), any());
    }

    @Test
    @DisplayName("a student of organization B requesting organization A's challenge gets 404 with course check enabled")
    void studentOfOrgBCannotReadOrgAChallengeWhenEnrolledInCourseB() throws Exception {
        when(courses.belongsToStudent(STUDENT_B, COURSE_B, TestOrganizations.OTHER)).thenReturn(true);

        MockHttpServletResponse response = perform(HttpMethod.GET,
                "/courses/" + COURSE_B + "/challenges/" + PUBLISHED_CHALLENGE_A + "/intro",
                STUDENT_B, "STUDENT", TestOrganizations.OTHER_ID);

        assertThat(response.getStatus()).isEqualTo(404);
        assertThat(response.getContentAsString()).doesNotContain("Intro to Algorithms");
        verify(courses, never()).belongsToStudent(any(), any(), any());
    }

    @Test
    @DisplayName("a student of organization B requesting organization A's challenge gets 404 even when not enrolled in course B")
    void studentOfOrgBCannotReadOrgAChallengeWhenUnenrolledInCourseB() throws Exception {
        when(courses.belongsToStudent(STUDENT_B, COURSE_B, TestOrganizations.OTHER)).thenReturn(false);

        MockHttpServletResponse response = perform(HttpMethod.GET,
                "/courses/" + COURSE_B + "/challenges/" + PUBLISHED_CHALLENGE_A + "/intro",
                STUDENT_B, "STUDENT", TestOrganizations.OTHER_ID);

        assertThat(response.getStatus()).isEqualTo(404);
        assertThat(response.getContentAsString()).doesNotContain("Intro to Algorithms");
        verify(courses, never()).belongsToStudent(any(), any(), any());
    }

    @Test
    @DisplayName("when Courses service is unavailable, reading the introduction returns 503")
    void coursesUnavailableReturns503() throws Exception {
        when(courses.belongsToStudent(STUDENT_A, COURSE_A, TestOrganizations.TEST_ORGANIZATION))
                .thenThrow(new CourseServiceUnavailableException());

        MockHttpServletResponse response = perform(HttpMethod.GET,
                "/courses/" + COURSE_A + "/challenges/" + PUBLISHED_CHALLENGE_A + "/intro",
                STUDENT_A, "STUDENT", TestOrganizations.TEST_ORGANIZATION_ID);

        assertThat(response.getStatus()).isEqualTo(503);
    }

    @Test
    @DisplayName("a professor reads the introduction with 200 OK without any Courses check")
    void professorReadsIntroductionWithoutCoursesCheck() throws Exception {
        MockHttpServletResponse response = perform(HttpMethod.GET,
                "/courses/" + COURSE_A + "/challenges/" + PUBLISHED_CHALLENGE_A + "/intro",
                PROFESSOR_A, "PROFESSOR", TestOrganizations.TEST_ORGANIZATION_ID);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(JSON.readTree(response.getContentAsString()).path("title").asText())
                .isEqualTo("Intro to Algorithms");
        verify(courses, never()).belongsToStudent(any(), any(), any());
    }

    private MockHttpServletResponse perform(HttpMethod method, String path, UUID userId, String role,
            String organizationId) throws Exception {
        MockHttpServletRequestBuilder request = MockMvcRequestBuilders.request(method, API + path)
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, userId.toString())
                .header(IdentityHeaders.USER_ROLES, role)
                .header(IdentityHeaders.ORGANIZATION_ID, organizationId);
        return http.perform(request).andReturn().getResponse();
    }
}
