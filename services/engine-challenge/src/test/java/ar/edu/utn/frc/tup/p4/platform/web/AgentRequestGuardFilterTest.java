package ar.edu.utn.frc.tup.p4.platform.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import ar.edu.utn.frc.tup.p4.platform.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.platform.security.AgentContext;
import ar.edu.utn.frc.tup.p4.platform.security.GatewayPrincipal;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletRequest;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.slf4j.LoggerFactory;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.json.ProblemDetailJacksonMixin;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/** Verifies the second wall that rejects unsafe agent requests and leaves human requests untouched. */
class AgentRequestGuardFilterTest {

    private static final String BASE = "/api/engine-challenge";
    private static final String CHALLENGES = BASE + "/challenges";
    private static final String VALID_BODY = """
            {"title":"T","type":"THEORETICAL","difficulty":"BASIC","retries":1,
             "approval_threshold":60,"auto_publish":false}""";

    private final ObjectMapper mapper = JsonMapper.builder()
            .addMixIn(ProblemDetail.class, ProblemDetailJacksonMixin.class).build();
    private final FilterChain chain = mock(FilterChain.class);
    private final AgentRequestGuardFilter filter =
            new AgentRequestGuardFilter(new ProblemDetailsFactory(mapper), mapper, BASE);

    @AfterEach
    void clearAgentContext() {
        AgentContext.clear();
        SecurityContextHolder.clearContext();
    }

    private MockHttpServletRequest request(String method, String uri, String body, boolean agent) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, uri);
        if (agent) {
            AgentContext.set("claude-code");
            request.addHeader(IdentityHeaders.AGENT_CLIENT_ID, "claude-code");
            request.addHeader("Idempotency-Key", "key-12345678");
        }
        if (body != null) {
            request.setContentType("application/json");
            request.setContent(body.getBytes(StandardCharsets.UTF_8));
        }
        return request;
    }

    private MockHttpServletResponse run(MockHttpServletRequest request) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, chain);
        return response;
    }

    private List<String> errorCodes(MockHttpServletResponse response) throws Exception {
        JsonNode errors = mapper.readTree(response.getContentAsString()).get("errors");
        return errors.valueStream().map(e -> e.get("code").asString()).toList();
    }

    @Test
    void acceptsAnAgentDraftCreationAndReplaysTheExactBody() throws Exception {
        MockHttpServletRequest request = request("POST", CHALLENGES, VALID_BODY, true);

        MockHttpServletResponse response = run(request);

        ArgumentCaptor<ServletRequest> forwarded = ArgumentCaptor.forClass(ServletRequest.class);
        verify(chain).doFilter(forwarded.capture(), any());
        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(forwarded.getValue().getInputStream().readAllBytes())
                .isEqualTo(VALID_BODY.getBytes(StandardCharsets.UTF_8));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "{\"type\":\"THEORETICAL\"}|agent.auto_publish_must_be_false",
        "{\"type\":\"THEORETICAL\",\"auto_publish\":null}|agent.auto_publish_must_be_false",
        "{\"type\":\"THEORETICAL\",\"auto_publish\":true}|agent.auto_publish_must_be_false",
        "{\"type\":\"THEORETICAL\",\"auto_publish\":\"false\"}|agent.auto_publish_must_be_false",
        "{\"type\":\"PRACTICAL\",\"auto_publish\":false}|agent.type_not_allowed",
        "{\"type\":\" practical \",\"auto_publish\":false}|agent.type_not_allowed",
        "{\"auto_publish\":false}|agent.type_not_allowed",
        "{\"type\":7,\"auto_publish\":false}|agent.type_not_allowed",
    })
    void rejectsUnsafeAgentCreationBodies(String body, String code) throws Exception {
        MockHttpServletResponse response = run(request("POST", CHALLENGES, body, true));

        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(response.getContentType()).startsWith("application/problem+json");
        assertThat(errorCodes(response)).contains(code);
        verify(chain, never()).doFilter(any(), any());
    }

    @Test
    void reportsEveryViolationAtOnce() throws Exception {
        MockHttpServletResponse response = run(request("POST", CHALLENGES,
                "{\"type\":\"PRACTICAL\",\"auto_publish\":true}", true));

        assertThat(errorCodes(response))
                .containsExactlyInAnyOrder("agent.auto_publish_must_be_false", "agent.type_not_allowed");
        JsonNode body = mapper.readTree(response.getContentAsString());
        assertThat(body.get("type").asString()).endsWith("/agent-request-rejected");
        assertThat(body.get("errors").get(0).get("field").asString()).isNotBlank();
    }

    @ParameterizedTest
    @ValueSource(strings = {"not json", "[]", "plain", ""})
    void rejectsUnreadableAgentBodiesInsteadOfGuessing(String body) throws Exception {
        MockHttpServletResponse response = run(request("POST", CHALLENGES, body, true));

        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(errorCodes(response)).containsExactly("agent.body_invalid");
        verify(chain, never()).doFilter(any(), any());
    }

    @Test
    void answersAnOversizedAgentBodyWithPayloadTooLargeAndADistinctCode() throws Exception {
        byte[] oversized = new byte[1_048_577];
        Arrays.fill(oversized, (byte) ' ');
        MockHttpServletRequest request = request("POST", CHALLENGES, null, true);
        request.setContentType("application/json");
        request.setContent(oversized);

        MockHttpServletResponse response = run(request);

        assertThat(response.getStatus()).isEqualTo(413);
        assertThat(response.getContentType()).startsWith("application/problem+json");
        assertThat(errorCodes(response)).containsExactly("agent.body_too_large");
        verify(chain, never()).doFilter(any(), any());
    }

    @Test
    void acceptsABodyOfExactlyTheLimit() throws Exception {
        byte[] padded = new byte[1_048_576];
        Arrays.fill(padded, (byte) ' ');
        byte[] json = VALID_BODY.getBytes(StandardCharsets.UTF_8);
        System.arraycopy(json, 0, padded, 0, json.length);
        MockHttpServletRequest request = request("POST", CHALLENGES, null, true);
        request.setContentType("application/json");
        request.setContent(padded);

        MockHttpServletResponse response = run(request);

        assertThat(response.getStatus()).isEqualTo(200);
        verify(chain).doFilter(any(), any());
    }

    @Test
    void requiresAnIdempotencyKeyForAgentCreation() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", CHALLENGES);
        AgentContext.set("claude-code");
        request.addHeader(IdentityHeaders.AGENT_CLIENT_ID, "claude-code");
        request.setContent(VALID_BODY.getBytes(StandardCharsets.UTF_8));

        MockHttpServletResponse response = run(request);

        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(errorCodes(response)).containsExactly("agent.idempotency_key_required");
        verify(chain, never()).doFilter(any(), any());
    }

    @ParameterizedTest
    @CsvSource({
        "GET,/challenges",
        "GET,/challenges/authoring-parameters",
        "GET,/challenges/0b1c2d3e-0000-4000-8000-000000000001",
        "GET,/challenges/0b1c2d3e-0000-4000-8000-000000000001/summary",
        "GET,/challenges/0b1c2d3e-0000-4000-8000-000000000001/versiones",
        "GET,/challenges/0b1c2d3e-0000-4000-8000-000000000001/versiones/3",
        "GET,/courses/0b1c2d3e-0000-4000-8000-000000000001/grades/summary",
    })
    void letsTheAllowedAgentReadsThrough(String method, String path) throws Exception {
        MockHttpServletResponse response = run(request(method, BASE + path, null, true));

        assertThat(response.getStatus()).isEqualTo(200);
        verify(chain).doFilter(any(), any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"student_ids", "studentIds", "STUDENT_IDS", "student-ids", "student_id"})
    void rejectsAGradeSummaryNarrowedToStudents(String parameter) throws Exception {
        MockHttpServletRequest request = request("GET",
                BASE + "/courses/0b1c2d3e-0000-4000-8000-000000000001/grades/summary", null, true);
        request.addParameter(parameter, "0b1c2d3e-0000-4000-8000-000000000002");
        request.addParameter("challenge_ids", "0b1c2d3e-0000-4000-8000-000000000003");

        MockHttpServletResponse response = run(request);

        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(errorCodes(response)).containsExactly("agent.student_scope_not_allowed");
        verify(chain, never()).doFilter(any(), any());
    }

    @Test
    void rejectsAnEmptyStudentScopeToo() throws Exception {
        MockHttpServletRequest request = request("GET",
                BASE + "/courses/0b1c2d3e-0000-4000-8000-000000000001/grades/summary", null, true);
        request.addParameter("student_ids", "");

        assertThat(run(request).getStatus()).isEqualTo(400);
    }

    @Test
    void letsAGradeSummaryNarrowedToChallengesThrough() throws Exception {
        MockHttpServletRequest request = request("GET",
                BASE + "/courses/0b1c2d3e-0000-4000-8000-000000000001/grades/summary", null, true);
        request.addParameter("challenge_ids", "0b1c2d3e-0000-4000-8000-000000000003");
        request.addParameter("approval_threshold", "60");

        assertThat(run(request).getStatus()).isEqualTo(200);
        verify(chain).doFilter(any(), any());
    }

    @Test
    void leavesAHumanGradeSummaryWithStudentsUntouched() throws Exception {
        MockHttpServletRequest request = request("GET",
                BASE + "/courses/0b1c2d3e-0000-4000-8000-000000000001/grades/summary", null, false);
        request.addParameter("student_ids", "0b1c2d3e-0000-4000-8000-000000000002");

        run(request);

        verify(chain).doFilter(eq(request), any());
    }

    @ParameterizedTest
    @CsvSource({
        "PATCH,/challenges/abc/estado",
        "PUT,/challenges/abc",
        "DELETE,/challenges/abc",
        "POST,/challenges/abc/publication/freeze",
        "PUT,/challenges/abc/sharing",
        "PUT,/challenges/abc/sharing/visibility",
        "DELETE,/challenges/abc/sharing",
        "POST,/challenges/marketplace/abc/copy",
        "POST,/challenges/abc/intentos/def/reversion",
        "GET,/challenges/0b1c2d3e-0000-4000-8000-000000000001/versiones/abc",
        "GET,/challenges/0b1c2d3e-0000-4000-8000-000000000001/theoretical-authoring-context",
        "GET,/challenges/0b1c2d3e-0000-4000-8000-000000000001/opening",
        "GET,/challenges/0b1c2d3e-0000-4000-8000-000000000001/intentos",
        "GET,/challenges/abc/practical-authoring-context",
        "POST,/challenges/catalog/lookup",
        "POST,/challenges/",
        "POST,/challenges/;x=1",
        "POST,/challenges/..%2Fchallenges",
        "GET,/challenges//abc",
        "PUT,/challenges",
        "GET,/attempts/abc",
        "POST,/attempts/abc/ai-evaluation",
        "GET,/courses/0b1c2d3e-0000-4000-8000-000000000001/grades",
        "GET,/courses/0b1c2d3e-0000-4000-8000-000000000001/grades/matrix",
        "GET,/courses/abc/grades/summary",
    })
    void deniesEverythingElseWithForbidden(String method, String path) throws Exception {
        MockHttpServletResponse response = run(request(method, BASE + path, VALID_BODY, true));

        assertThat(response.getStatus()).isEqualTo(403);
        JsonNode body = mapper.readTree(response.getContentAsString());
        assertThat(body.get("type").asString()).endsWith("/access-denied");
        verify(chain, never()).doFilter(any(), any());
    }

    @Test
    void doesNotTouchRequestsWithoutTheAgentHeader() throws Exception {
        MockHttpServletRequest publish = request("PATCH", CHALLENGES + "/abc/estado",
                "{\"status\":\"PUBLISHED\"}", false);
        MockHttpServletRequest unsafeCreate = request("POST", CHALLENGES,
                "{\"type\":\"PRACTICAL\",\"auto_publish\":true}", false);

        run(publish);
        run(unsafeCreate);

        verify(chain).doFilter(eq(publish), any());
        verify(chain).doFilter(eq(unsafeCreate), any());
    }

    @Test
    void guardsARequestCarryingTheHeaderEvenWhenTheIdentityFilterHasNotRun() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("PATCH", CHALLENGES + "/abc/estado");
        request.addHeader(IdentityHeaders.AGENT_CLIENT_ID, "claude-code");

        MockHttpServletResponse response = run(request);

        assertThat(AgentContext.isAgent()).isFalse();
        assertThat(response.getStatus()).isEqualTo(403);
        verify(chain, never()).doFilter(any(), any());
    }

    @Test
    void decidesByTheHeaderAndNotByAStaleAgentContext() throws Exception {
        MockHttpServletRequest publish = new MockHttpServletRequest("PATCH", CHALLENGES + "/abc/estado");
        AgentContext.set("claude-code");

        MockHttpServletResponse response = run(publish);

        assertThat(response.getStatus()).isEqualTo(200);
        verify(chain).doFilter(eq(publish), any());
    }

    @Test
    void logsTheAgentClientAndTheAuthenticatedPersonOnEveryRejection() throws Exception {
        String userId = UUID.randomUUID().toString();
        UsernamePasswordAuthenticationToken authentication =
                UsernamePasswordAuthenticationToken.authenticated(userId, null, List.of());
        authentication.setDetails(GatewayPrincipal.user(null));
        SecurityContextHolder.getContext().setAuthentication(authentication);
        Logger logger = (Logger) LoggerFactory.getLogger(AgentRequestGuardFilter.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            run(request("PATCH", CHALLENGES + "/abc/estado", "{}", true));
            run(request("POST", CHALLENGES, "{\"type\":\"PRACTICAL\",\"auto_publish\":true}", true));
        } finally {
            logger.detachAppender(appender);
        }

        List<String> messages = appender.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
        assertThat(messages).hasSize(2);
        assertThat(messages.get(0)).startsWith("AGENT_ROUTE_DENIED");
        assertThat(messages.get(1)).startsWith("AGENT_REQUEST_REJECTED");
        assertThat(messages).allSatisfy(message -> assertThat(message)
                .contains("clientId=claude-code", "userId=" + userId)
                .doesNotContain("PRACTICAL"));
    }

    @Test
    void treatsABlankHeaderAsAnAgentRequestAndFailsClosed() throws Exception {
        MockHttpServletRequest request = request("PATCH", CHALLENGES + "/abc/estado", "{}", false);
        request.addHeader(IdentityHeaders.AGENT_CLIENT_ID, "");

        MockHttpServletResponse response = run(request);

        assertThat(response.getStatus()).isEqualTo(403);
    }
}
