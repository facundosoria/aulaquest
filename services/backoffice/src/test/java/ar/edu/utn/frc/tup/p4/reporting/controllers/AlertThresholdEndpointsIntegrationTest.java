package ar.edu.utn.frc.tup.p4.reporting.controllers;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.reporting.entities.AlertIndicator;
import ar.edu.utn.frc.tup.p4.reporting.entities.AlertThreshold;
import ar.edu.utn.frc.tup.p4.reporting.entities.CourseOrganization;
import ar.edu.utn.frc.tup.p4.reporting.repositories.AlertRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.AlertThresholdRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.CourseOrganizationRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestConstructor;
import org.springframework.test.context.TestConstructor.AutowireMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.util.List;
import java.util.stream.Stream;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU14 over HTTP (14-T4): the real Gateway filter, security, error handler,
 * service, validator and repository (H2), with the snake_case wire of the
 * Backoffice. BDD scenario 1, configuring a threshold on the limits of its
 * validation, and BDD scenario 3, every endpoint closed to any role but
 * ADMIN and to a request without the Gateway identity.
 */
@Tag("integration")
@SpringBootTest
@TestConstructor(autowireMode = AutowireMode.ALL)
@DisplayName("HU14 alert thresholds and alerts over HTTP (14-T4)")
class AlertThresholdEndpointsIntegrationTest {

    private static final String THRESHOLDS_URL = "/api/backoffice/reports/alert-thresholds";
    private static final String ALERTS_URL = "/api/backoffice/reports/alerts";
    private static final String COURSE = "CURS-HTTP-LIMIT";
    private static final String FORBIDDEN_MESSAGE = "Access denied: insufficient permissions";
    private static final String UNAUTHORIZED_MESSAGE = "Missing or invalid credentials";
    private static final String VALID_BODY = """
            {"indicator": "FAILURE_RATE", "course_id": "CURS-HTTP-LIMIT", "min_value": 0, "max_value": 30}""";

    private final WebApplicationContext webApplicationContext;
    private final AlertThresholdRepository alertThresholdRepository;
    private final AlertRepository alertRepository;
    private final CourseOrganizationRepository courseOrganizationRepository;

    private MockMvc mockMvc;

    AlertThresholdEndpointsIntegrationTest(WebApplicationContext webApplicationContext,
                                           AlertThresholdRepository alertThresholdRepository,
                                           AlertRepository alertRepository,
                                           CourseOrganizationRepository courseOrganizationRepository) {
        this.webApplicationContext = webApplicationContext;
        this.alertThresholdRepository = alertThresholdRepository;
        this.alertRepository = alertRepository;
        this.courseOrganizationRepository = courseOrganizationRepository;
    }

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).apply(springSecurity()).build();
        alertRepository.deleteAll();
        alertThresholdRepository.deleteAll();
        courseOrganizationRepository.deleteAll();
        CourseOrganization courseOrganization = new CourseOrganization();
        courseOrganization.setCourseId(COURSE);
        courseOrganization.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        courseOrganizationRepository.save(courseOrganization);
    }

    @Test
    @DisplayName("BDD 1: an ADMIN creates a threshold with equal limits and gets it back in snake_case")
    void createThreshold_adminWithEqualLimits_returns201InSnakeCase() throws Exception {
        // GIVEN
        String body = """
                {"indicator": "FAILURE_RATE", "course_id": "CURS-HTTP-LIMIT", "min_value": 50, "max_value": 50}""";

        // WHEN
        ResultActions result = mockMvc.perform(asRole(post(THRESHOLDS_URL), "ADMIN").content(body));

        // THEN
        result.andExpect(status().isCreated())
                .andExpect(jsonPath("$.course_id").value(COURSE))
                .andExpect(jsonPath("$.min_value").value(50))
                .andExpect(jsonPath("$.max_value").value(50))
                .andExpect(jsonPath("$.minValue").doesNotExist())
                .andExpect(jsonPath("$.courseId").doesNotExist());
        assertEquals(1, alertThresholdRepository.count());
    }

    @Test
    @DisplayName("BDD 1: a minimum 0.01 over the maximum answers 400 in ErrorApi and stores nothing")
    void createThreshold_minimumOneStepOverTheMaximum_returns400() throws Exception {
        // GIVEN
        String body = """
                {"indicator": "FAILURE_RATE", "course_id": "CURS-HTTP-LIMIT", "min_value": 50.01, "max_value": 50}""";

        // WHEN
        ResultActions result = mockMvc.perform(asRole(post(THRESHOLDS_URL), "ADMIN").content(body));

        // THEN
        result.andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("Minimum value cannot be greater than maximum value"));
        assertEquals(0, alertThresholdRepository.count());
    }

    @Test
    @DisplayName("BDD 1: a course_id of 65 characters, one past the column, answers 400")
    void createThreshold_courseIdOnePastTheColumn_returns400() throws Exception {
        // GIVEN
        String body = "{\"indicator\": \"FAILURE_RATE\", \"course_id\": \"" + "C".repeat(65)
                + "\", \"min_value\": 0, \"max_value\": 30}";

        // WHEN
        ResultActions result = mockMvc.perform(asRole(post(THRESHOLDS_URL), "ADMIN").content(body));

        // THEN
        result.andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value(containsString("Course ID must not exceed 64 characters")));
        assertEquals(0, alertThresholdRepository.count());
    }

    @Test
    @DisplayName("The old camelCase limits are not the wire: the threshold has no boundary and answers 400")
    void createThreshold_camelCaseLimits_returns400() throws Exception {
        // GIVEN
        String body = """
                {"indicator": "FAILURE_RATE", "courseId": "CURS-HTTP-LIMIT", "minValue": 0, "maxValue": 30}""";

        // WHEN
        ResultActions result = mockMvc.perform(asRole(post(THRESHOLDS_URL), "ADMIN").content(body));

        // THEN
        result.andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("At least one boundary (min_value or max_value) must be provided"));
        assertEquals(0, alertThresholdRepository.count());
    }

    @ParameterizedTest(name = "{0} {1} {2}: 403")
    @MethodSource("nonAdminCalls")
    @DisplayName("BDD 3: any role but ADMIN gets 403 in ErrorApi on every HU14 endpoint and changes nothing")
    void anyEndpoint_nonAdminRole_returns403(String role, HttpMethod method, String path) throws Exception {
        // GIVEN
        AlertThreshold existing = alertThresholdRepository.save(threshold());
        String url = path.replace("{id}", existing.getId().toString());

        // WHEN
        ResultActions result = mockMvc.perform(asRole(request(method, url), role).content(VALID_BODY));

        // THEN
        result.andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.message").value(FORBIDDEN_MESSAGE));
        assertUntouched(existing);
    }

    @ParameterizedTest(name = "{0} {1}: 401")
    @MethodSource("everyEndpoint")
    @DisplayName("Without the Gateway identity every HU14 endpoint answers 401 in ErrorApi")
    void anyEndpoint_withoutIdentity_returns401(HttpMethod method, String path) throws Exception {
        // GIVEN
        AlertThreshold existing = alertThresholdRepository.save(threshold());
        String url = path.replace("{id}", existing.getId().toString());

        // WHEN
        ResultActions result = mockMvc.perform(request(method, url)
                .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY));

        // THEN
        result.andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.message").value(UNAUTHORIZED_MESSAGE));
        assertUntouched(existing);
    }

    static Stream<Arguments> everyEndpoint() {
        return Stream.of(
                Arguments.of(HttpMethod.POST, THRESHOLDS_URL),
                Arguments.of(HttpMethod.GET, THRESHOLDS_URL),
                Arguments.of(HttpMethod.GET, THRESHOLDS_URL + "/{id}"),
                Arguments.of(HttpMethod.PUT, THRESHOLDS_URL + "/{id}"),
                Arguments.of(HttpMethod.DELETE, THRESHOLDS_URL + "/{id}"),
                Arguments.of(HttpMethod.GET, ALERTS_URL),
                Arguments.of(HttpMethod.POST, ALERTS_URL + "/evaluate"),
                Arguments.of(HttpMethod.POST, ALERTS_URL + "/{id}/resolve"));
    }

    static Stream<Arguments> nonAdminCalls() {
        return Stream.of("PROFESSOR", "STUDENT", "GESTOR")
                .flatMap(role -> everyEndpoint().map(call -> Arguments.of(role, call.get()[0], call.get()[1])));
    }

    // Nothing was created, edited or deleted: the same single threshold, as it was.
    private void assertUntouched(AlertThreshold existing) {
        List<AlertThreshold> thresholds = alertThresholdRepository.findAll();
        assertEquals(1, thresholds.size());
        AlertThreshold stored = thresholds.get(0);
        assertEquals(existing.getId(), stored.getId());
        assertEquals(0, new BigDecimal("30").compareTo(stored.getMaxValue()));
        assertNull(stored.getDeletedAt());
        assertEquals(0, alertRepository.count());
    }

    private static MockHttpServletRequestBuilder asRole(MockHttpServletRequestBuilder builder, String role) {
        return builder
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Principal-Type", "user")
                .header("X-User-Id", UUID.nameUUIDFromBytes(("usr-" + role.toLowerCase())
                        .getBytes(StandardCharsets.UTF_8)).toString())
                .header("X-User-Roles", role)
                .header(OrganizationContext.ORGANIZATION_HEADER, TestOrganizations.ORGANIZATION_ID.toString());
    }

    private static AlertThreshold threshold() {
        AlertThreshold threshold = new AlertThreshold();
        threshold.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        threshold.setIndicator(AlertIndicator.FAILURE_RATE);
        threshold.setCourseId(COURSE);
        threshold.setMinValue(BigDecimal.ZERO);
        threshold.setMaxValue(new BigDecimal("30"));
        threshold.setEnabled(true);
        return threshold;
    }
}
