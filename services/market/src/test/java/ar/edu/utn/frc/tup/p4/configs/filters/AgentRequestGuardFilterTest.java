package ar.edu.utn.frc.tup.p4.configs.filters;

import ar.edu.utn.frc.tup.p4.configs.AgentGuardProperties;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.entities.BaseTemplateEntity;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.exceptions.ProfessorNotAssignedToCourseException;
import ar.edu.utn.frc.tup.p4.exceptions.ProfessorReadOnlyException;
import ar.edu.utn.frc.tup.p4.models.enums.CourseAccessLevel;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.BaseTemplateRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.services.CourseMembershipService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit tests of the agent guard of Mercado: the closed route list, the cohort
 * membership check, and the draft body rules with their limits.
 */
class AgentRequestGuardFilterTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String COURSE = "3c9d2f1e-6a4b-4c8d-9e0f-1a2b3c4d5e6f";
    private static final String ORG = "11111111-1111-1111-1111-111111111111";
    private static final String TEACHER = "b76ec63a-7200-57be-8d2b-3e8f7943ab96";
    private static final String BASE = "/api/market/courses/" + COURSE;

    private CourseMembershipService memberships;
    private BaseTemplateRepository templates;
    private CourseCatalogOfferRepository offers;
    private AgentRequestGuardFilter filter;
    private FilterChain chain;

    @BeforeEach
    void setUp() {
        memberships = mock(CourseMembershipService.class);
        templates = mock(BaseTemplateRepository.class);
        offers = mock(CourseCatalogOfferRepository.class);
        chain = mock(FilterChain.class);
        AgentGuardProperties properties = new AgentGuardProperties();
        filter = new AgentRequestGuardFilter(new AgentDraftRules(properties, templates, offers), memberships,
                properties, "/api/market");
        template("tpl-shield-base", ItemType.SHIELD);
        template("tpl-life-potion", ItemType.LIFE);
        template("tpl-boost-xp", ItemType.BOOST_XP);
        template("tpl-boost-coins", ItemType.BOOST_COINS);
        template("tpl-ai-credits", ItemType.AI_CREDITS);
        offer(7L, ItemType.SHIELD);
        offer(8L, ItemType.AI_CREDITS);
        offer(9L, ItemType.BOOST_COINS);
    }

    private void template(String id, ItemType type) {
        when(templates.findByTemplateIdAndActiveTrueAndDeletedFalse(id))
                .thenReturn(Optional.of(BaseTemplateEntity.builder().templateId(id).itemType(type).build()));
    }

    private void offer(long id, ItemType type) {
        when(offers.findIncludingLegacyByIdAndCourseId(UUID.fromString(ORG), id, COURSE))
                .thenReturn(Optional.of(CourseCatalogOfferEntity.builder().id(id).itemType(type).build()));
    }

    private static MockHttpServletRequest agent(String method, String uri, String body) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, uri);
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "user");
        request.addHeader(IdentityHeaders.USER_ID, TEACHER);
        request.addHeader(IdentityHeaders.USER_ROLES, "PROFESSOR");
        request.addHeader(IdentityHeaders.ORGANIZATION_ID, ORG);
        request.addHeader(AgentRequestGuardFilter.AGENT_CLIENT_ID, "mcp-client");
        request.addHeader(AgentRequestGuardFilter.AGENT_SCOPES, "agent.draft,agent.read");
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

    private JsonNode forwardedBody() throws Exception {
        ArgumentCaptor<ServletRequest> forwarded = ArgumentCaptor.forClass(ServletRequest.class);
        verify(chain).doFilter(forwarded.capture(), any());
        HttpServletRequest request = (HttpServletRequest) forwarded.getValue();
        byte[] bytes = request.getInputStream().readAllBytes();
        assertThat(request.getContentLength()).isEqualTo(bytes.length);
        return JSON.readTree(bytes);
    }

    private static List<String> codes(MockHttpServletResponse response) throws Exception {
        List<String> codes = new ArrayList<>();
        JSON.readTree(response.getContentAsString()).path("errors")
                .forEach(e -> codes.add(e.path("field").asString() + ":" + e.path("code").asString()));
        return codes;
    }

    private MockHttpServletResponse rejected(String uri, String body) throws Exception {
        MockHttpServletResponse response = run(agent("POST", uri, body));
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(400);
        assertThat(response.getContentType()).contains("application/problem+json");
        assertThat(JSON.readTree(response.getContentAsString()).path("type").asString())
                .isEqualTo("https://tpi.utn.frc/errors/agent-request-rejected");
        verify(chain, never()).doFilter(any(), any());
        return response;
    }

    private static String validOffer() {
        return """
                {"template_id":"tpl-shield-base","item_type":"SHIELD","custom_name":"Escudo del parcial",
                 "custom_description":"Absorbe un intento fallido","coin_price":400,"total_stock":20,
                 "configuration":{"charges":2,"applicable_challenges":"ALL","usable_in_exams":false}}
                """;
    }

    private static String validChest() {
        return """
                {"name":"Cofre de bronce","description":"Premios del parcial","coin_price":150,
                 "purchase_limit":{"max_per_student":2,"period":"WEEK"},
                 "prizes":[{"source_offer_id":7,"rarity":"COMMON"},{"reward_kind":"ITEM","source_offer_id":7}]}
                """;
    }

    private static String validGoal() {
        return """
                {"title":"Escudo para todos","benefit_type":"ITEM","target_amount":3000,"contribution_mode":"FREE",
                 "min_contribution":10,"max_per_student":200,"closes_at":"2026-12-20T23:59:00",
                 "reward_item":{"template_id":"tpl-shield-base","item_type":"SHIELD","custom_name":"Escudo grupal",
                   "custom_description":"Un escudo","configuration":{"charges":1}}}
                """;
    }

    private static String validAuction() {
        return """
                {"mode":"VISIBLE","lot":{"template_id":"tpl-shield-base","name":"Escudo subastado"},
                 "duration_minutes":120,"final_phase_minutes":30,"min_increment":5,"base_amount":100}
                """;
    }

    @Nested
    @DisplayName("Routes")
    class Routes {

        @Test
        @DisplayName("A request without the agent header is a human one and passes untouched")
        void humanRequestsAreUntouched() throws Exception {
            MockHttpServletRequest request = new MockHttpServletRequest("POST",
                    BASE + "/chests/1/publish");
            MockHttpServletResponse response = run(request);

            verify(chain).doFilter(request, response);
            verifyNoInteractions(memberships);
        }

        @ParameterizedTest(name = "{0} {1}")
        @CsvSource({
            "POST, /courses/" + COURSE + "/chests/1/publish",
            "POST, /courses/" + COURSE + "/chests/1/deactivate",
            "PUT, /courses/" + COURSE + "/chests/1",
            "DELETE, /courses/" + COURSE + "/chests/1",
            "PATCH, /courses/" + COURSE + "/catalog/manage/1",
            "GET, /courses/" + COURSE + "/catalog/manage/1",
            "POST, /courses/" + COURSE + "/goals/1/publish",
            "POST, /courses/" + COURSE + "/goals/1/cancel",
            "PATCH, /courses/" + COURSE + "/goals/1",
            "GET, /courses/" + COURSE + "/goals/1/contributors",
            "POST, /courses/" + COURSE + "/auctions",
            "PATCH, /courses/" + COURSE + "/auctions/" + COURSE,
            "POST, /courses/" + COURSE + "/auctions/" + COURSE + "/schedule",
            "POST, /courses/" + COURSE + "/auctions/" + COURSE + "/open",
            "GET, /courses/" + COURSE + "/auctions/manage",
            "GET, /courses/" + COURSE + "/auctions/" + COURSE + "/bids",
            "GET, /courses/" + COURSE + "/sales/history",
            "POST, /orders",
            "GET, /courses/COURSE_PROG4_2026/chests",
            "GET, /courses/" + COURSE + "/chests/",
            "POST, /templates",
            "GET, /public/ping"
        })
        @DisplayName("Every route outside the agent surface is forbidden before any membership call")
        void deniedRoutes(String method, String path) throws Exception {
            MockHttpServletResponse response = run(agent(method, "/api/market" + path, "{}"));

            assertThat(response.getStatus()).isEqualTo(403);
            JsonNode body = JSON.readTree(response.getContentAsString());
            assertThat(body.path("code").asString()).isEqualTo("FORBIDDEN");
            assertThat(body.path("detail").asString()).isEqualTo(AgentRequestGuardFilter.DENIED_DETAIL);
            verify(chain, never()).doFilter(any(), any());
            verifyNoInteractions(memberships);
        }

        @ParameterizedTest(name = "{0} {1}")
        @CsvSource({
            "GET, /templates",
            "GET, /courses/" + COURSE + "/catalog/manage",
            "GET, /courses/" + COURSE + "/chests",
            "GET, /courses/" + COURSE + "/goals",
            "GET, /courses/" + COURSE + "/auctions/drafts",
            "POST, /courses/" + COURSE + "/catalog/manage",
            "POST, /courses/" + COURSE + "/chests",
            "POST, /courses/" + COURSE + "/goals",
            "POST, /courses/" + COURSE + "/auctions/drafts",
            "POST, /courses/" + COURSE + "/chests/1/publish",
            "PATCH, /courses/" + COURSE + "/catalog/manage/1",
            "DELETE, /courses/" + COURSE + "/goals/1",
            "POST, /courses/" + COURSE + "/auctions",
            "POST, /orders",
            "POST, /templates"
        })
        @DisplayName("Without the agent header every route, inside or outside the agent surface, passes untouched")
        void humanRequestsPassOnEveryRoute(String method, String path) throws Exception {
            MockHttpServletRequest request = new MockHttpServletRequest(method, "/api/market" + path);
            request.setContentType("text/plain");
            request.setContent("not json".getBytes(StandardCharsets.UTF_8));
            MockHttpServletResponse response = run(request);

            verify(chain).doFilter(request, response);
            assertThat(response.getStatus()).isEqualTo(200);
            verifyNoInteractions(memberships, templates, offers);
        }

        @ParameterizedTest(name = "{0} {1}")
        @CsvSource(delimiter = '|', value = {
            "GET|/api/market/courses/" + COURSE + "/chests;jsessionid=abc",
            "GET|/api/market/courses/" + COURSE + ";x=1/chests",
            "GET|/api/market//courses/" + COURSE + "/chests",
            "GET|/api/market/courses//" + COURSE + "/chests",
            "GET|/api/market/courses/" + COURSE + "//chests",
            "GET|/api/market/courses/" + COURSE + "/chests/.",
            "GET|/api/market/courses/" + COURSE + "/../chests",
            "GET|/api/market/courses/" + COURSE + "%2Fchests",
            "GET|/api/market/courses/%33c9d2f1e-6a4b-4c8d-9e0f-1a2b3c4d5e6f/chests",
            "GET|/api/market/courses/" + COURSE + "/Chests",
            "GET|/api/market/templates/",
            "GET|/api/market/templates;a=b",
            "HEAD|/api/market/courses/" + COURSE + "/chests",
            "OPTIONS|/api/market/courses/" + COURSE + "/chests",
            "HEAD|/api/market/templates",
            "TRACE|/api/market/templates",
            "GET|/api/marketing/templates",
            "GET|/api/market"
        })
        @DisplayName("Variants of an allowed route that are not the exact route stay denied")
        void routeVariantsStayDenied(String method, String uri) throws Exception {
            MockHttpServletResponse response = run(agent(method, uri, null));

            assertThat(response.getStatus()).isEqualTo(403);
            verify(chain, never()).doFilter(any(), any());
            verifyNoInteractions(memberships);
        }

        @Test
        @DisplayName("An uppercase cohort UUID is a canonical id and is accepted, with the id as sent")
        void uppercaseUuidIsAccepted() throws Exception {
            MockHttpServletRequest request = agent("GET",
                    "/api/market/courses/" + COURSE.toUpperCase(java.util.Locale.ROOT) + "/chests", null);
            MockHttpServletResponse response = run(request);

            verify(memberships).requireProfessor(COURSE.toUpperCase(java.util.Locale.ROOT), TEACHER,
                    CourseAccessLevel.READ);
            verify(chain).doFilter(request, response);
        }

        @Test
        @DisplayName("A blank agent header still marks an agent request")
        void blankHeaderIsAnAgent() throws Exception {
            MockHttpServletRequest request = new MockHttpServletRequest("DELETE", BASE + "/goals/1");
            request.addHeader(AgentRequestGuardFilter.AGENT_CLIENT_ID, "");

            assertThat(run(request).getStatus()).isEqualTo(403);
            verify(chain, never()).doFilter(any(), any());
        }

        @ParameterizedTest
        @ValueSource(strings = {"/catalog/manage", "/chests", "/goals", "/auctions/drafts"})
        @DisplayName("The cohort reads pass for a professor of the cohort, checked with read access")
        void readsOfATaughtCohortPass(String suffix) throws Exception {
            MockHttpServletRequest request = agent("GET", BASE + suffix, null);
            MockHttpServletResponse response = run(request);

            verify(memberships).requireProfessor(COURSE, TEACHER, CourseAccessLevel.READ);
            verify(chain).doFilter(request, response);
        }

        @Test
        @DisplayName("The base templates are readable without a cohort")
        void templatesAreReadable() throws Exception {
            MockHttpServletRequest request = agent("GET", "/api/market/templates", null);
            MockHttpServletResponse response = run(request);

            verify(chain).doFilter(request, response);
            verifyNoInteractions(memberships);
        }
    }

    @Nested
    @DisplayName("Cohort membership")
    class Membership {

        @Test
        @DisplayName("A cohort the professor does not teach is answered 404, never 403")
        void anotherProfessorsCohortIsNotFound() throws Exception {
            doThrow(new ProfessorNotAssignedToCourseException("no")).when(memberships)
                    .requireProfessor(anyString(), anyString(), any());

            MockHttpServletResponse response = run(agent("POST", BASE + "/chests", validChest()));

            assertThat(response.getStatus()).isEqualTo(404);
            assertThat(codes(response)).containsExactly("course_id:agent.cohort_not_found");
            verify(chain, never()).doFilter(any(), any());
            verifyNoInteractions(offers);
        }

        @Test
        @DisplayName("A read-only professor cannot create drafts")
        void readOnlyProfessorCannotCreate() throws Exception {
            doThrow(new ProfessorReadOnlyException("ro")).when(memberships)
                    .requireProfessor(COURSE, TEACHER, CourseAccessLevel.WRITE);

            MockHttpServletResponse response = run(agent("POST", BASE + "/catalog/manage", validOffer()));

            assertThat(response.getStatus()).isEqualTo(403);
            assertThat(codes(response)).containsExactly("course_id:agent.cohort_read_only");
        }

        @Test
        @DisplayName("Without a decision from Cursos the guard fails closed with 503")
        void unavailableCoursesFailsClosed() throws Exception {
            doThrow(new CourseServiceUnavailableException()).when(memberships)
                    .requireProfessor(anyString(), anyString(), any());

            MockHttpServletResponse response = run(agent("GET", BASE + "/goals", null));

            assertThat(response.getStatus()).isEqualTo(503);
            assertThat(response.getHeader("Retry-After")).isEqualTo("5");
            assertThat(codes(response)).containsExactly("course_id:agent.membership_unavailable");
            verify(chain, never()).doFilter(any(), any());
        }

        @Test
        @DisplayName("A creation requires write access to the cohort")
        void creationChecksWriteAccess() throws Exception {
            run(agent("POST", BASE + "/goals", validGoal()));

            verify(memberships).requireProfessor(COURSE, TEACHER, CourseAccessLevel.WRITE);
        }
    }

    @Nested
    @DisplayName("Scopes and content type of a creation")
    class ScopesAndContentType {

        @ParameterizedTest
        @ValueSource(strings = {"agent.read", "", "agent.drafts", "AGENT.DRAFT", "agent.rubric.write"})
        @DisplayName("A creation without agent.draft in the Gateway scopes is 403 before Cursos is asked")
        void creationNeedsTheDraftScope(String scopes) throws Exception {
            MockHttpServletRequest request = agent("POST", BASE + "/chests", validChest());
            request.removeHeader(AgentRequestGuardFilter.AGENT_SCOPES);
            request.addHeader(AgentRequestGuardFilter.AGENT_SCOPES, scopes);

            MockHttpServletResponse response = run(request);

            assertThat(response.getStatus()).isEqualTo(403);
            assertThat(codes(response)).containsExactly("X-Agent-Scopes:agent.scope_missing");
            verify(chain, never()).doFilter(any(), any());
            verifyNoInteractions(memberships);
        }

        @Test
        @DisplayName("A creation with no scopes header at all fails closed")
        void missingScopesHeaderFailsClosed() throws Exception {
            MockHttpServletRequest request = agent("POST", BASE + "/goals", validGoal());
            request.removeHeader(AgentRequestGuardFilter.AGENT_SCOPES);

            MockHttpServletResponse response = run(request);

            assertThat(response.getStatus()).isEqualTo(403);
            assertThat(codes(response)).containsExactly("X-Agent-Scopes:agent.scope_missing");
            verifyNoInteractions(memberships);
        }

        @ParameterizedTest
        @ValueSource(strings = {"agent.draft", "agent.read,agent.draft", "agent.draft agent.read",
            "agent.read, agent.draft"})
        @DisplayName("The scope list may be comma or space separated")
        void scopeListFormats(String scopes) throws Exception {
            MockHttpServletRequest request = agent("POST", BASE + "/chests", validChest());
            request.removeHeader(AgentRequestGuardFilter.AGENT_SCOPES);
            request.addHeader(AgentRequestGuardFilter.AGENT_SCOPES, scopes);

            run(request);

            verify(chain).doFilter(any(), any());
        }

        @Test
        @DisplayName("The reads do not depend on the scopes header: the Gateway allowlist owns agent.read")
        void readsDoNotCheckScopes() throws Exception {
            MockHttpServletRequest request = agent("GET", BASE + "/goals", null);
            request.removeHeader(AgentRequestGuardFilter.AGENT_SCOPES);
            MockHttpServletResponse response = run(request);

            verify(chain).doFilter(request, response);
        }

        @ParameterizedTest
        @ValueSource(strings = {"text/plain", "application/x-www-form-urlencoded", "application/xml",
            "application/json;charset=ISO-8859-1", "application/jsonx", "not a media type", "application/*"})
        @DisplayName("A creation whose Content-Type is not JSON in UTF-8 is 415")
        void creationNeedsAJsonContentType(String contentType) throws Exception {
            MockHttpServletRequest request = agent("POST", BASE + "/chests", validChest());
            request.setContentType(contentType);

            MockHttpServletResponse response = run(request);

            assertThat(response.getStatus()).isEqualTo(415);
            assertThat(codes(response)).containsExactly("Content-Type:agent.content_type_unsupported");
            verify(chain, never()).doFilter(any(), any());
        }

        @Test
        @DisplayName("A creation without a Content-Type is 415")
        void missingContentType() throws Exception {
            MockHttpServletRequest request = agent("POST", BASE + "/chests", validChest());
            request.setContentType(null);

            assertThat(run(request).getStatus()).isEqualTo(415);
            verify(chain, never()).doFilter(any(), any());
        }

        @ParameterizedTest
        @ValueSource(strings = {"application/json", "application/json;charset=UTF-8", "Application/JSON"})
        @DisplayName("JSON with no charset or UTF-8 is accepted")
        void jsonContentTypeIsAccepted(String contentType) throws Exception {
            MockHttpServletRequest request = agent("POST", BASE + "/chests", validChest());
            request.setContentType(contentType);

            run(request);

            verify(chain).doFilter(any(), any());
        }

        @Test
        @DisplayName("The forwarded request reports the length of the checked body in every header accessor")
        void forwardedContentLengthIsConsistent() throws Exception {
            MockHttpServletRequest request = agent("POST", BASE + "/chests", validChest());
            request.addHeader("Content-Length", "1");
            run(request);

            ArgumentCaptor<ServletRequest> forwarded = ArgumentCaptor.forClass(ServletRequest.class);
            verify(chain).doFilter(forwarded.capture(), any());
            HttpServletRequest seen = (HttpServletRequest) forwarded.getValue();
            int length = seen.getInputStream().readAllBytes().length;
            assertThat(seen.getHeader("Content-Length")).isEqualTo(String.valueOf(length));
            assertThat(seen.getIntHeader("Content-Length")).isEqualTo(length);
            assertThat(java.util.Collections.list(seen.getHeaders("Content-Length")))
                    .containsExactly(String.valueOf(length));
        }
    }

    @Nested
    @DisplayName("Common body rules")
    class CommonBody {

        @Test
        @DisplayName("A body larger than the limit is 413")
        void tooLargeBody() throws Exception {
            String big = "{\"name\":\"" + "x".repeat(AgentGuardProperties.DEFAULT_MAX_BODY_BYTES) + "\"}";
            MockHttpServletResponse response = run(agent("POST", BASE + "/chests", big));

            assertThat(response.getStatus()).isEqualTo(413);
            assertThat(codes(response)).containsExactly("body:agent.body_too_large");
            verify(chain, never()).doFilter(any(), any());
        }

        @ParameterizedTest
        @ValueSource(strings = {"", "[]", "\"x\"", "{", "{\"name\":\"a\",\"name\":\"b\"}"})
        @DisplayName("A body that is not one JSON object, or repeats a key, is refused")
        void invalidBodies(String body) throws Exception {
            assertThat(codes(rejected(BASE + "/chests", body))).containsExactly("body:agent.body_invalid");
        }

        @Test
        @DisplayName("Without a valid organization a creation is refused")
        void organizationRequired() throws Exception {
            MockHttpServletRequest request = agent("POST", BASE + "/chests", validChest());
            request.removeHeader(IdentityHeaders.ORGANIZATION_ID);
            request.addHeader(IdentityHeaders.ORGANIZATION_ID, "not-a-uuid");

            MockHttpServletResponse response = run(request);

            assertThat(response.getStatus()).isEqualTo(403);
            assertThat(codes(response)).containsExactly("X-Organization-Id:agent.organization_required");
        }
    }

    @Nested
    @DisplayName("Catalog offers")
    class Offers {

        @Test
        @DisplayName("A valid offer is forwarded paused, with active=false written in")
        void validOfferIsForwardedPaused() throws Exception {
            run(agent("POST", BASE + "/catalog/manage", validOffer()));

            JsonNode forwarded = forwardedBody();
            assertThat(forwarded.path("active").isBoolean()).isTrue();
            assertThat(forwarded.path("active").booleanValue()).isFalse();
            assertThat(forwarded.path("coin_price").intValue()).isEqualTo(400);
        }

        @Test
        @DisplayName("An explicit active=false is accepted")
        void explicitPausedOfferPasses() throws Exception {
            run(agent("POST", BASE + "/catalog/manage", validOffer().replace("\"coin_price\"",
                    "\"active\":false,\"coin_price\"")));

            assertThat(forwardedBody().path("active").booleanValue()).isFalse();
        }

        @ParameterizedTest
        @ValueSource(strings = {"true", "\"false\"", "1"})
        @DisplayName("An offer that asks to be active is refused")
        void activeOfferIsRefused(String active) throws Exception {
            String body = validOffer().replace("\"coin_price\"", "\"active\":" + active + ",\"coin_price\"");
            assertThat(codes(rejected(BASE + "/catalog/manage", body))).containsExactly("active:agent.active_not_allowed");
        }

        @ParameterizedTest(name = "{0} {1}")
        @CsvSource({
            "tpl-ai-credits, AI_CREDITS",
            "tpl-boost-coins, BOOST_COINS"
        })
        @DisplayName("AI credits and coin boosts are never sold by an agent")
        void moneyItemsAreRefused(String template, String type) throws Exception {
            String body = validOffer().replace("tpl-shield-base", template).replace("\"SHIELD\"", "\"" + type + "\"");
            assertThat(codes(rejected(BASE + "/catalog/manage", body)))
                    .contains("item_type:agent.item_type_not_allowed", "template_id:agent.item_type_not_allowed");
        }

        @Test
        @DisplayName("A coin boost template cannot hide behind an allowed item type")
        void templateTypeMustMatch() throws Exception {
            String body = validOffer().replace("tpl-shield-base", "tpl-boost-coins");
            assertThat(codes(rejected(BASE + "/catalog/manage", body)))
                    .containsExactly("template_id:agent.item_type_not_allowed");
        }

        @Test
        @DisplayName("An unknown template is refused")
        void unknownTemplate() throws Exception {
            String body = validOffer().replace("tpl-shield-base", "tpl-nope");
            assertThat(codes(rejected(BASE + "/catalog/manage", body)))
                    .containsExactly("template_id:agent.item_reference_unknown");
        }

        @Test
        @DisplayName("Price and stock stay under the agent limits, and the stock is mandatory")
        void moneyLimits() throws Exception {
            assertThat(codes(rejected(BASE + "/catalog/manage", validOffer().replace("400", "1001"))))
                    .containsExactly("coin_price:agent.amount_above_limit");
            assertThat(codes(rejected(BASE + "/catalog/manage", validOffer().replace("\"total_stock\":20",
                    "\"total_stock\":51")))).containsExactly("total_stock:agent.amount_above_limit");
            assertThat(codes(rejected(BASE + "/catalog/manage", validOffer().replace("\"total_stock\":20,", ""))))
                    .containsExactly("total_stock:agent.stock_required");
            assertThat(codes(rejected(BASE + "/catalog/manage", validOffer().replace("400", "12.5"))))
                    .containsExactly("coin_price:agent.amount_invalid");
        }

        @Test
        @DisplayName("Credits, unknown fields and long texts are refused")
        void closedFields() throws Exception {
            String body = validOffer().replace("\"charges\":2", "\"charges\":2,\"credits_quantity\":5")
                    .replace("\"coin_price\"", "\"publication_expires_at\":null,\"coin_price\"")
                    .replace("Escudo del parcial", "x".repeat(51));
            assertThat(codes(rejected(BASE + "/catalog/manage", body))).containsExactlyInAnyOrder(
                    "configuration.credits_quantity:agent.field_not_allowed",
                    "publication_expires_at:agent.field_not_allowed",
                    "custom_name:agent.text_too_long");
        }

        @Test
        @DisplayName("Item effects stay under the agent limits")
        void effectLimits() throws Exception {
            String shield = validOffer().replace("\"charges\":2", "\"charges\":4");
            assertThat(codes(rejected(BASE + "/catalog/manage", shield)))
                    .containsExactly("configuration.charges:agent.amount_above_limit");
            String boost = """
                    {"template_id":"tpl-boost-xp","item_type":"BOOST_XP","custom_name":"Elixir","coin_price":300,
                     "total_stock":5,"configuration":{"multiplier":2.5,"boost_mode":"TTL","duration_minutes":60}}
                    """;
            assertThat(codes(rejected(BASE + "/catalog/manage", boost)))
                    .containsExactly("configuration.multiplier:agent.amount_above_limit");
        }
    }

    @Nested
    @DisplayName("Chests")
    class Chests {

        @Test
        @DisplayName("A valid chest is forwarded unchanged")
        void validChestIsForwarded() throws Exception {
            run(agent("POST", BASE + "/chests", validChest()));

            assertThat(forwardedBody()).isEqualTo(JSON.readTree(validChest()));
            verify(offers, org.mockito.Mockito.times(2))
                    .findIncludingLegacyByIdAndCourseId(UUID.fromString(ORG), 7L, COURSE);
        }

        @Test
        @DisplayName("Coin and XP prizes are refused")
        void moneyPrizesAreRefused() throws Exception {
            String body = validChest().replace("{\"source_offer_id\":7,\"rarity\":\"COMMON\"}",
                    "{\"reward_kind\":\"COINS\",\"coin_amount\":500}");
            assertThat(codes(rejected(BASE + "/chests", body))).containsExactlyInAnyOrder(
                    "prizes[0].coin_amount:agent.field_not_allowed",
                    "prizes[0].reward_kind:agent.reward_kind_not_allowed",
                    "prizes[0].source_offer_id:agent.item_reference_unknown");
        }

        @ParameterizedTest
        @CsvSource({"8, agent.item_type_not_allowed", "9, agent.item_type_not_allowed",
                    "99, agent.item_reference_unknown"})
        @DisplayName("A prize offer of AI credits, coin boosts or of another cohort is refused")
        void prizeOffersAreResolved(long offerId, String code) throws Exception {
            String body = validChest().replace("{\"source_offer_id\":7,\"rarity\":\"COMMON\"}",
                    "{\"source_offer_id\":" + offerId + "}");
            assertThat(codes(rejected(BASE + "/chests", body))).containsExactly("prizes[0].source_offer_id:" + code);
        }

        @Test
        @DisplayName("Hidden probabilities, no purchase limit, an edit version and a high price are refused")
        void chestLimits() throws Exception {
            String body = validChest().replace("\"coin_price\":150",
                            "\"coin_price\":5000,\"show_probabilities\":false,\"version\":0")
                    .replace("\"purchase_limit\":{\"max_per_student\":2,\"period\":\"WEEK\"},", "");
            assertThat(codes(rejected(BASE + "/chests", body))).containsExactlyInAnyOrder(
                    "version:agent.field_not_allowed",
                    "coin_price:agent.amount_above_limit",
                    "show_probabilities:agent.hidden_probabilities_not_allowed",
                    "purchase_limit:agent.purchase_limit_required");
        }

        @Test
        @DisplayName("The purchases per student and the number of prizes are capped")
        void countLimits() throws Exception {
            assertThat(codes(rejected(BASE + "/chests", validChest().replace("\"max_per_student\":2",
                    "\"max_per_student\":4")))).containsExactly("purchase_limit.max_per_student:agent.amount_above_limit");
            String prizes = String.join(",", java.util.Collections.nCopies(11, "{\"source_offer_id\":7}"));
            String many = validChest().replaceAll("\"prizes\":\\[.*]", "\"prizes\":[" + prizes + "]");
            assertThat(codes(rejected(BASE + "/chests", many))).containsExactly("prizes:agent.too_many_prizes");
        }
    }

    @Nested
    @DisplayName("Collective goals")
    class Goals {

        @Test
        @DisplayName("A valid goal is forwarded as a draft that refunds on failure")
        void validGoalIsForwardedAsDraft() throws Exception {
            run(agent("POST", BASE + "/goals", validGoal()));

            JsonNode forwarded = forwardedBody();
            assertThat(forwarded.path("publish").booleanValue()).isFalse();
            assertThat(forwarded.path("publish").isBoolean()).isTrue();
            assertThat(forwarded.path("on_failure").asString()).isEqualTo("REFUND");
        }

        @Test
        @DisplayName("Publishing, forfeiting and external benefits are refused")
        void unsafeGoalsAreRefused() throws Exception {
            String body = validGoal().replace("\"benefit_type\":\"ITEM\"",
                    "\"benefit_type\":\"EXTERNAL\",\"publish\":true,\"on_failure\":\"FORFEIT\","
                            + "\"external_benefit\":{\"title\":\"Puntos extra\"}");
            assertThat(codes(rejected(BASE + "/goals", body))).containsExactlyInAnyOrder(
                    "external_benefit:agent.field_not_allowed",
                    "publish:agent.publish_not_allowed",
                    "on_failure:agent.forfeit_not_allowed",
                    "benefit_type:agent.benefit_type_not_allowed");
        }

        @Test
        @DisplayName("Goal amounts are capped")
        void goalAmounts() throws Exception {
            String body = validGoal().replace("3000", "5001").replace("\"max_per_student\":200",
                    "\"max_per_student\":501");
            assertThat(codes(rejected(BASE + "/goals", body))).containsExactlyInAnyOrder(
                    "target_amount:agent.amount_above_limit", "max_per_student:agent.amount_above_limit");
        }

        @Test
        @DisplayName("A reward of coin boosts, by template or by offer, is refused")
        void rewardItemsAreResolved() throws Exception {
            String byTemplate = validGoal().replace("tpl-shield-base", "tpl-boost-coins")
                    .replace("\"item_type\":\"SHIELD\"", "\"item_type\":\"BOOST_COINS\"");
            assertThat(codes(rejected(BASE + "/goals", byTemplate))).containsExactlyInAnyOrder(
                    "reward_item.item_type:agent.item_type_not_allowed",
                    "reward_item.template_id:agent.item_type_not_allowed");
            String byOffer = """
                    {"title":"Escudo para todos","benefit_type":"ITEM","target_amount":3000,
                     "contribution_mode":"FIXED","fixed_amount":100,"closes_at":"2026-12-20T23:59:00",
                     "reward_item":{"source_offer_id":9}}
                    """;
            assertThat(codes(rejected(BASE + "/goals", byOffer)))
                    .containsExactly("reward_item.source_offer_id:agent.item_type_not_allowed");
        }
    }

    @Nested
    @DisplayName("Auction drafts")
    class Auctions {

        @Test
        @DisplayName("A valid auction draft is forwarded with losing_bids_pay=false written in")
        void validAuctionIsForwarded() throws Exception {
            run(agent("POST", BASE + "/auctions/drafts", validAuction()));

            JsonNode forwarded = forwardedBody();
            assertThat(forwarded.path("losing_bids_pay").isBoolean()).isTrue();
            assertThat(forwarded.path("losing_bids_pay").booleanValue()).isFalse();
        }

        @Test
        @DisplayName("Charging the losing bids, a high base and AI credit lots are refused")
        void unsafeAuctionsAreRefused() throws Exception {
            String body = validAuction().replace("tpl-shield-base", "tpl-ai-credits")
                    .replace("\"base_amount\":100", "\"base_amount\":1500,\"losing_bids_pay\":true,"
                            + "\"source_offer_id\":8,\"scheduled_start_at\":\"2026-12-01T10:00:00\"");
            assertThat(codes(rejected(BASE + "/auctions/drafts", body))).containsExactlyInAnyOrder(
                    "scheduled_start_at:agent.field_not_allowed",
                    "losing_bids_pay:agent.losing_bids_pay_not_allowed",
                    "base_amount:agent.amount_above_limit",
                    "source_offer_id:agent.item_type_not_allowed",
                    "lot.template_id:agent.item_type_not_allowed");
        }

        @Test
        @DisplayName("A lot without a template is refused")
        void lotNeedsATemplate() throws Exception {
            String body = "{\"mode\":\"BLIND\",\"lot\":{\"name\":\"x\"}}";
            assertThat(codes(rejected(BASE + "/auctions/drafts", body)))
                    .containsExactly("lot.template_id:agent.item_reference_unknown");
        }

        @Test
        @DisplayName("A lot from an existing offer is forwarded; template and offer together are refused")
        void lotFromOffer() throws Exception {
            String fromOffer = "{\"mode\":\"BLIND\",\"lot\":{\"source_offer_id\":7,\"name\":\"x\"}}";
            run(agent("POST", BASE + "/auctions/drafts", fromOffer));
            forwardedBody();
            org.mockito.Mockito.clearInvocations(chain);
            String both = "{\"mode\":\"BLIND\",\"lot\":{\"source_offer_id\":7,"
                    + "\"template_id\":\"tpl-shield-base\"}}";
            assertThat(codes(rejected(BASE + "/auctions/drafts", both)))
                    .containsExactly("lot.template_id:agent.field_not_allowed");
            String badOffer = "{\"mode\":\"BLIND\",\"lot\":{\"source_offer_id\":8}}";
            assertThat(codes(rejected(BASE + "/auctions/drafts", badOffer)))
                    .containsExactly("lot.source_offer_id:agent.item_type_not_allowed");
        }

        @Test
        @DisplayName("An infinite amount is a clean rejection, not a server error")
        void infiniteAmountIsRejected() throws Exception {
            String body = validGoal().replace("\"target_amount\":3000", "\"target_amount\":1e999");
            assertThat(codes(rejected(BASE + "/goals", body))).containsExactly("target_amount:agent.amount_above_limit");
        }

        @Test
        @DisplayName("Item exam use, long durations and many attempts are refused")
        void itemEffectsAreBounded() throws Exception {
            String body = validOffer().replace("\"usable_in_exams\":false",
                    "\"usable_in_exams\":true,\"duration_minutes\":99999,\"attempts\":50");
            assertThat(codes(rejected(BASE + "/catalog/manage", body))).containsExactlyInAnyOrder(
                    "configuration.usable_in_exams:agent.exams_not_allowed",
                    "configuration.duration_minutes:agent.amount_above_limit",
                    "configuration.attempts:agent.amount_above_limit");
        }

        @Test
        @DisplayName("An unexpected membership failure is not reported as a missing cohort")
        void unexpectedMembershipFailurePropagates() {
            org.mockito.Mockito.doThrow(new IllegalStateException("boom")).when(memberships)
                    .requireProfessor(any(), any(), any());
            org.junit.jupiter.api.Assertions.assertThrows(Exception.class,
                    () -> run(agent("POST", BASE + "/goals", validGoal())));
        }
    }
}
