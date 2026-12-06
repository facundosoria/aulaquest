package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The 401/403 written by Spring Security use the common error body (US-9515
 * T04): {@code code}, {@code params}, {@code errors}, {@code request_id}, a
 * zoned {@code timestamp} and an escaped {@code instance}, while the slug,
 * title and detail stay as before.
 */
class SecurityProblemWriterTest {

    private static JsonNode write(String uri, String slug, HttpStatus status, MarketErrorCode code, String title,
                                  String detail, MockHttpServletResponse response) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", uri);
        request.addHeader("X-Request-Id", "req-42");
        SecurityConfig.writeProblem(request, response, slug, status, code, title, detail);
        return JsonMapper.builder().build().readTree(response.getContentAsString());
    }

    @Test
    @DisplayName("403 from the security chain carries FORBIDDEN, request_id and a zoned timestamp")
    void forbiddenUsesCommonBody() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        JsonNode body = write("/api/market/x", "access-denied", HttpStatus.FORBIDDEN, MarketErrorCode.FORBIDDEN,
                "Access denied", "You do not have permission for this operation.", response);

        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(response.getContentType()).startsWith("application/problem+json");
        assertThat(body.path("type").asString()).isEqualTo("https://tpi.utn.frc/errors/access-denied");
        assertThat(body.path("title").asString()).isEqualTo("Access denied");
        assertThat(body.path("code").asString()).isEqualTo("FORBIDDEN");
        assertThat(body.path("params").isObject()).isTrue();
        assertThat(body.path("errors").isArray()).isTrue();
        assertThat(body.path("request_id").asString()).isEqualTo("req-42");
        assertThat(body.path("timestamp").asString()).matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}Z");
    }

    @Test
    @DisplayName("The instance is JSON-escaped instead of concatenated into the body")
    void instanceIsEscaped() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        JsonNode body = write("/api/market/a\"b", "not-authenticated", HttpStatus.UNAUTHORIZED,
                MarketErrorCode.UNAUTHENTICATED, "Not authenticated",
                "The request does not contain validated identity headers.", response);

        assertThat(body.path("instance").asString()).isEqualTo("/api/market/a\"b");
        assertThat(body.path("code").asString()).isEqualTo("UNAUTHENTICATED");
    }
}
