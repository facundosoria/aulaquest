package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.configs.MarketPermissions;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.GoalRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.support.AuthzRoutes;
import ar.edu.utn.frc.tup.p4.support.AuthzRoutes.Route;
import ar.edu.utn.frc.tup.p4.support.AuthzTestConfig;
import ar.edu.utn.frc.tup.p4.support.AuthzTestConfig.StubPermissionSource;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;

/**
 * {@code authz.mode=on}, set explicitly (it is {@code off} in every profile): the permission decides and the
 * legacy roles of the header are ignored. For each of the 58 routes that carry a permission, a person who holds
 * only that permission gets past the authorization layer, and a person who holds the other 21 is refused with the
 * 403 body of Mercado, whatever role they send. Services keep their own guard.
 */
@SpringBootTest(properties = "authz.mode=on")
@Import(AuthzTestConfig.class)
@DisplayName("authz.mode=on: ALLOW and DENY per permission, on every route")
class AuthzModeOnAcceptanceTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final List<String> PERSON_ROLES = List.of("STUDENT", "PROFESSOR", "ADMIN", "GESTOR");
    /**
     * The market codes used by these base-pack scenarios: STUDENT reads goals and bids, staff read goals and
     * manage chests, ADMIN and GESTOR read platform sales, and only ADMIN recovers failed auction settlements.
     */
    private static final Map<String, Set<String>> PACKS = Map.of(
            "STUDENT", Set.of(MarketPermissions.AUCTION_BID, MarketPermissions.GOAL_READ),
            "PROFESSOR", Set.of(MarketPermissions.AUCTION_MANAGEMENT_READ, MarketPermissions.CHEST_READ,
                    MarketPermissions.CHEST_WRITE, MarketPermissions.SALES_READ, MarketPermissions.GOAL_READ),
            "GESTOR", Set.of(MarketPermissions.AUCTION_MANAGEMENT_READ, MarketPermissions.CHEST_READ,
                    MarketPermissions.CHEST_WRITE, MarketPermissions.SALES_READ,
                    MarketPermissions.PLATFORM_SALES_READ),
            "ADMIN", Set.of(MarketPermissions.AUCTION_MANAGEMENT_READ, MarketPermissions.CHEST_READ,
                    MarketPermissions.CHEST_WRITE, MarketPermissions.AUCTION_SETTLEMENT_WRITE,
                    MarketPermissions.SALES_READ, MarketPermissions.PLATFORM_SALES_READ, MarketPermissions.GOAL_READ));
    private static final Set<Integer> AUCTION_ROWS = Set.of(14, 15, 26, 27, 28, 29, 30, 31, 32, 33, 48, 49, 51, 53, 54, 55);

    @MockitoBean private CourseCohortClient cohorts;

    @Autowired private WebApplicationContext context;
    @Autowired private StubPermissionSource users;
    @Autowired private OrderRepository orders;
    @Autowired private CourseCatalogOfferRepository offers;
    @Autowired private GoalRepository goals;
    @Autowired private AuctionRepository auctions;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        CourseCohortClientStub.install(cohorts);
        for (String permission : MarketPermissions.ALL) {
            users.grant(holderOnly(permission), TestOrganizations.ORG_A, Set.of(permission));
            users.grant(holderOfAllBut(permission), TestOrganizations.ORG_A, allBut(permission));
        }
    }

    static Stream<Route> routesWithPermission() {
        return AuthzRoutes.all().stream().filter(route -> route.permission() != null);
    }

    static Stream<Route> serviceRoutes() {
        return AuthzRoutes.all().stream().filter(Route::acceptsService);
    }

    static Stream<Route> personOnlyRoutes() {
        return AuthzRoutes.all().stream().filter(route -> route.permission() != null && !route.acceptsService());
    }

    @Test
    @DisplayName("The table has 58 routes, all with a permission, and uses each of the 22 codes")
    void theTableIsThePlan() {
        List<Route> all = AuthzRoutes.all();

        assertThat(all).hasSize(58);
        assertThat(all.stream().map(Route::row)).containsExactlyElementsOf(java.util.stream.IntStream.rangeClosed(1, 58)
                .boxed().toList());
        assertThat(routesWithPermission().count()).isEqualTo(58);
        assertThat(routesWithPermission().map(Route::permission).distinct().toList())
                .containsExactlyInAnyOrderElementsOf(MarketPermissions.ALL);
        assertThat(serviceRoutes().map(Route::row).toList()).containsExactly(1, 2, 3, 4, 9, 10, 43, 44, 50);
    }

    @ParameterizedTest(name = "ALLOW {0}")
    @MethodSource("routesWithPermission")
    @DisplayName("ALLOW: the one permission opens the route, with a role the old check would have refused")
    void allowWithThePermissionAlone(Route route) throws Exception {
        Counts before = counts();

        MvcResult result = call(route, holderOnly(route.permission()), roleForAllow(route));

        assertThat(authorizationDenied(result)).as("authorization denied: %s", body(result)).isFalse();
        assertThat(result.getResponse().getStatus()).as("body %s", body(result)).isLessThan(500).isNotEqualTo(401);
        assertThat(counts()).as("nothing was created or changed").isEqualTo(before);
    }

    @Test
    @DisplayName("Users is asked for the permissions of a person once, then the cache answers")
    void permissionsAreCached() throws Exception {
        Route templates = AuthzRoutes.all().stream().filter(r -> r.row() == 8).findFirst().orElseThrow();
        UUID fresh = AuthzRoutes.uuidOf("fresh:" + UUID.randomUUID());
        users.grant(fresh, TestOrganizations.ORG_A, Set.of(MarketPermissions.TEMPLATE_READ));
        int before = users.calls();

        assertThat(authorizationDenied(call(templates, fresh, ""))).isFalse();
        assertThat(authorizationDenied(call(templates, fresh, ""))).isFalse();

        assertThat(users.calls()).isEqualTo(before + 1);
    }

    @ParameterizedTest(name = "DENY {0}")
    @MethodSource("routesWithPermission")
    @DisplayName("DENY: every other permission is not enough, whatever role the old check accepted")
    void denyWithoutThePermission(Route route) throws Exception {
        Counts before = counts();

        MvcResult result = call(route, holderOfAllBut(route.permission()), route.legacyRoles().get(0));

        assertThat(result.getResponse().getStatus()).as("body %s", body(result)).isEqualTo(403);
        assertThat(result.getResponse().getContentType()).startsWith("application/problem+json");
        JsonNode problem = JSON.readTree(body(result));
        assertThat(problem.path("type").asText()).isEqualTo("https://tpi.utn.frc/errors/access-denied");
        assertThat(problem.path("code").asText()).isEqualTo("FORBIDDEN");
        assertThat(problem.path("detail").asText()).startsWith("Acceso denegado");
        assertThat(counts()).as("nothing was created or changed").isEqualTo(before);
    }

    @ParameterizedTest(name = "DENY with no permissions at all {0}")
    @MethodSource("routesWithPermission")
    @DisplayName("DENY: a person Users rejects (unknown to it) is refused, never treated as allowed")
    void denyWhenUsersRejectsThePerson(Route route) throws Exception {
        MvcResult result = call(route, AuthzRoutes.uuidOf("unknown-to-users"), route.legacyRoles().get(0));

        assertThat(authorizationDenied(result)).as("body %s", body(result)).isTrue();
    }

    @ParameterizedTest(name = "service with MS and the scope {0}")
    @MethodSource("serviceRoutes")
    @DisplayName("A service holding MS and market.catalog.read passes on the routes that accept a service; MS alone or "
            + "the scope alone is refused (authz starter 0.2.0: serviceScopes decide)")
    void serviceRoutesNeedTheDeclaredScope(Route route) throws Exception {
        MvcResult withBoth = callAsService(route, "MS,market.catalog.read");
        MvcResult withMsOnly = callAsService(route, "MS");
        MvcResult withScopeOnly = callAsService(route, "market.catalog.read");
        MvcResult withAnotherScope = callAsService(route, "MS,course.enrollment.read");

        assertThat(authorizationDenied(withBoth)).as("body %s", body(withBoth)).isFalse();
        for (MvcResult refused : List.of(withMsOnly, withScopeOnly, withAnotherScope)) {
            assertThat(authorizationDenied(refused)).as("body %s", body(refused)).isTrue();
            assertThat(refused.getResponse().getStatus()).isEqualTo(403);
        }
    }

    @ParameterizedTest(name = "service without organization {0}")
    @MethodSource("serviceRoutes")
    @DisplayName("even a service with the scope fails closed without organization: 403 organization-required")
    void serviceWithoutOrganizationIsRefused(Route route) throws Exception {
        MvcResult result = callAsService(route, "MS,market.catalog.read", null);

        assertThat(result.getResponse().getStatus()).isEqualTo(403);
        assertThat(JSON.readTree(body(result)).path("type").asText())
                .isEqualTo("https://tpi.utn.frc/errors/organization-required");
    }

    @ParameterizedTest(name = "service with another organization in the query {0}")
    @MethodSource("serviceRoutes")
    @DisplayName("a service whose query names another organization than the header gets 403 organization-mismatch")
    void serviceWithMismatchingQueryIsRefused(Route route) throws Exception {
        MockHttpServletRequestBuilder request = request(route)
                .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                .header(IdentityHeaders.SERVICE_ID, "svc-authz-test")
                .header(IdentityHeaders.SERVICE_SCOPES, "MS,market.catalog.read")
                .header(IdentityHeaders.USER_ID, AuthzRoutes.uuidOf("delegated").toString())
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                .param("organization_id", TestOrganizations.ORG_B.toString());

        MvcResult result = mvc.perform(request).andReturn();

        assertThat(result.getResponse().getStatus()).as("body %s", body(result)).isEqualTo(403);
        assertThat(JSON.readTree(body(result)).path("type").asText())
                .isEqualTo("https://tpi.utn.frc/errors/organization-mismatch");
    }

    @ParameterizedTest(name = "service on person-only {0}")
    @MethodSource("personOnlyRoutes")
    @DisplayName("No service, not even with MS, uses the routes only a person used")
    void personOnlyRoutesRefuseEveryService(Route route) throws Exception {
        MvcResult withMs = callAsService(route, "MS,market.catalog.read");

        assertThat(authorizationDenied(withMs)).as("body %s", body(withMs)).isTrue();
    }

    @ParameterizedTest(name = "pack matrix {0}")
    @MethodSource("rowsOfTheRoleOnlyEndpoints")
    @DisplayName("A base pack opens goals, bids, chests, staff auction reads, sales and settlement recovery for "
            + "exactly the roles that guarded them")
    void packsOpenTheRoutesOfTheirRolesOnly(Route route) throws Exception {
        for (Map.Entry<String, Set<String>> pack : PACKS.entrySet()) {
            UUID holder = AuthzRoutes.uuidOf("pack:" + pack.getKey());
            users.grant(holder, TestOrganizations.ORG_A, pack.getValue());

            boolean denied = authorizationDenied(call(route, holder, pack.getKey()));

            assertThat(denied).as("%s as %s", route.label(), pack.getKey())
                    .isEqualTo(!route.legacyRoles().contains(pack.getKey()));
        }
    }

    static Stream<Route> rowsOfTheRoleOnlyEndpoints() {
        return AuthzRoutes.all().stream().filter(route -> route.row() == 16 || route.row() == 17
                || route.row() == 30 || route.row() == 31
                || route.row() >= 33 && route.row() <= 42
                || route.row() >= 45 && route.row() != 48 && route.row() != 50 && route.row() != 53
                && route.row() != 55 && route.row() <= LAST_BASE_PACK_ROW);
    }

    /** Rows 57 on are left out of the pack matrix: row 57 needs a code no base pack holds yet, row 58 is not a role-only endpoint. */
    private static final int LAST_BASE_PACK_ROW = 56;

    // ------------------------------------------------------------------ helpers

    private static UUID holderOnly(String permission) {
        return AuthzRoutes.uuidOf("only:" + permission);
    }

    private static UUID holderOfAllBut(String permission) {
        return AuthzRoutes.uuidOf("all-but:" + permission);
    }

    private static Set<String> allBut(String permission) {
        return MarketPermissions.ALL.stream().filter(code -> !code.equals(permission)).collect(java.util.stream.Collectors.toSet());
    }

    /**
     * A role the route did not accept before, to show that the header no longer decides. The auction services keep a
     * role rule of their own (the role of the header must match the membership in Cursos, DEC-037), so on those
     * routes the person sends a role the route accepted: the permission is what the starter decides, the service
     * still reads the role.
     */
    private static String roleForAllow(Route route) {
        if (AUCTION_ROWS.contains(route.row())) {
            return route.legacyRoles().get(0);
        }
        return PERSON_ROLES.stream().filter(role -> !route.legacyRoles().contains(role)).findFirst().orElse("");
    }

    private MvcResult call(Route route, UUID userId, String roles) throws Exception {
        return mvc.perform(request(route)
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, userId.toString())
                .header(IdentityHeaders.USER_ROLES, roles)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())).andReturn();
    }

    private MvcResult callAsService(Route route, String scopes) throws Exception {
        return callAsService(route, scopes, TestOrganizations.ORG_A);
    }

    private MvcResult callAsService(Route route, String scopes, UUID organization) throws Exception {
        MockHttpServletRequestBuilder request = request(route)
                .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                .header(IdentityHeaders.SERVICE_ID, "svc-authz-test")
                .header(IdentityHeaders.SERVICE_SCOPES, scopes)
                .header(IdentityHeaders.USER_ID, AuthzRoutes.uuidOf("delegated").toString());
        if (organization != null) {
            request.header(IdentityHeaders.ORGANIZATION_ID, organization.toString());
        }
        return mvc.perform(request).andReturn();
    }

    private static MockHttpServletRequestBuilder request(Route route) {
        MockHttpServletRequestBuilder builder = MockMvcRequestBuilders.request(route.method(), route.path());
        return route.body() == null ? builder : builder.contentType(MediaType.APPLICATION_JSON).content(route.body());
    }

    /** A 403 {@code access-denied} with the generic {@code FORBIDDEN} code: the answer of the authorization layer. */
    private static boolean authorizationDenied(MvcResult result) throws Exception {
        if (result.getResponse().getStatus() != 403) {
            return false;
        }
        JsonNode problem = JSON.readTree(body(result));
        return problem.path("type").asText().endsWith("/access-denied") && "FORBIDDEN".equals(problem.path("code").asText());
    }

    private static String body(MvcResult result) throws Exception {
        return result.getResponse().getContentAsString();
    }

    private Counts counts() {
        return new Counts(orders.count(), offers.count(), goals.count(), auctions.count());
    }

    private record Counts(long orders, long offers, long goals, long auctions) {
        @Override
        public String toString() {
            return new ArrayList<>(List.of(orders, offers, goals, auctions)).toString();
        }
    }
}
