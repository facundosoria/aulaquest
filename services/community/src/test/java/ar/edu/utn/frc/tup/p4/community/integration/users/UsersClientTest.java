package ar.edu.utn.frc.tup.p4.community.integration.users;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import java.util.List;
import java.util.UUID;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestClient;

class UsersClientTest {

    /** Organization every directory call asserts (P9). */
    private static final UUID ORG = UUID.fromString("0f106000-0000-4000-8000-0000000000aa");

    private static final String GATEWAY = "http://gateway.test";
    private static final String PROFILES = GATEWAY + "/api/users/profile/";

    private MockRestServiceServer server;
    private ServiceTokenProvider serviceTokenProvider;
    private UsersClient client;

    @BeforeEach
    void setUp() {
        final RestClient.Builder builder = RestClient.builder().baseUrl(GATEWAY);
        server = MockRestServiceServer.bindTo(builder).build();
        serviceTokenProvider = Mockito.mock(ServiceTokenProvider.class);
        client = new UsersClient(builder.build(), serviceTokenProvider);
    }

    @Test
    @DisplayName("Cualquier RuntimeException del proveedor de token se informa como IllegalStateException")
    void unexpectedProviderFailureSurfacesAsIllegalState() {
        Mockito.when(serviceTokenProvider.token("users-service", List.of("users.directory.by-ids"), null, ORG))
                .thenThrow(new IllegalArgumentException("secreto en blanco"));

        assertThatThrownBy(() -> client.usersByIds(List.of(UUID.randomUUID()), ORG))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("unavailable");
    }

    @Test
    @DisplayName("Sin organizacion, las tres consultas lanzan not found y no piden token ni llaman a users")
    void callsWithoutOrganizationFailWithNotFoundBeforeAnyRemoteCall() {
        final List<UUID> ids = List.of(UUID.randomUUID());
        final List<ThrowingCallable> calls = List.of(
                () -> client.miniProfile(ids.get(0), null),
                () -> client.usersByIds(ids, null),
                () -> client.miniProfilesByIds(ids, null));

        for (final ThrowingCallable call : calls) {
            assertThatThrownBy(call)
                    .isInstanceOf(CommunityException.class)
                    .satisfies(ex -> assertThat(((CommunityException) ex).getStatus())
                            .isEqualTo(HttpStatus.NOT_FOUND));
        }

        Mockito.verifyNoInteractions(serviceTokenProvider);
        server.verify();
    }

    @Test
    void usersByIdsPostsTheIdsWithATokenScopedToTheDirectory() {
        final UUID ana = UUID.fromString("0f106000-0000-4000-8000-000000000001");
        final UUID gone = UUID.fromString("0f106000-0000-4000-8000-000000000002");
        Mockito.when(serviceTokenProvider.token("users-service", List.of("users.directory.by-ids"), null, ORG))
                .thenReturn("dir-tok");
        server.expect(once(), requestTo(GATEWAY + "/api/users/by-ids?organization_id=" + ORG))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer dir-tok"))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.user_ids").value(contains(ana.toString(), gone.toString())))
                .andRespond(withSuccess("""
                        [{"user_id":"%s","found":true,"first_names":"Ana María","last_names":"López",
                          "role":"STUDENT","account_status":"ACTIVE"},
                         {"user_id":"%s","found":false}]""".formatted(ana, gone), MediaType.APPLICATION_JSON));

        final List<UserByIdResponse> rows = client.usersByIds(List.of(ana, gone), ORG);

        assertThat(rows).containsExactly(
                new UserByIdResponse(ana, true, "Ana María", "López", "ACTIVE"),
                new UserByIdResponse(gone, false, null, null, null));
        Mockito.verify(serviceTokenProvider)
                .token("users-service", List.of("users.directory.by-ids"), null, ORG);
        server.verify();
    }

    @Test
    void usersByIdsTreatsAnEmptyBodyAsNoRows() {
        Mockito.when(serviceTokenProvider.token("users-service", List.of("users.directory.by-ids"), null, ORG))
                .thenReturn("t");
        server.expect(requestTo(GATEWAY + "/api/users/by-ids?organization_id=" + ORG)).andRespond(withSuccess());

        assertThat(client.usersByIds(List.of(UUID.randomUUID()), ORG)).isEmpty();
        server.verify();
    }

    // --- Batch mini profile (HU-C5.2) -------------------------------------------------------

    @Test
    void miniProfilesByIdsPostsTheIdsWithATokenScopedToMiniProfiles() {
        final UUID ana = UUID.fromString("0f106000-0000-4000-8000-000000000004");
        final UUID gone = UUID.fromString("0f106000-0000-4000-8000-000000000005");
        Mockito.when(serviceTokenProvider.token("users-service", List.of("users.profile.mini.read"), null, ORG))
                .thenReturn("batch-tok");
        server.expect(once(), requestTo(GATEWAY + "/api/users/profile/mini/by-ids?organization_id=" + ORG))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer batch-tok"))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.user_ids").value(contains(ana.toString(), gone.toString())))
                .andRespond(withSuccess("""
                        [{"id":"%s","found":true,"first_names":"Ana María","last_names":"López",
                          "github_username":"anal","avatar_url":"https://garage.test/a?sig=1","extra":"ignored"},
                         {"id":"%s","found":false}]""".formatted(ana, gone), MediaType.APPLICATION_JSON));

        final List<MiniProfileByIdRow> rows = client.miniProfilesByIds(List.of(ana, gone), ORG);

        assertThat(rows).containsExactly(
                new MiniProfileByIdRow(ana, true, "Ana María", "López", "anal", "https://garage.test/a?sig=1"),
                new MiniProfileByIdRow(gone, false, null, null, null, null));
        server.verify();
    }

    @Test
    void miniProfilesByIdsTreatsAnEmptyBodyAsNoRows() {
        Mockito.when(serviceTokenProvider.token("users-service", List.of("users.profile.mini.read"), null, ORG))
                .thenReturn("t");
        server.expect(requestTo(GATEWAY + "/api/users/profile/mini/by-ids?organization_id=" + ORG)).andRespond(withSuccess());

        assertThat(client.miniProfilesByIds(List.of(UUID.randomUUID()), ORG)).isEmpty();
        server.verify();
    }

    @Test
    void miniProfilesByIdsFailuresReachTheCaller() {
        Mockito.when(serviceTokenProvider.token("users-service", List.of("users.profile.mini.read"), null, ORG))
                .thenReturn("t");
        server.expect(requestTo(GATEWAY + "/api/users/profile/mini/by-ids?organization_id=" + ORG))
                .andRespond(withStatus(HttpStatus.FORBIDDEN));
        server.expect(requestTo(GATEWAY + "/api/users/profile/mini/by-ids?organization_id=" + ORG))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThatThrownBy(() -> client.miniProfilesByIds(List.of(UUID.randomUUID()), ORG))
                .isInstanceOf(HttpClientErrorException.Forbidden.class);
        assertThatThrownBy(() -> client.miniProfilesByIds(List.of(UUID.randomUUID()), ORG))
                .isInstanceOf(HttpClientErrorException.NotFound.class);
        server.verify();
    }

    // --- Mini profile (HU-C5.2) -------------------------------------------------------------

    @Test
    void miniProfileGetsTheCardWithATokenScopedToProfiles() {
        final UUID ana = UUID.fromString("0f106000-0000-4000-8000-000000000003");
        Mockito.when(serviceTokenProvider.token("users-service", List.of("users.profile.read"), null, ORG))
                .thenReturn("mini-tok");
        server.expect(once(), requestTo(GATEWAY + "/api/users/profile/" + ana + "/mini?organization_id=" + ORG))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer mini-tok"))
                .andRespond(withSuccess("""
                        {"id":"%s","first_names":"Ana María","last_names":"López","github_username":"anal",
                         "avatar_url":"https://garage.test/a?sig=1","banner_url":null,
                         "description":"Backend","extra":"ignored"}""".formatted(ana),
                        MediaType.APPLICATION_JSON));

        assertThat(client.miniProfile(ana, ORG)).contains(new UserMiniProfile(ana, "Ana María", "López", "anal",
                "https://garage.test/a?sig=1", null, "Backend"));
        server.verify();
    }

    @Test
    void miniProfileOfAnAccountUsersDoesNotShowIsEmpty() {
        Mockito.when(serviceTokenProvider.token("users-service", List.of("users.profile.read"), null, ORG))
                .thenReturn("t");
        server.expect(requestTo(startsWith(PROFILES))).andRespond(withStatus(HttpStatus.NOT_FOUND)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body("{\"type\":\"https://tpi.utn.frc/errors/route-not-found\",\"status\":404}"));

        assertThat(client.miniProfile(UUID.randomUUID(), ORG)).isEmpty();
        server.verify();
    }

    @Test
    void miniProfileFailuresOtherThanNotFoundReachTheCaller() {
        Mockito.when(serviceTokenProvider.token("users-service", List.of("users.profile.read"), null, ORG))
                .thenReturn("t");
        server.expect(requestTo(startsWith(PROFILES))).andRespond(withServerError());
        server.expect(requestTo(startsWith(PROFILES))).andRespond(withStatus(HttpStatus.FORBIDDEN));
        server.expect(requestTo(startsWith(PROFILES))).andRespond(withSuccess());

        assertThatThrownBy(() -> client.miniProfile(UUID.randomUUID(), ORG))
                .isInstanceOf(HttpServerErrorException.class);
        assertThatThrownBy(() -> client.miniProfile(UUID.randomUUID(), ORG))
                .isInstanceOf(HttpClientErrorException.Forbidden.class);
        assertThatThrownBy(() -> client.miniProfile(UUID.randomUUID(), ORG))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("no body");
        server.verify();
    }
}
