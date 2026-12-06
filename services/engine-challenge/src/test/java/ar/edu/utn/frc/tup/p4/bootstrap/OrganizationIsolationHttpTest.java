package ar.edu.utn.frc.tup.p4.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.PostgresTestDatabase;
import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.challenges.CourseParametersFixtures;
import ar.edu.utn.frc.tup.p4.platform.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.platform.job.JwksRefreshJob;
import ar.edu.utn.frc.tup.p4.progress.ProgressParametersFixtures;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeProgressStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.OutboxEventStatus;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParametersProvider;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptGradeRevisionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptGradeRevisionConflictEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeProgressEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptGradeRevisionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptGradeRevisionConflictRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeProgressRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import com.jayway.jsonpath.JsonPath;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Organization A never sees organization B over HTTP. Both organizations hold mirror rows with the
 * same author, student and course, and every request comes from A: a row of B answers exactly like a
 * missing row of that endpoint, and lists only show rows of A. Courses always confirm membership,
 * so the organization is the only thing that keeps B out. Runs on PostgreSQL with the Flyway
 * schema, since writes take PostgreSQL row locks before they look a row up.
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
            "springdoc.swagger-ui.enabled=false"
        })
@AutoConfigureMockMvc
@DirtiesContext
@SuppressWarnings("PMD.CommentSize")
class OrganizationIsolationHttpTest {

    private static final String API = "/api/engine-challenge";
    private static final UUID PROFESSOR = UUID.fromString("a1000000-0000-4000-8000-000000000001");
    private static final UUID STUDENT = UUID.fromString("a1000000-0000-4000-8000-000000000002");
    private static final UUID ADMIN = UUID.fromString("a1000000-0000-4000-8000-000000000003");
    private static final UUID COURSE = UUID.fromString("a1000000-0000-4000-8000-000000000004");
    private static final UUID NODE = UUID.fromString("a1000000-0000-4000-8000-000000000005");
    private static final Rows A = new Rows("a2");
    private static final Rows B = new Rows("b2");
    private static final ObjectMapper JSON = new ObjectMapper();

    static final PostgresTestDatabase DATABASE = PostgresTestDatabase.forClass(OrganizationIsolationHttpTest.class);

    @Autowired
    private MockMvc http;
    @Autowired
    private ChallengeRepository challenges;
    @Autowired
    private ChallengeVersionRepository versions;
    @Autowired
    private AttemptRepository attempts;
    @Autowired
    private ChallengeProgressRepository progress;
    @Autowired
    private OutboxEventRepository events;
    @Autowired
    private AttemptGradeRevisionRepository revisions;
    @Autowired
    private AttemptGradeRevisionConflictRepository conflicts;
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
        when(courses.belongsToProfessor(any(), any(), any())).thenReturn(true);
        when(courses.belongsToStudent(any(), any(), any())).thenReturn(true);
        when(parameters.current()).thenReturn(CourseParametersFixtures.global(3));
        when(parameters.forCourse(any(), any())).thenReturn(ProgressParametersFixtures.cohort(3));
        if (challenges.existsById(A.challenge())) {
            return;
        }
        seed(A, TestOrganizations.TEST_ORGANIZATION);
        seed(B, TestOrganizations.OTHER);
        seedRectifications(A);
        seedRectifications(B);
    }

    private void seedRectifications(Rows rows) {
        for (int revision : List.of(2, 3)) {
            revisions.saveAndFlush(AttemptGradeRevisionEntity.builder().id(UUID.randomUUID())
                    .attemptId(rows.attempt()).source("THEORETICAL").sourceRevision(revision)
                    .sourceAuditId(UUID.randomUUID().toString()).quality(new BigDecimal("80"))
                    .receivedAt(Instant.parse("2026-10-01T12:00:00Z")).applicationStatus("CONFLICT").build());
            conflicts.saveAndFlush(AttemptGradeRevisionConflictEntity.builder().id(UUID.randomUUID())
                    .attemptId(rows.attempt()).source("THEORETICAL").sourceRevision(revision)
                    .reason("event-id-reused").detectedAt(Instant.parse("2026-10-01T12:00:00Z")).build());
        }
    }

    static Stream<Probe> probes() {
        String update = "{\"title\":\"t\",\"difficulty\":\"BASIC\",\"retries\":1,\"approval_threshold\":60,"
                + "\"base_version\":1}";
        String start = "{\"course_id\":\"" + COURSE + "\",\"node_id\":\"" + NODE + "\",\"attempt_type\":\"NORMAL\"}";
        String reason = "{\"reason\":\"r\"}";
        return Stream.of(
                new Probe(HttpMethod.GET, "/challenges/{c}", "PROFESSOR", null),
                new Probe(HttpMethod.GET, "/challenges/{c}/summary", "PROFESSOR", null),
                new Probe(HttpMethod.GET, "/challenges/{c}/versiones", "PROFESSOR", null),
                new Probe(HttpMethod.GET, "/challenges/{c}/versiones/1", "PROFESSOR", null),
                new Probe(HttpMethod.GET, "/challenges/{c}/opening", "PROFESSOR", null),
                new Probe(HttpMethod.GET, "/courses/" + COURSE + "/challenges/{c}/intro", "STUDENT", null),
                new Probe(HttpMethod.GET, "/courses/" + COURSE + "/challenges/{c}/intro", "PROFESSOR", null),
                new Probe(HttpMethod.GET, "/courses/" + COURSE + "/challenges/{c}/item-policy", "STUDENT", null),
                new Probe(HttpMethod.GET, "/courses/" + COURSE + "/challenges/{c}/item-policy", "PROFESSOR", null),
                new Probe(HttpMethod.GET, "/challenges/{c}/intentos", "PROFESSOR", null),
                new Probe(HttpMethod.PUT, "/challenges/{c}", "PROFESSOR", update),
                new Probe(HttpMethod.PATCH, "/challenges/{c}/estado", "PROFESSOR", "{\"status\":\"ARCHIVED\"}"),
                new Probe(HttpMethod.POST, "/challenges/{c}/intentos", "STUDENT", start),
                new Probe(HttpMethod.GET, "/challenges/{c}/intentos/{a}", "STUDENT", null),
                new Probe(HttpMethod.GET, "/attempts/{a}/summary", "STUDENT", null),
                new Probe(HttpMethod.GET, "/attempts/{a}/review", "STUDENT", null),
                new Probe(HttpMethod.POST, "/challenges/{c}/intentos/{a}/entrega", "STUDENT", "{\"resolution\":{}}"),
                new Probe(HttpMethod.POST, "/challenges/{c}/intentos/{a}/calificacion", "PROFESSOR", "{\"score\":50}"),
                new Probe(HttpMethod.POST, "/challenges/{c}/intentos/{a}/anulacion", "PROFESSOR", reason),
                new Probe(HttpMethod.POST, "/challenges/{c}/intentos/{a}/reversion", "PROFESSOR", reason),
                new Probe(HttpMethod.GET, "/challenges/{c}/attempts", "STUDENT", null),
                new Probe(HttpMethod.GET, "/courses/" + COURSE + "/challenges/{c}/attempts", "PROFESSOR", null),
                new Probe(HttpMethod.GET, "/courses/" + COURSE + "/students/me/nodes/" + NODE
                        + "/challenges/{c}/counted-attempt", "STUDENT", null),
                new Probe(HttpMethod.GET, "/courses/" + COURSE + "/students/" + STUDENT + "/nodes/" + NODE
                        + "/challenges/{c}/counted-attempt", "PROFESSOR", null),
                new Probe(HttpMethod.GET, "/students/me/deadlines?challenge_ids={c}", "STUDENT", null));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("probes")
    void aRowOfAnotherOrganizationAnswersLikeAMissingOne(Probe probe) throws Exception {
        Rows missing = new Rows(null);

        MockHttpServletResponse other = perform(probe, B);
        MockHttpServletResponse absent = perform(probe, missing);

        assertThat(absent.getStatus()).as("status of a missing row").isLessThan(500);
        assertThat(other.getStatus()).as("status").isEqualTo(absent.getStatus());
        assertThat(normalized(other, B)).isEqualTo(normalized(absent, missing));
    }

    @Test
    void aStudentReadsTheIntroductionOfAChallengeOfItsOwnOrganization() throws Exception {
        MockHttpServletResponse intro = perform(new Probe(HttpMethod.GET,
                "/courses/" + COURSE + "/challenges/{c}/intro", "STUDENT", null), A);

        assertThat(intro.getStatus()).isEqualTo(200);
        assertThat(JSON.readTree(intro.getContentAsString()).path("challenge_id").asText())
                .isEqualTo(A.challenge().toString());
    }

    @Test
    void theIntroductionOfAnotherOrganizationNeverLeaksItsStatement() throws Exception {
        MockHttpServletResponse intro = perform(new Probe(HttpMethod.GET,
                "/courses/" + COURSE + "/challenges/{c}/intro", "STUDENT", null), B);

        assertThat(intro.getStatus()).isEqualTo(404);
        assertThat(intro.getContentAsString()).doesNotContain("\"description\"");
    }

    @Test
    void aStudentOfOrganizationBCannotReadChallengeOfOrganizationA() throws Exception {
        MockHttpServletResponse intro = perform(HttpMethod.GET,
                "/courses/" + COURSE + "/challenges/" + A.challenge() + "/intro",
                "STUDENT", TestOrganizations.OTHER_ID, null);

        assertThat(intro.getStatus()).isEqualTo(404);
        assertThat(intro.getContentAsString()).doesNotContain("\"description\"");
    }

    @Test
    void aStudentReadsTheItemPolicyOfAChallengeOfItsOwnOrganization() throws Exception {
        MockHttpServletResponse policy = perform(new Probe(HttpMethod.GET,
                "/courses/" + COURSE + "/challenges/{c}/item-policy", "STUDENT", null), A);

        assertThat(policy.getStatus()).isEqualTo(200);
        assertThat(JSON.readTree(policy.getContentAsString()).has("items_allowed")).isTrue();
    }

    @Test
    void theItemPolicyOfAnotherOrganizationNeverLeaksItsRules() throws Exception {
        MockHttpServletResponse policy = perform(new Probe(HttpMethod.GET,
                "/courses/" + COURSE + "/challenges/{c}/item-policy", "STUDENT", null), B);

        assertThat(policy.getStatus()).isEqualTo(404);
        assertThat(policy.getContentAsString()).doesNotContain("\"allowed_item_effects\"");
    }

    @Test
    void aStudentOfOrganizationBCannotReadTheItemPolicyOfOrganizationA() throws Exception {
        MockHttpServletResponse policy = perform(HttpMethod.GET,
                "/courses/" + COURSE + "/challenges/" + A.challenge() + "/item-policy",
                "STUDENT", TestOrganizations.OTHER_ID, null);

        assertThat(policy.getStatus()).isEqualTo(404);
        assertThat(policy.getContentAsString()).doesNotContain("\"items_allowed\"");
    }

    @Test
    void studentDeadlinesExcludesChallengesOfAnotherOrganization() throws Exception {
        MockHttpServletResponse response = perform(HttpMethod.GET,
                "/students/me/deadlines?challenge_ids=" + B.challenge(),
                "STUDENT", null);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getContentAsString()).contains("\"content\":[]");
        assertThat(response.getContentAsString()).doesNotContain(B.challenge().toString());
    }

    @Test
    void theRowsOfTheCallerOrganizationAreReachable() throws Exception {
        assertThat(perform(new Probe(HttpMethod.GET, "/challenges/{c}", "PROFESSOR", null), A).getStatus())
                .isEqualTo(200);
        assertThat(perform(new Probe(HttpMethod.GET, "/challenges/{c}/summary", "PROFESSOR", null), A).getStatus())
                .isEqualTo(200);
        assertThat(perform(new Probe(HttpMethod.GET, "/challenges/{c}/intentos/{a}", "STUDENT", null), A)
                .getStatus()).isEqualTo(200);
    }

    @Test
    void listsAndTotalsOnlyShowRowsOfTheCallerOrganization() throws Exception {
        assertListed("/challenges", "PROFESSOR", A.challenge(), B.challenge());
        assertListed("/attempts/me", "STUDENT", A.attempt(), B.attempt());
        assertListed("/challenges/" + A.challenge() + "/intentos", "PROFESSOR", A.attempt(), B.attempt());
        assertListed("/courses/" + COURSE + "/attempts?status=PENDING_MANUAL", "PROFESSOR", A.attempt(),
                B.attempt());
        assertListed("/admin/outbox/failed", "ADMIN", A.event(), B.event());
        assertHidden("/courses/" + COURSE + "/progress", "STUDENT", B.challenge(), B.attempt());
        assertHidden("/courses/" + COURSE + "/grades", "PROFESSOR", B.challenge(), B.attempt());
        assertHidden("/courses/" + COURSE + "/grades/matrix", "PROFESSOR", B.challenge(), B.attempt());
    }

    @Test
    void rectificationPagesAndTotalsExcludeOtherOrganizations() throws Exception {
        for (String path : List.of("/admin/rectifications", "/admin/rectifications/conflicts")) {
            MockHttpServletResponse response = perform(HttpMethod.GET, path + "?size=1", "ADMIN", null);

            assertThat(response.getStatus()).as(path).isEqualTo(200);
            assertThat(response.getContentAsString()).contains(A.attempt().toString())
                    .doesNotContain(B.attempt().toString());
            assertThat(JsonPath.<Integer>read(response.getContentAsString(), "$.total_elements")).isEqualTo(2);
            assertThat(JsonPath.<Integer>read(response.getContentAsString(), "$.total_pages")).isEqualTo(2);
        }
    }

    @Test
    void anOrganizationInTheBodyIsIgnored() throws Exception {
        String body = "{\"title\":\"t\",\"type\":\"THEORETICAL\",\"difficulty\":\"BASIC\",\"retries\":1,"
                + "\"approval_threshold\":60,\"organization_id\":\"" + TestOrganizations.OTHER_ID + "\"}";

        MockHttpServletResponse created = perform(HttpMethod.POST, "/challenges", "PROFESSOR", body);

        assertThat(created.getStatus()).isEqualTo(201);
        UUID id = UUID.fromString(JsonPath.read(created.getContentAsString(), "$.id"));
        assertThat(challenges.findById(id)).get().extracting(ChallengeEntity::getOrganizationId)
                .isEqualTo(TestOrganizations.TEST_ORGANIZATION);
    }

    private void assertListed(String path, String role, UUID own, UUID... foreign) throws Exception {
        MockHttpServletResponse response = perform(HttpMethod.GET, path, role, null);

        assertThat(response.getStatus()).as(path).isEqualTo(200);
        assertThat(response.getContentAsString()).as(path).contains(own.toString());
        assertHidden(response, path, foreign);
    }

    private void assertHidden(String path, String role, UUID... foreign) throws Exception {
        MockHttpServletResponse response = perform(HttpMethod.GET, path, role, null);

        assertThat(response.getStatus()).as(path).isEqualTo(200);
        assertHidden(response, path, foreign);
    }

    private static void assertHidden(MockHttpServletResponse response, String path, UUID... foreign)
            throws Exception {
        for (UUID id : foreign) {
            assertThat(response.getContentAsString()).as(path).doesNotContain(id.toString());
        }
    }

    private MockHttpServletResponse perform(Probe probe, Rows rows) throws Exception {
        String path = probe.path().replace("{c}", rows.challenge().toString())
                .replace("{a}", rows.attempt().toString()).replace("{o}", rows.operation().toString());
        return perform(probe.method(), path, probe.role(), probe.body());
    }

    private MockHttpServletResponse perform(HttpMethod method, String path, String role, String body)
            throws Exception {
        return perform(method, path, role, TestOrganizations.TEST_ORGANIZATION_ID, body);
    }

    private MockHttpServletResponse perform(HttpMethod method, String path, String role, String organizationId,
            String body) throws Exception {
        UUID user = Map.of("PROFESSOR", PROFESSOR, "STUDENT", STUDENT, "ADMIN", ADMIN).get(role);
        MockHttpServletRequestBuilder request = MockMvcRequestBuilders.request(method, API + path)
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, user.toString())
                .header(IdentityHeaders.USER_ROLES, role)
                .header(IdentityHeaders.ORGANIZATION_ID, organizationId);
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        return http.perform(request).andReturn().getResponse();
    }

    private static String normalized(MockHttpServletResponse response, Rows rows) throws Exception {
        String body = response.getContentAsString();
        if (body.isBlank()) {
            return body;
        }
        String text = body.replace(rows.challenge().toString(), "<challenge>")
                .replace(rows.attempt().toString(), "<attempt>").replace(rows.operation().toString(), "<operation>");
        if (!(JSON.readTree(text) instanceof ObjectNode problem)) {
            return text;
        }
        problem.remove(List.of("timestamp", "instance", "request_id", "trace_id", "generated_at"));
        return problem.toString();
    }

    private void seed(Rows rows, UUID organization) {
        LocalDateTime now = LocalDateTime.now();
        challenges.saveAndFlush(ChallengeEntity.builder().organizationId(organization).id(rows.challenge())
                .authorId(PROFESSOR).type(ChallengeType.THEORETICAL).status(ChallengeStatus.PUBLISHED)
                .currentVersion(1).createdBy(PROFESSOR).createdAt(now).build());
        ChallengeVersionEntity pinned = versions.saveAndFlush(version(rows.challenge(), now));
        attempts.saveAndFlush(AttemptEntity.builder().organizationId(organization).id(rows.attempt())
                .challengeId(rows.challenge()).challengeVersionId(pinned.getId()).studentId(STUDENT).courseId(COURSE).nodeId(NODE).attemptNumber(1)
                .status(AttemptStatus.PENDING_MANUAL).effectiveRetries(2).startedAt(now.minusMinutes(30))
                .submittedAt(now).createdBy(STUDENT).createdAt(now).build());
        progress.saveAndFlush(ChallengeProgressEntity.builder().organizationId(organization).id(UUID.randomUUID())
                .studentId(STUDENT).challengeId(rows.challenge()).courseId(COURSE)
                .status(ChallengeProgressStatus.IN_PROGRESS).attemptsUsed(1).attemptsLeft(1)
                .createdBy(STUDENT).createdAt(now).build());
        events.saveAndFlush(OutboxEventEntity.builder().organizationId(organization).id(rows.event())
                .aggregateType("Attempt").aggregateId(rows.attempt()).eventType("CHALLENGE_COMPLETED")
                .payload("{}").status(OutboxEventStatus.FAILED).attemptCount(5).lastError("broker down")
                .createdBy(STUDENT).createdAt(now).build());
    }

    private static ChallengeVersionEntity version(UUID challenge, LocalDateTime now) {
        return ChallengeVersionEntity.builder().id(UUID.randomUUID()).challengeId(challenge).versionNumber(1)
                .title("t").description("d").difficulty(ChallengeDifficulty.BASIC).retries(1)
                .approvalThreshold(60).createdBy(PROFESSOR).createdAt(now).build();
    }

    /** One request made with the rows of an organization, or with ids nobody has. */
    record Probe(HttpMethod method, String path, String role, String body) {

        @Override
        public String toString() {
            return method + " " + path + " as " + role;
        }
    }

    /** Mirror rows of one organization; a null prefix gives ids that exist nowhere. */
    record Rows(UUID challenge, UUID attempt, UUID operation, UUID event) {

        Rows(String prefix) {
            this(id(prefix, 1), id(prefix, 2), id(prefix, 3), id(prefix, 4));
        }

        private static UUID id(String prefix, int row) {
            return prefix == null ? UUID.randomUUID()
                    : UUID.fromString(prefix + "000000-0000-4000-8000-00000000000" + row);
        }
    }
}