package ar.edu.utn.frc.tup.p4.reporting.controllers.kpi;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.reporting.entities.CourseOrganization;
import ar.edu.utn.frc.tup.p4.reporting.entities.SurveyDimension;
import ar.edu.utn.frc.tup.p4.reporting.entities.SurveySummary;
import ar.edu.utn.frc.tup.p4.reporting.repositories.CourseOrganizationRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.SurveySummaryRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Integration test suite for the CSAT survey anonymity policy (HU13, Task #323).
 * Verifies sample size threshold boundaries (4, 5, and 6 responses under PAR-18 = 5),
 * concealment of ratings and abstentions while a survey is open, and administrative
 * access restriction on the platform consolidation endpoint.
 */
@Tag("integration")
@SpringBootTest
@DisplayName("Integration tests for CSAT Anonymity Policy (HU13, Task #323)")
class CsatAnonymityPolicyIntegrationTest {

    private static final String COURSE_URL = "/api/backoffice/reports/courses/{courseId}/kpis";
    private static final String PLATFORM_URL = "/api/backoffice/reports/platform";
    private static final String TEST_COURSE_ID = "COURSE-ANON-101";

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private SurveySummaryRepository surveySummaryRepository;

    @Autowired
    private CourseOrganizationRepository courseOrganizationRepository;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();
        surveySummaryRepository.deleteAll();
        courseOrganizationRepository.deleteAll();
        registerCourse(TEST_COURSE_ID);
        registerCourse("COURSE-A");
        registerCourse("COURSE-B");
    }

    private static MockHttpServletRequestBuilder asRole(final MockHttpServletRequestBuilder request, final String role) {
        return request
                .header("X-Principal-Type", "user")
                .header("X-User-Id", UUID.nameUUIDFromBytes(("usr-" + role.toLowerCase())
                        .getBytes(StandardCharsets.UTF_8)).toString())
                .header("X-User-Roles", role)
                .header(OrganizationContext.ORGANIZATION_HEADER,
                        TestOrganizations.ORGANIZATION_ID.toString())
                .accept(MediaType.APPLICATION_JSON);
    }

    private void registerCourse(final String courseId) {
        final CourseOrganization course = new CourseOrganization();
        course.setCourseId(courseId);
        course.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        courseOrganizationRepository.save(course);
    }

    private void seedSurvey(final String courseId, final int oneStar, final int twoStars,
                            final int threeStars, final int fourStars, final int fiveStars,
                            final int abstentions, final boolean closed) {
        final SurveySummary survey = new SurveySummary(
                courseId,
                SurveyDimension.COURSE, TestOrganizations.ORGANIZATION_ID,
                oneStar,
                twoStars,
                threeStars,
                fourStars,
                fiveStars,
                abstentions,
                closed,
                null,
                null);
        surveySummaryRepository.save(survey);
    }

    @Test
    @DisplayName("4 responses with PAR-18 = 5 (closed course): hides ratings due to insufficient sample")
    void getCourseKpis_fourResponsesPar18IsFive_hidesScoresDueToInsufficientSample() throws Exception {
        // GIVEN: 4 responses (1 four-star, 3 five-stars, 2 abstentions) on a closed survey
        final int fourStars = 1;
        final int fiveStars = 3;
        final int abstentions = 2;
        final boolean closed = true;
        seedSurvey(TEST_COURSE_ID, 0, 0, 0, fourStars, fiveStars, abstentions, closed);

        // WHEN: administrator queries KPIs for the course
        final ResultActions result = mockMvc.perform(asRole(get(COURSE_URL, TEST_COURSE_ID), "ADMIN"));

        // THEN: response indicates insufficient sample and strictly hides metrics and abstentions
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.course_id").value(TEST_COURSE_ID))
                .andExpect(jsonPath("$.responses").value(4))
                .andExpect(jsonPath("$.insufficient_sample").value(true))
                .andExpect(jsonPath("$.available_after_course_close").value(false))
                .andExpect(jsonPath("$.status").value("INSUFFICIENT_SAMPLE"))
                .andExpect(jsonPath("$.abstentions").value(nullValue()))
                .andExpect(jsonPath("$.satisfied_pct").value(nullValue()))
                .andExpect(jsonPath("$.detractor_pct").value(nullValue()))
                .andExpect(jsonPath("$.distribution").isEmpty());
    }

    @Test
    @DisplayName("5 responses with PAR-18 = 5 (closed course): reveals ratings and abstentions at threshold boundary")
    void getCourseKpis_fiveResponsesPar18IsFive_showsScoresWhenCourseClosed() throws Exception {
        // GIVEN: exactly 5 responses (1 four-star, 4 five-stars, 3 abstentions) on a closed survey
        final int fourStars = 1;
        final int fiveStars = 4;
        final int abstentions = 3;
        final boolean closed = true;
        seedSurvey(TEST_COURSE_ID, 0, 0, 0, fourStars, fiveStars, abstentions, closed);

        // WHEN: administrator queries KPIs for the course
        final ResultActions result = mockMvc.perform(asRole(get(COURSE_URL, TEST_COURSE_ID), "ADMIN"));

        // THEN: response reveals satisfaction percentages and breakdown at the boundary
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.course_id").value(TEST_COURSE_ID))
                .andExpect(jsonPath("$.responses").value(5))
                .andExpect(jsonPath("$.insufficient_sample").value(false))
                .andExpect(jsonPath("$.available_after_course_close").value(false))
                .andExpect(jsonPath("$.status").value("AVAILABLE"))
                .andExpect(jsonPath("$.abstentions").value(3))
                .andExpect(jsonPath("$.satisfied_pct").value(100.0))
                .andExpect(jsonPath("$.detractor_pct").value(0.0))
                .andExpect(jsonPath("$.distribution['4']").value(1))
                .andExpect(jsonPath("$.distribution['5']").value(4));
    }

    @Test
    @DisplayName("6 responses with PAR-18 = 5 (closed course): reveals ratings above threshold boundary")
    void getCourseKpis_sixResponsesPar18IsFive_showsScoresWhenCourseClosed() throws Exception {
        // GIVEN: 6 responses (1 one-star, 2 four-stars, 3 five-stars, 1 abstention) on a closed survey
        final int oneStar = 1;
        final int fourStars = 2;
        final int fiveStars = 3;
        final int abstentions = 1;
        final boolean closed = true;
        seedSurvey(TEST_COURSE_ID, oneStar, 0, 0, fourStars, fiveStars, abstentions, closed);

        // WHEN: administrator queries KPIs for the course
        final ResultActions result = mockMvc.perform(asRole(get(COURSE_URL, TEST_COURSE_ID), "ADMIN"));

        // THEN: response reveals ratings, detractor and satisfaction rates
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.course_id").value(TEST_COURSE_ID))
                .andExpect(jsonPath("$.responses").value(6))
                .andExpect(jsonPath("$.insufficient_sample").value(false))
                .andExpect(jsonPath("$.available_after_course_close").value(false))
                .andExpect(jsonPath("$.status").value("AVAILABLE"))
                .andExpect(jsonPath("$.abstentions").value(1))
                .andExpect(jsonPath("$.distribution['1']").value(1))
                .andExpect(jsonPath("$.distribution['4']").value(2))
                .andExpect(jsonPath("$.distribution['5']").value(3));
    }

    @Test
    @DisplayName("Open survey with 5 responses (meets PAR-18): hides ratings until course close")
    void getCourseKpis_openCourseFiveResponses_hidesScoresUntilCourseClose() throws Exception {
        // GIVEN: 5 responses (satisfying PAR-18), but the survey remains OPEN
        final int fourStars = 2;
        final int fiveStars = 3;
        final int abstentions = 4;
        final boolean closed = false;
        seedSurvey(TEST_COURSE_ID, 0, 0, 0, fourStars, fiveStars, abstentions, closed);

        // WHEN: administrator queries KPIs for the course
        final ResultActions result = mockMvc.perform(asRole(get(COURSE_URL, TEST_COURSE_ID), "ADMIN"));

        // THEN: ratings are hidden and availableAfterCourseClose flag is set
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.course_id").value(TEST_COURSE_ID))
                .andExpect(jsonPath("$.responses").value(5))
                .andExpect(jsonPath("$.insufficient_sample").value(false))
                .andExpect(jsonPath("$.available_after_course_close").value(true))
                .andExpect(jsonPath("$.status").value("AVAILABLE_AFTER_COURSE_CLOSE"))
                .andExpect(jsonPath("$.abstentions").value(nullValue()))
                .andExpect(jsonPath("$.satisfied_pct").value(nullValue()))
                .andExpect(jsonPath("$.detractor_pct").value(nullValue()))
                .andExpect(jsonPath("$.distribution").isEmpty());
    }

    @Test
    @DisplayName("Open survey with 4 responses (below PAR-18): flags insufficient sample (sample takes precedence)")
    void getCourseKpis_openCourseFourResponses_flagsInsufficientSample() throws Exception {
        // GIVEN: 4 responses on an OPEN survey
        final int fourStars = 2;
        final int fiveStars = 2;
        final int abstentions = 1;
        final boolean closed = false;
        seedSurvey(TEST_COURSE_ID, 0, 0, 0, fourStars, fiveStars, abstentions, closed);

        // WHEN: administrator queries KPIs for the course
        final ResultActions result = mockMvc.perform(asRole(get(COURSE_URL, TEST_COURSE_ID), "ADMIN"));

        // THEN: insufficient sample takes precedence over course close status
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.responses").value(4))
                .andExpect(jsonPath("$.insufficient_sample").value(true))
                .andExpect(jsonPath("$.available_after_course_close").value(false))
                .andExpect(jsonPath("$.status").value("INSUFFICIENT_SAMPLE"))
                .andExpect(jsonPath("$.abstentions").value(nullValue()))
                .andExpect(jsonPath("$.satisfied_pct").value(nullValue()))
                .andExpect(jsonPath("$.distribution").isEmpty());
    }

    @Test
    @DisplayName("Open survey with 6 responses: hides ratings until course close")
    void getCourseKpis_openCourseSixResponses_hidesScoresUntilCourseClose() throws Exception {
        // GIVEN: 6 responses on an OPEN survey
        final int fourStars = 3;
        final int fiveStars = 3;
        final int abstentions = 2;
        final boolean closed = false;
        seedSurvey(TEST_COURSE_ID, 0, 0, 0, fourStars, fiveStars, abstentions, closed);

        // WHEN: administrator queries KPIs for the course
        final ResultActions result = mockMvc.perform(asRole(get(COURSE_URL, TEST_COURSE_ID), "ADMIN"));

        // THEN: ratings are hidden pending course closing
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.responses").value(6))
                .andExpect(jsonPath("$.insufficient_sample").value(false))
                .andExpect(jsonPath("$.available_after_course_close").value(true))
                .andExpect(jsonPath("$.status").value("AVAILABLE_AFTER_COURSE_CLOSE"))
                .andExpect(jsonPath("$.abstentions").value(nullValue()))
                .andExpect(jsonPath("$.satisfied_pct").value(nullValue()));
    }

    @Test
    @DisplayName("GET /platform: PROFESSOR role is rejected with 403 Forbidden")
    void getPlatformKpis_professorCaller_returns403Forbidden() throws Exception {
        // GIVEN: a PROFESSOR caller requesting platform consolidation
        final MockHttpServletRequestBuilder request = asRole(get(PLATFORM_URL), "PROFESSOR");

        // WHEN: request is executed
        final ResultActions result = mockMvc.perform(request);

        // THEN: returns 403 Forbidden
        result.andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("GET /platform: STUDENT role is rejected with 403 Forbidden")
    void getPlatformKpis_studentCaller_returns403Forbidden() throws Exception {
        // GIVEN: a STUDENT caller requesting platform consolidation
        final MockHttpServletRequestBuilder request = asRole(get(PLATFORM_URL), "STUDENT");

        // WHEN: request is executed
        final ResultActions result = mockMvc.perform(request);

        // THEN: returns 403 Forbidden
        result.andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("GET /platform: GESTOR role is rejected with 403 Forbidden")
    void getPlatformKpis_gestorCaller_returns403Forbidden() throws Exception {
        // GIVEN: a GESTOR caller requesting platform consolidation
        final MockHttpServletRequestBuilder request = asRole(get(PLATFORM_URL), "GESTOR");

        // WHEN: request is executed
        final ResultActions result = mockMvc.perform(request);

        // THEN: returns 403 Forbidden
        result.andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("GET /platform: unauthenticated caller is rejected with 401 Unauthorized")
    void getPlatformKpis_anonymousCaller_returns401Unauthorized() throws Exception {
        // GIVEN: an unauthenticated request without principal headers
        final MockHttpServletRequestBuilder request = get(PLATFORM_URL).accept(MediaType.APPLICATION_JSON);

        // WHEN: request is executed
        final ResultActions result = mockMvc.perform(request);

        // THEN: returns 401 Unauthorized
        result.andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("GET /platform: ADMIN receives consolidated KPIs without comparative ranking")
    void getPlatformKpis_adminCaller_returnsConsolidatedWithoutRanking() throws Exception {
        // GIVEN: two closed courses with sufficient samples (5 and 6 responses)
        seedSurvey("COURSE-A", 0, 0, 0, 2, 3, 1, true);
        seedSurvey("COURSE-B", 0, 0, 0, 3, 3, 2, true);

        // WHEN: administrator requests platform consolidation
        final ResultActions result = mockMvc.perform(asRole(get(PLATFORM_URL), "ADMIN"));

        // THEN: returns 200 with platform consolidated item followed by courses sorted alphabetically
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(3)))
                .andExpect(jsonPath("$[0].course_id").value("ALL"))
                .andExpect(jsonPath("$[0].responses").value(11))
                .andExpect(jsonPath("$[0].insufficient_sample").value(false))
                .andExpect(jsonPath("$[1].course_id").value("COURSE-A"))
                .andExpect(jsonPath("$[2].course_id").value("COURSE-B"));
    }

    @Test
    @DisplayName("GET /platform: course below PAR-18 is excluded from consolidation to prevent subtraction attack")
    void getPlatformKpis_courseBelowPar18_excludedFromConsolidated() throws Exception {
        // GIVEN: COURSE-A with 6 responses and closed; COURSE-B with 4 responses (below PAR-18)
        seedSurvey("COURSE-A", 0, 0, 0, 3, 3, 1, true);
        seedSurvey("COURSE-B", 0, 0, 0, 2, 2, 1, true);

        // WHEN: administrator requests platform consolidation
        final ResultActions result = mockMvc.perform(asRole(get(PLATFORM_URL), "ADMIN"));

        // THEN: consolidated metrics reflect ONLY COURSE-A (6 responses) to prevent deduction of COURSE-B
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$[0].course_id").value("ALL"))
                .andExpect(jsonPath("$[0].responses").value(6))
                .andExpect(jsonPath("$[1].course_id").value("COURSE-A"))
                .andExpect(jsonPath("$[1].responses").value(6))
                .andExpect(jsonPath("$[2].course_id").value("COURSE-B"))
                .andExpect(jsonPath("$[2].responses").value(4))
                .andExpect(jsonPath("$[2].insufficient_sample").value(true))
                .andExpect(jsonPath("$[2].satisfied_pct").value(nullValue()));
    }
}
