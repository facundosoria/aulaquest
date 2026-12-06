package ar.edu.utn.frc.tup.p4.clients;

import ar.edu.utn.frc.tup.p4.security.OrganizationScope;
import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class UsersProfileClientTest {

    private static final String GATEWAY = "http://gateway";
    private static final String TOKEN_PATH = GATEWAY + "/api/users/public/auth/token";
    private static final UUID OTHER_ORGANIZATION = UUID.fromString("00000000-0000-4000-8000-0000000000b2");

    private MockRestServiceServer server;
    private UsersProfileClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl(GATEWAY);
        server = MockRestServiceServer.bindTo(builder).build();
        RestClient http = builder.build();
        client = new UsersProfileClient(http, ServiceTokenProviderFixtures.http(http, TOKEN_PATH));
    }

    @AfterEach
    void tearDown() {
        server.verify();
        RequestContextHolder.resetRequestAttributes();
    }

    private void expectTokenRequest(UUID organizationId) {
        server.expect(once(), requestTo(TOKEN_PATH))
                .andExpect(jsonPath("$.client_id").value("course-service"))
                .andExpect(jsonPath("$.grant_type").value("client_credentials"))
                .andExpect(jsonPath("$.scope").value("users.profile.read users.roster.read"))
                .andExpect(jsonPath("$.audience").value("users-service"))
                .andExpect(jsonPath("$.organization_id").value(organizationId.toString()))
                .andRespond(withSuccess("{\"access_token\":\"" + ServiceTokenProviderFixtures.ACCESS_TOKEN
                        + "\",\"token_type\":\"Bearer\",\"expires_in\":300}", MediaType.APPLICATION_JSON));
    }

    @Test
    void requestsAProfileWithTheOrganizationBoundServiceToken() {
        expectTokenRequest(TestOrganization.ID);
        server.expect(once(), requestTo(GATEWAY + "/api/users/profile/u-1?organization_id=" + TestOrganization.ID))
                .andExpect(header("Authorization", "Bearer " + ServiceTokenProviderFixtures.ACCESS_TOKEN))
                .andRespond(withSuccess("{\"id\":\"u-1\",\"email\":\"usuario136@example.com\"}",
                        MediaType.APPLICATION_JSON));

        assertNotNull(client.fetchProfile("u-1", TestOrganization.ID));
    }

    @Test
    void readsTheEmailOfAnAccountFromTheRosterLookupById() {
        UUID found = UUID.fromString("00000000-0000-4000-8000-000000000011");
        UUID missing = UUID.fromString("00000000-0000-4000-8000-000000000012");
        expectTokenRequest(TestOrganization.ID);
        server.expect(once(), requestTo(GATEWAY + "/api/users/roster/by-ids?organization_id=" + TestOrganization.ID))
                .andExpect(header("Authorization", "Bearer " + ServiceTokenProviderFixtures.ACCESS_TOKEN))
                .andExpect(jsonPath("$.user_ids[0]").value(found.toString()))
                .andRespond(withSuccess("[{\"user_id\":\"" + found + "\",\"found\":true,\"first_names\":\"Luis\","
                        + "\"last_names\":\"García\",\"email\":\"usuario137@example.com\",\"role\":\"PROFESSOR\"}]",
                        MediaType.APPLICATION_JSON));
        server.expect(once(), requestTo(GATEWAY + "/api/users/roster/by-ids?organization_id=" + TestOrganization.ID))
                .andExpect(jsonPath("$.user_ids[0]").value(missing.toString()))
                .andRespond(withSuccess("[{\"user_id\":\"" + missing + "\",\"found\":false}]",
                        MediaType.APPLICATION_JSON));

        assertEquals("usuario137@example.com", client.fetchEmail(found.toString(), TestOrganization.ID).orElseThrow());
        assertTrue(client.fetchEmail(missing.toString(), TestOrganization.ID).isEmpty());
        assertTrue(client.fetchEmail("not-an-id", TestOrganization.ID).isEmpty());
    }

    @Test
    void readsTheLegajoOfEachAccountFromTheRosterLookupById() {
        UUID withLegajo = UUID.fromString("00000000-0000-4000-8000-000000000021");
        UUID withoutLegajo = UUID.fromString("00000000-0000-4000-8000-000000000022");
        expectTokenRequest(TestOrganization.ID);
        server.expect(once(), requestTo(GATEWAY + "/api/users/roster/by-ids?organization_id=" + TestOrganization.ID))
                .andRespond(withSuccess("[{\"user_id\":\"" + withLegajo + "\",\"found\":true,\"legajo\":\"L-77\"},"
                        + "{\"user_id\":\"" + withoutLegajo + "\",\"found\":true}]", MediaType.APPLICATION_JSON));

        var rows = client.fetchRosterByIds(java.util.List.of(withLegajo, withoutLegajo), TestOrganization.ID);

        assertEquals("L-77", rows.get(0).legajo());
        assertNull(rows.get(1).legajo());
    }

    @Test
    void readsRosterRowsByIdInBatchesOfFiveHundred() {
        java.util.List<UUID> ids = java.util.stream.IntStream.range(0, 501)
                .mapToObj(index -> UUID.randomUUID()).toList();
        expectTokenRequest(TestOrganization.ID);
        server.expect(once(), requestTo(GATEWAY + "/api/users/roster/by-ids?organization_id=" + TestOrganization.ID))
                .andExpect(jsonPath("$.user_ids.length()").value(500))
                .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));
        server.expect(once(), requestTo(GATEWAY + "/api/users/roster/by-ids?organization_id=" + TestOrganization.ID))
                .andExpect(jsonPath("$.user_ids.length()").value(1))
                .andRespond(withSuccess("[{\"user_id\":\"" + ids.getLast() + "\",\"found\":true,"
                        + "\"email\":\"usuario138@example.com\"}]", MediaType.APPLICATION_JSON));

        var rows = client.fetchRosterByIds(ids, TestOrganization.ID);

        assertEquals(1, rows.size());
        assertEquals("usuario138@example.com", rows.getFirst().email());
    }

    @Test
    void usesTheOrganizationOfTheCurrentEventWhenNoHttpRequestExists() {
        expectTokenRequest(OTHER_ORGANIZATION);
        server.expect(once(), requestTo(GATEWAY + "/api/users/profile/u-2?organization_id=" + OTHER_ORGANIZATION))
                .andExpect(header("Authorization", "Bearer " + ServiceTokenProviderFixtures.ACCESS_TOKEN))
                .andRespond(withSuccess("{\"id\":\"u-2\"}", MediaType.APPLICATION_JSON));

        OrganizationScope.withEventOrganization(OTHER_ORGANIZATION,
                () -> assertNotNull(client.fetchProfile("u-2")));
    }

    @Test
    void rejectsServiceLookupWithoutAnOrganization() {
        assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> client.fetchProfile("u-1", null));
        assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> client.fetchProfilesByEmails(java.util.List.of("usuario136@example.com"), null));
        assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> client.fetchRosterByIds(java.util.List.of(UUID.randomUUID()), null));
    }

    @Test
    void readsBatchProfilesInsideTheRequestedOrganization() {
        expectTokenRequest(OTHER_ORGANIZATION);
        server.expect(once(), requestTo(GATEWAY + "/api/users/by-emails/contextual?organization_id="
                        + OTHER_ORGANIZATION))
                .andExpect(header("Authorization", "Bearer " + ServiceTokenProviderFixtures.ACCESS_TOKEN))
                .andExpect(jsonPath("$.emails[0]").value("usuario139@example.com"))
                .andRespond(withSuccess("[{\"user_id\":\"00000000-0000-4000-8000-000000000003\",\"email\":\"usuario139@example.com\","
                        + "\"full_name\":\"Ana\",\"status\":\"REGISTERED\"}]", MediaType.APPLICATION_JSON));

        var profiles = client.fetchProfilesByEmails(java.util.List.of("usuario139@example.com"), OTHER_ORGANIZATION);

        assertEquals(1, profiles.size());
        assertEquals("Ana", profiles.getFirst().fullName());
        assertEquals("REGISTERED", profiles.getFirst().status());
    }

    @Test
    void forwardsTheCallersSessionWithoutRequestingAServiceToken() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Cookie", "fu_at=session-token");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        server.expect(once(), requestTo(GATEWAY + "/api/users/me"))
                .andExpect(header("Cookie", "fu_at=session-token"))
                .andRespond(withSuccess("{\"email\":\"usuario136@example.com\"}", MediaType.APPLICATION_JSON));

        assertTrue(client.fetchOwnEmail().isPresent());
    }
}
