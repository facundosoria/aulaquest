package ar.edu.utn.frc.tup.p4.common.web;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Integration tests for the RFC 9457 common error contract.
 */
@Tag("integration")
@SpringBootTest
@DisplayName("Integration tests for RFC 9457 Common Error Contract")
class ErrorContractIntegrationTest {

    @Autowired
    private WebApplicationContext context;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .apply(springSecurity())
                .build();
    }

    private MockHttpServletRequestBuilder asUser(MockHttpServletRequestBuilder builder, String role) {
        return builder
                .header("X-Principal-Type", "user")
                .header("X-User-Id", UUID.nameUUIDFromBytes(("usr-" + role.toLowerCase())
                        .getBytes(StandardCharsets.UTF_8)).toString())
                .header("X-User-Roles", role)
                .header(OrganizationContext.ORGANIZATION_HEADER, TestOrganizations.ORGANIZATION_ID.toString());
    }

    @Test
    @DisplayName("Request without identity headers answers 401 in ProblemDetail")
    void unauthenticatedRequest_withoutHeaders_returns401ProblemDetail() throws Exception {
        // GIVEN
        MockHttpServletRequestBuilder request = get("/api/backoffice/parameters");

        // WHEN / THEN
        mockMvc.perform(request)
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("about:blank"))
                .andExpect(jsonPath("$.title").value("Unauthorized"))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.detail").value("Missing or invalid credentials"))
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
                .andExpect(jsonPath("$.params").isMap())
                .andExpect(jsonPath("$.errors").isArray())
                .andExpect(jsonPath("$.timestamp").exists())
                .andExpect(jsonPath("$.error").value("Unauthorized"))
                .andExpect(jsonPath("$.message").value("Missing or invalid credentials"));
    }

    @Test
    @DisplayName("Request with insufficient role answers 403 in ProblemDetail")
    void forbiddenRequest_withStudentRole_returns403ProblemDetail() throws Exception {
        // GIVEN
        MockHttpServletRequestBuilder request = asUser(get("/api/backoffice/parameters"), "STUDENT");

        // WHEN / THEN
        mockMvc.perform(request)
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("about:blank"))
                .andExpect(jsonPath("$.title").value("Forbidden"))
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.detail").value("Access denied: insufficient permissions"))
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.params").isMap())
                .andExpect(jsonPath("$.errors").isArray())
                .andExpect(jsonPath("$.timestamp").exists())
                .andExpect(jsonPath("$.error").value("Forbidden"))
                .andExpect(jsonPath("$.message").value("Access denied: insufficient permissions"));
    }

    @Test
    @DisplayName("Request to nonexistent route answers 404 in ProblemDetail")
    void routeNotFound_nonexistentUrl_returns404ProblemDetail() throws Exception {
        // GIVEN
        MockHttpServletRequestBuilder request = asUser(get("/api/backoffice/nonexistent-route"), "ADMIN");

        // WHEN / THEN
        mockMvc.perform(request)
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("about:blank"))
                .andExpect(jsonPath("$.title").value("Not Found"))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.code").value("ROUTE_NOT_FOUND"))
                .andExpect(jsonPath("$.params").isMap())
                .andExpect(jsonPath("$.errors").isArray())
                .andExpect(jsonPath("$.timestamp").exists())
                .andExpect(jsonPath("$.error").value("Not Found"))
                .andExpect(jsonPath("$.message").value("Resource not found"));
    }

    @Test
    @DisplayName("Request with unsupported method answers 405 with Allow header")
    void methodNotAllowed_postOnPing_returns405WithAllowHeader() throws Exception {
        // GIVEN
        MockHttpServletRequestBuilder request = post("/ping");

        // WHEN / THEN
        mockMvc.perform(request)
                .andExpect(status().isMethodNotAllowed())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().exists(HttpHeaders.ALLOW))
                .andExpect(jsonPath("$.type").value("about:blank"))
                .andExpect(jsonPath("$.title").value("Method Not Allowed"))
                .andExpect(jsonPath("$.status").value(405))
                .andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"))
                .andExpect(jsonPath("$.params.method").value("POST"))
                .andExpect(jsonPath("$.errors").isArray())
                .andExpect(jsonPath("$.timestamp").exists());
    }

    @Test
    @DisplayName("Request with unsupported Content-Type answers 415 in ProblemDetail")
    void unsupportedMediaType_textPlain_returns415ProblemDetail() throws Exception {
        // GIVEN
        MockHttpServletRequestBuilder request = asUser(
                post("/api/backoffice/reports/alert-thresholds")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("test"),
                "ADMIN");

        // WHEN / THEN
        mockMvc.perform(request)
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("about:blank"))
                .andExpect(jsonPath("$.status").value(415))
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_MEDIA_TYPE"))
                .andExpect(jsonPath("$.error").value("Unsupported Media Type"))
                .andExpect(jsonPath("$.message").value("Content type is not supported"));
    }

    @Test
    @DisplayName("Request for nonexistent parameter answers 404 with BACKOFFICE_PARAMETER_NOT_FOUND and key param")
    void parameterNotFound_nonexistentKey_returns404ProblemDetailWithKeyParam() throws Exception {
        // GIVEN
        String key = "NONEXISTENT_KEY_123";
        MockHttpServletRequestBuilder request = asUser(
                get("/api/backoffice/parameters/" + key),
                "ADMIN");

        // WHEN / THEN
        mockMvc.perform(request)
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("about:blank"))
                .andExpect(jsonPath("$.title").value("Not Found"))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.code").value("BACKOFFICE_PARAMETER_NOT_FOUND"))
                .andExpect(jsonPath("$.params.key").value(key))
                .andExpect(jsonPath("$.error").value("Not Found"))
                .andExpect(jsonPath("$.message").value("Parameter not found with key: " + key));
    }

    @Test
    @DisplayName("Request for nonexistent export job answers 404 with BACKOFFICE_EXPORT_NOT_FOUND and jobId param")
    void exportJobNotFound_nonexistentJobId_returns404ProblemDetailWithJobIdParam() throws Exception {
        // GIVEN
        String jobId = "00000000-0000-0000-0000-000000000001";
        MockHttpServletRequestBuilder request = asUser(
                get("/api/backoffice/reports/exports/" + jobId),
                "ADMIN");

        // WHEN / THEN
        mockMvc.perform(request)
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.code").value("BACKOFFICE_EXPORT_NOT_FOUND"))
                .andExpect(jsonPath("$.params.jobId").value(jobId))
                .andExpect(jsonPath("$.error").value("Not Found"));
    }

    @Test
    @DisplayName("Dynamic report run with illegal grouping answers 400 with BACKOFFICE_REPORT_GROUPING_NOT_ALLOWED")
    void reportRun_illegalGrouping_returns400WithGroupingNotAllowedCode() throws Exception {
        // GIVEN
        String body = """
                {
                    "config": {
                        "metrics": ["SURVEY_RESPONSES"],
                        "group_by": ["CHALLENGE"]
                    }
                }
                """;
        MockHttpServletRequestBuilder request = asUser(
                post("/api/backoffice/reports/run")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body),
                "ADMIN");

        // WHEN / THEN
        mockMvc.perform(request)
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.code").value("BACKOFFICE_REPORT_GROUPING_NOT_ALLOWED"))
                .andExpect(jsonPath("$.params.metric").value("SURVEY_RESPONSES"))
                .andExpect(jsonPath("$.params.dimension").value("CHALLENGE"))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.message").value("Metric SURVEY_RESPONSES cannot be grouped by CHALLENGE"));
    }
}
