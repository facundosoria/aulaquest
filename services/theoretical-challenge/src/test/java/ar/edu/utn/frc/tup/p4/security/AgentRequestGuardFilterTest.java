package ar.edu.utn.frc.tup.p4.security;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletRequest;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/** The agent second wall on Theoretical: closed route list, no recalculation, human requests untouched. */
class AgentRequestGuardFilterTest {

    private static final String BASE = "/api/theoretical-challenge";
    private static final String UUID_1 = "11111111-1111-1111-1111-111111111111";
    private static final String COMPOSE = "{\"challenge_id\":\"" + UUID_1 + "\",\"items\":[]}";

    private final JsonMapper mapper = JsonMapper.builder().build();
    private final FilterChain chain = mock(FilterChain.class);
    private final AgentRequestGuardFilter filter = new AgentRequestGuardFilter(mapper,
            Clock.fixed(Instant.parse("2026-11-18T12:00:00Z"), ZoneOffset.UTC), BASE);

    @AfterEach
    void clearAgentContext() {
        AgentContext.clear();
    }

    private MockHttpServletRequest request(final String method, final String path, final String body,
                                           final boolean agent) {
        final MockHttpServletRequest request = new MockHttpServletRequest(method, BASE + path);
        if (agent) {
            AgentContext.set("claude-code");
        }
        if (body != null) {
            request.setContentType("application/json");
            request.setContent(body.getBytes(StandardCharsets.UTF_8));
        }
        return request;
    }

    private MockHttpServletResponse run(final MockHttpServletRequest request) throws Exception {
        final MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, chain);
        return response;
    }

    @ParameterizedTest
    @CsvSource({
        "GET,/courses/" + UUID_1 + "/quiz-draft", "PUT,/courses/" + UUID_1 + "/quiz-draft",
        "GET,/items", "GET,/items/42", "GET,/item-categories", "GET,/contents",
        "GET,/contents/by-challenge/" + UUID_1, "GET,/contents/" + UUID_1 + "/teacher-view",
        "GET,/courses/" + UUID_1 + "/summary",
    })
    void letsTheAllowedRoutesThrough(final String method, final String path) throws Exception {
        final MockHttpServletResponse response = run(request(method, path, "{}", true));

        assertThat(response.getStatus()).isEqualTo(200);
        verify(chain).doFilter(any(), any());
    }

    @ParameterizedTest
    @CsvSource({
        "DELETE,/courses/" + UUID_1 + "/quiz-draft", "PUT,/contents/" + UUID_1, "PUT,/contents/" + UUID_1 + "/points",
        "POST,/contents/" + UUID_1 + "/restore", "PUT,/contents/" + UUID_1 + "/audience",
        "PUT,/items/42", "DELETE,/items/42", "POST,/items/42/impact", "PUT,/item-categories/3",
        "DELETE,/item-categories/3", "POST,/evaluations", "PATCH,/corrections/integrity/5",
        "GET,/contents/" + UUID_1 + "/attempts", "GET,/attempts/5", "POST,/imports", "GET,/export",
        "GET,/marketplace", "PUT,/sharing", "POST,/copy", "GET,/courses/" + UUID_1 + "/saved-rubrics",
        "GET,/items/abc", "GET,/items/", "GET,/contents//teacher-view", "GET,/contents/a%2Fb/teacher-view",
        "GET,/contents/a;b/teacher-view", "GET,/items/99999999999999999999", "GET,/courses/me/quiz-draft",
        "GET,/courses/me/summary", "GET,/corrections/pending", "GET,/corrections/pending/count",
    })
    void deniesEverythingElseWithForbidden(final String method, final String path) throws Exception {
        final MockHttpServletResponse response = run(request(method, path, COMPOSE, true));

        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(response.getContentType()).startsWith("application/problem+json");
        verify(chain, never()).doFilter(any(), any());
    }

    @Test
    void deniesAPathOutsideThePrivatePrefix() throws Exception {
        final MockHttpServletRequest request = new MockHttpServletRequest("GET", "/other/items");
        AgentContext.set("claude-code");

        assertThat(run(request).getStatus()).isEqualTo(403);
    }

    @Test
    void acceptsAComposeAndAnItemCreationAndReplaysTheBody() throws Exception {
        final MockHttpServletRequest compose = request("POST", "/contents", COMPOSE, true);
        compose.addHeader("Idempotency-Key", "mcp-1");
        final MockHttpServletRequest item = request("POST", "/items",
                "{\"statement\":\"x\",\"recalculation_confirmed\":false}", true);

        assertThat(run(compose).getStatus()).isEqualTo(200);
        assertThat(run(item).getStatus()).isEqualTo(200);

        final ArgumentCaptor<ServletRequest> forwarded = ArgumentCaptor.forClass(ServletRequest.class);
        verify(chain, org.mockito.Mockito.times(2)).doFilter(forwarded.capture(), any());
        assertThat(forwarded.getAllValues().get(0).getInputStream().readAllBytes())
                .isEqualTo(COMPOSE.getBytes(StandardCharsets.UTF_8));
    }

    @ParameterizedTest
    @ValueSource(strings = {"true", "\"true\"", "1", "{}"})
    void rejectsRecalculationConfirmed(final String value) throws Exception {
        for (final String path : new String[] {"/contents", "/items"}) {
            final MockHttpServletResponse response = run(request("POST", path,
                    "{\"challenge_id\":\"" + UUID_1 + "\",\"recalculation_confirmed\":" + value + "}", true));

            assertThat(response.getStatus()).isEqualTo(400);
            final JsonNode body = mapper.readTree(response.getContentAsString());
            assertThat(body.get("type").asString()).endsWith("/agent-request-rejected");
            assertThat(body.get("errors").get(0).get("field").asString()).isEqualTo("recalculation_confirmed");
            assertThat(body.get("errors").get(0).get("code").asString())
                    .isEqualTo("agent.recalculation_not_allowed");
        }
        verify(chain, never()).doFilter(any(), any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " "})
    void rejectsACompositionWithoutAnIdempotencyKey(final String key) throws Exception {
        final MockHttpServletRequest compose = request("POST", "/contents", COMPOSE, true);
        if (!key.isEmpty()) {
            compose.addHeader("Idempotency-Key", key);
        }

        final MockHttpServletResponse response = run(compose);

        assertThat(response.getStatus()).isEqualTo(400);
        final JsonNode error = mapper.readTree(response.getContentAsString()).get("errors").get(0);
        assertThat(error.get("field").asString()).isEqualTo("Idempotency-Key");
        assertThat(error.get("code").asString()).isEqualTo("agent.idempotency_key_required");
        verify(chain, never()).doFilter(any(), any());
    }

    @Test
    void keepsItemCreationWorkingWithoutAnIdempotencyKey() throws Exception {
        assertThat(run(request("POST", "/items", "{\"statement\":\"x\"}", true)).getStatus()).isEqualTo(200);
        verify(chain).doFilter(any(), any());
    }

    @Test
    void leavesAHumanCompositionWithoutAnIdempotencyKeyUntouched() throws Exception {
        final MockHttpServletRequest compose = request("POST", "/contents", COMPOSE, false);

        run(compose);

        verify(chain).doFilter(eq(compose), any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"not json", "[]", ""})
    void rejectsUnreadableBodies(final String body) throws Exception {
        final MockHttpServletResponse response = run(request("POST", "/contents", body, true));

        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(mapper.readTree(response.getContentAsString()).get("errors").get(0).get("code").asString())
                .isEqualTo("agent.body_invalid");
    }

    @Test
    void leavesRequestsWithoutTheAgentHeaderUntouched() throws Exception {
        final MockHttpServletRequest points = request("PUT", "/contents/" + UUID_1 + "/points", "{}", false);
        final MockHttpServletRequest recalc = request("POST", "/items", "{\"recalculation_confirmed\":true}", false);

        run(points);
        run(recalc);

        verify(chain).doFilter(eq(points), any());
        verify(chain).doFilter(eq(recalc), any());
    }

    @Test
    void aBlankAgentHeaderStillCountsAsAnAgentRequest() throws Exception {
        final MockHttpServletRequest request = request("PUT", "/contents/" + UUID_1 + "/points", "{}", false);
        AgentContext.set("");

        assertThat(run(request).getStatus()).isEqualTo(403);
    }

    @Test
    void deniesFromTheHeaderAloneWhenTheAgentContextIsEmpty() throws Exception {
        // Pins the fail-closed path: the guard does not depend on an earlier filter having filled AgentContext.
        final MockHttpServletRequest request = request("PUT", "/contents/" + UUID_1 + "/points", "{}", false);
        request.addHeader(IdentityHeaders.AGENT_CLIENT_ID, "claude-code");

        assertThat(AgentContext.isAgent()).isFalse();
        assertThat(run(request).getStatus()).isEqualTo(403);
        verify(chain, never()).doFilter(any(), any());
    }

    @Test
    void aBlankAgentHeaderAloneStillCountsAsAnAgentRequest() throws Exception {
        final MockHttpServletRequest request = request("PUT", "/contents/" + UUID_1 + "/points", "{}", false);
        request.addHeader(IdentityHeaders.AGENT_CLIENT_ID, "");

        assertThat(run(request).getStatus()).isEqualTo(403);
    }
}
