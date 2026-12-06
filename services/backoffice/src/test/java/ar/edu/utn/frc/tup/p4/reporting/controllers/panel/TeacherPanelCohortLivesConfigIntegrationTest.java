package ar.edu.utn.frc.tup.p4.reporting.controllers.panel;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.common.integration.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TeacherMembershipPort;
import ar.edu.utn.frc.tup.p4.reporting.support.ReportingPostgresTestProperties;
import com.github.tomakehurst.wiremock.WireMockServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestConstructor;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Cross-testing of Bruno's S3-34 (BE #205, HU24) with the T02 switch on, which the default
 * contexts never exercise: the full Spring context with a real PostgreSQL (Flyway, row level
 * security role) and one WireMock that plays the Gateway, the token endpoint and course-service.
 * The unit tests of the adapter prove each branch alone; here the panel proves the whole path:
 * the service token with the cohort scope, the URL of the cohort, the fall back to the global
 * PAR-12 read outside the RLS transaction, and that T02 is never asked for a report that is
 * refused or whose course does not exist.
 */
@SpringBootTest(properties = {
        "reporting.access.t02-course-config-enabled=true",
        "app.integration.service-client.client-id=backoffice-service",
        "app.integration.service-client.client-secret=it-secret",
        "app.integration.t02.retry-backoff-ms=0"
})
@Testcontainers(disabledWithoutDocker = true)
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
@Tag("integration")
@DisplayName("S3-34 cohort PAR-12 with T02 on (cross-testing Bruno)")
class TeacherPanelCohortLivesConfigIntegrationTest {

    private static final String COHORT = "5d0c8f1e-2b3a-4c6d-9e7f-1a2b3c4d5e6f";
    private static final String UNKNOWN_COHORT = "9a8b7c6d-5e4f-4a3b-8c2d-1e0f9a8b7c6d";
    private static final String NOT_A_UUID = "CURS-A";
    private static final String PANEL_PATH = "/api/backoffice/reports/courses/{courseId}/teacher";
    private static final String TOKEN_URL = "/api/users/public/auth/token";
    private static final String CONFIG_URL = "/api/course/course-cohorts/" + COHORT + "/configuration"
            + "?organization_id=" + TestOrganizations.ORGANIZATION_ID;
    private static final String COHORT_SCOPE = "course.parameters.read";
    private static final String T02_AUDIENCE = "course-service";
    private static final String SERVICE_TOKEN = "it-service-token";
    private static final String ADMIN = "3f2c1a9e-7b4d-4e8a-9c21-5d6f0a1b2c3d";
    private static final String PROFESSOR = "8b6e4d2c-1a3f-4c5e-9d7b-0f2a4c6e8a1b";
    private static final String PAR_12 = "PAR-12";

    /** Real PostgreSQL instance, same image as the project compose. */
    @Container
    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"));

    /** Gateway, token endpoint and course-service. */
    private static final WireMockServer GATEWAY = startGateway();

    /** Courses membership: only a test that needs a PROFESSOR inside the cohort says yes. */
    @MockitoBean
    private TeacherMembershipPort teacherMembershipPort;

    private final WebApplicationContext webApplicationContext;
    private final JdbcTemplate jdbcTemplate;
    private final ServiceTokenProvider serviceTokenProvider;

    private MockMvc mockMvc;
    private String originalPar12;

    TeacherPanelCohortLivesConfigIntegrationTest(WebApplicationContext webApplicationContext,
            JdbcTemplate jdbcTemplate, ServiceTokenProvider serviceTokenProvider) {
        this.webApplicationContext = webApplicationContext;
        this.jdbcTemplate = jdbcTemplate;
        this.serviceTokenProvider = serviceTokenProvider;
    }

    private static WireMockServer startGateway() {
        WireMockServer server = new WireMockServer(options().dynamicPort());
        server.start();
        Runtime.getRuntime().addShutdownHook(new Thread(server::stop));
        return server;
    }

    @DynamicPropertySource
    static void registerInfrastructure(DynamicPropertyRegistry registry) {
        ReportingPostgresTestProperties.register(registry, POSTGRES);
        registry.add("app.integration.gateway.base-url", GATEWAY::baseUrl);
    }

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).apply(springSecurity()).build();
        GATEWAY.resetAll();
        // the provider caches the token per audience and scope across tests; force a fresh request
        serviceTokenProvider.invalidate(T02_AUDIENCE, COHORT_SCOPE);
        GATEWAY.stubFor(post(urlEqualTo(TOKEN_URL))
                .willReturn(okJson("{\"access_token\":\"" + SERVICE_TOKEN + "\",\"expires_in\":600}")));
        jdbcTemplate.update("DELETE FROM reporting.student_activity_summary");
        jdbcTemplate.update("DELETE FROM reporting.cohort_roster");
        insertStudent(COHORT, "student-1");
        insertStudent(NOT_A_UUID, "student-2");
        originalPar12 = jdbcTemplate.queryForObject(
                "SELECT value::text FROM administration.global_parameter WHERE param_key = ?", String.class, PAR_12);
    }

    @AfterEach
    void restorePar12() {
        if (originalPar12 != null) {
            jdbcTemplate.update("UPDATE administration.global_parameter SET value = ?::jsonb WHERE param_key = ?",
                    originalPar12, PAR_12);
        }
    }

    @Test
    @DisplayName("T02 answers a valid PAR-12: the panel shows COHORT with the cohort values and the right call")
    void getTeacherPanel_t02AnswersPar12_returnsCohortLives() throws Exception {
        // GIVEN T02 with a cohort PAR-12 of 5 initial and 7 maximum lives
        stubCohortConfiguration("{\"course_cohort_id\":\"" + COHORT + "\",\"parameters\":{\"PAR-12\":"
                + "{\"mode\":\"OVERRIDDEN\",\"value\":{\"initial_lives\":5,\"max_lives\":7}}}}");

        // WHEN
        mockMvc.perform(panelAs(ADMIN, "ADMIN", COHORT))
                // THEN
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lives_config.initial_lives").value(5))
                .andExpect(jsonPath("$.lives_config.max_lives").value(7))
                .andExpect(jsonPath("$.lives_config.source").value("COHORT"))
                .andExpect(jsonPath("$.students.length()").value(1));

        // AND the service token was asked with the cohort scope and sent as Bearer to the cohort URL
        GATEWAY.verify(postRequestedFor(urlEqualTo(TOKEN_URL))
                .withRequestBody(matchingJsonPath("$.scope", equalTo(COHORT_SCOPE)))
                .withRequestBody(matchingJsonPath("$.audience", equalTo(T02_AUDIENCE))));
        GATEWAY.verify(getRequestedFor(urlEqualTo(CONFIG_URL))
                .withHeader("Authorization", equalTo("Bearer " + SERVICE_TOKEN)));
    }

    @Test
    @DisplayName("A cohort that inherits the default (mode DEFAULT) is already resolved by T02 and is reported as COHORT")
    void getTeacherPanel_t02AnswersDefaultMode_returnsCohortSource() throws Exception {
        // GIVEN T02 with the cohort in DEFAULT mode and a valid value
        stubCohortConfiguration("{\"course_cohort_id\":\"" + COHORT + "\",\"parameters\":{\"PAR-12\":"
                + "{\"mode\":\"DEFAULT\",\"value\":{\"initial_lives\":3,\"max_lives\":3}}}}");

        // WHEN / THEN
        mockMvc.perform(panelAs(ADMIN, "ADMIN", COHORT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lives_config.source").value("COHORT"));
    }

    @Test
    @DisplayName("A PROFESSOR who belongs to the cohort gets the cohort lives through the RLS transaction, like any other role")
    void getTeacherPanel_professorOfTheCohort_returnsCohortLivesUnderRls() throws Exception {
        // GIVEN the professor is a member and T02 answers a valid PAR-12
        when(teacherMembershipPort.isMember(COHORT, PROFESSOR, TestOrganizations.ORGANIZATION_ID.toString())).thenReturn(true);
        stubCohortConfiguration("{\"parameters\":{\"PAR-12\":{\"mode\":\"OVERRIDDEN\","
                + "\"value\":{\"initial_lives\":4,\"max_lives\":6}}}}");

        // WHEN / THEN
        mockMvc.perform(panelAs(PROFESSOR, "PROFESSOR", COHORT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lives_config.initial_lives").value(4))
                .andExpect(jsonPath("$.lives_config.source").value("COHORT"))
                .andExpect(jsonPath("$.students.length()").value(1));
    }

    @Test
    @DisplayName("T02 failing (500) never fails the panel: it answers the global PAR-12 stored in the database")
    void getTeacherPanel_t02ServerError_fallsBackToTheGlobalFromTheDatabase() throws Exception {
        // GIVEN a global PAR-12 of 2/4 in the database and T02 down
        setGlobalPar12("{\"initial_lives\": 2, \"max_lives\": 4}");
        GATEWAY.stubFor(get(urlEqualTo(CONFIG_URL)).willReturn(aResponse().withStatus(500)));

        // WHEN / THEN
        mockMvc.perform(panelAs(ADMIN, "ADMIN", COHORT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lives_config.initial_lives").value(2))
                .andExpect(jsonPath("$.lives_config.max_lives").value(4))
                .andExpect(jsonPath("$.lives_config.source").value("GLOBAL"));

        // AND T02 was actually asked before falling back
        GATEWAY.verify(getRequestedFor(urlEqualTo(CONFIG_URL)));
    }

    @Test
    @DisplayName("T02 rejecting the scope (403) or not knowing the cohort (404) falls back to the global")
    void getTeacherPanel_t02RejectsTheRead_fallsBackToTheGlobal() throws Exception {
        // GIVEN T02 answering 403 (the scope is not in the needs of backoffice-service)
        GATEWAY.stubFor(get(urlEqualTo(CONFIG_URL)).willReturn(aResponse().withStatus(403)));

        // WHEN / THEN
        mockMvc.perform(panelAs(ADMIN, "ADMIN", COHORT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lives_config.source").value("GLOBAL"));

        // AND the same with 404
        GATEWAY.stubFor(get(urlEqualTo(CONFIG_URL)).willReturn(aResponse().withStatus(404)));
        mockMvc.perform(panelAs(ADMIN, "ADMIN", COHORT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lives_config.source").value("GLOBAL"));

        // AND T02 was asked (a rejected read may be retried, so the exact count is not fixed)
        GATEWAY.verify(getRequestedFor(urlEqualTo(CONFIG_URL)));
    }

    @Test
    @DisplayName("T02 answering a cohort without PAR-12, or with initial above maximum, falls back to the global")
    void getTeacherPanel_t02AnswersUnusablePar12_fallsBackToTheGlobal() throws Exception {
        // GIVEN a cohort without PAR-12
        stubCohortConfiguration("{\"parameters\":{\"PAR-13\":{\"mode\":\"OVERRIDDEN\",\"value\":{}}}}");
        mockMvc.perform(panelAs(ADMIN, "ADMIN", COHORT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lives_config.source").value("GLOBAL"));

        // AND one whose initial lives exceed the maximum
        stubCohortConfiguration("{\"parameters\":{\"PAR-12\":{\"mode\":\"OVERRIDDEN\","
                + "\"value\":{\"initial_lives\":9,\"max_lives\":3}}}}");

        // WHEN / THEN
        mockMvc.perform(panelAs(ADMIN, "ADMIN", COHORT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lives_config.source").value("GLOBAL"));

        // AND T02 was asked in both cases
        GATEWAY.verify(2, getRequestedFor(urlEqualTo(CONFIG_URL)));
    }

    @Test
    @DisplayName("Without a service token the panel still answers, with the global PAR-12")
    void getTeacherPanel_tokenEndpointRefuses_fallsBackToTheGlobal() throws Exception {
        // GIVEN the Gateway refusing the client credentials
        GATEWAY.stubFor(post(urlEqualTo(TOKEN_URL)).willReturn(aResponse().withStatus(401)));

        // WHEN / THEN
        mockMvc.perform(panelAs(ADMIN, "ADMIN", COHORT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lives_config.source").value("GLOBAL"));

        // AND the token was asked for and T02 was never called without it
        GATEWAY.verify(postRequestedFor(urlEqualTo(TOKEN_URL)));
        GATEWAY.verify(0, getRequestedFor(urlEqualTo(CONFIG_URL)));
    }

    @Test
    @DisplayName("A global PAR-12 that is invalid ends in the factory 3/3, never in a 500")
    void getTeacherPanel_t02DownAndGlobalInvalid_returnsFactoryDefault() throws Exception {
        // GIVEN T02 down and a global PAR-12 that breaks the rule
        setGlobalPar12("{\"initial_lives\": 8, \"max_lives\": 2}");
        GATEWAY.stubFor(get(urlEqualTo(CONFIG_URL)).willReturn(aResponse().withStatus(503)));

        // WHEN / THEN
        mockMvc.perform(panelAs(ADMIN, "ADMIN", COHORT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lives_config.initial_lives").value(3))
                .andExpect(jsonPath("$.lives_config.max_lives").value(3))
                .andExpect(jsonPath("$.lives_config.source").value("FACTORY_DEFAULT"));

        // AND T02 was asked before the global was used
        GATEWAY.verify(getRequestedFor(urlEqualTo(CONFIG_URL)));
    }

    @Test
    @DisplayName("A course id that is not a UUID is never sent to T02: global PAR-12 and no call at all")
    void getTeacherPanel_courseIdNotAUuid_neverCallsT02() throws Exception {
        // GIVEN / WHEN
        mockMvc.perform(panelAs(ADMIN, "ADMIN", NOT_A_UUID))
                // THEN
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lives_config.source").value("GLOBAL"));
        GATEWAY.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    @DisplayName("A PROFESSOR outside the cohort gets 403 and T02 is never asked, not even for a token")
    void getTeacherPanel_professorNotInTheCohort_returns403WithoutCallingT02() throws Exception {
        // GIVEN the membership port answering false (fail-closed)
        when(teacherMembershipPort.isMember(COHORT, PROFESSOR, TestOrganizations.ORGANIZATION_ID.toString())).thenReturn(false);

        // WHEN / THEN
        mockMvc.perform(panelAs(PROFESSOR, "PROFESSOR", COHORT))
                .andExpect(status().isForbidden());
        GATEWAY.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    @DisplayName("A course that does not exist gets 404 and T02 is never asked")
    void getTeacherPanel_unknownCourse_returns404WithoutCallingT02() throws Exception {
        // GIVEN a cohort UUID with no students in the read model
        // WHEN / THEN
        mockMvc.perform(panelAs(ADMIN, "ADMIN", UNKNOWN_COHORT))
                .andExpect(status().isNotFound());
        GATEWAY.verify(0, anyRequestedFor(anyUrl()));
    }

    private static void stubCohortConfiguration(String body) {
        GATEWAY.stubFor(get(urlEqualTo(CONFIG_URL)).willReturn(okJson(body)));
    }

    private void setGlobalPar12(String json) {
        jdbcTemplate.update("UPDATE administration.global_parameter SET value = ?::jsonb WHERE param_key = ?",
                json, PAR_12);
    }

    private void insertStudent(String courseId, String studentId) {
        jdbcTemplate.update("INSERT INTO reporting.course_organization (course_id, organization_id) "
                        + "VALUES (?, ?) ON CONFLICT (course_id) DO NOTHING",
                courseId, TestOrganizations.ORGANIZATION_ID);
        jdbcTemplate.update("INSERT INTO reporting.cohort_roster (organization_id, course_id, student_id) VALUES ('11111111-1111-4111-8111-111111111111', ?, ?)",
                courseId, studentId);
        jdbcTemplate.update("INSERT INTO reporting.student_activity_summary (organization_id, course_id, student_id, attempts, "
                        + "passed, failed, challenges_passed, challenges_failed, risk_level) "
                        + "VALUES ('11111111-1111-4111-8111-111111111111', ?, ?, 10, 8, 2, 8, 2, 'GREEN')",
                courseId, studentId);
    }

    private static MockHttpServletRequestBuilder panelAs(String userId, String roles, String courseId) {
        return MockMvcRequestBuilders.get(PANEL_PATH, courseId)
                .header("X-Principal-Type", "user")
                .header("X-User-Id", userId)
                .header("X-User-Roles", roles)
                .header(OrganizationContext.ORGANIZATION_HEADER, TestOrganizations.ORGANIZATION_ID.toString());
    }
}
