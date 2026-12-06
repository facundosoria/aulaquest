package ar.edu.utn.frc.tup.p4.clients;

import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.startsWith;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.ExpectedCount.times;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class UsersDirectoryClientTest {

    private static final String GATEWAY = "http://gateway";
    private static final String TOKEN_PATH = GATEWAY + "/api/users/public/auth/token";
    private static final String SEARCH_PATH = GATEWAY + "/api/users/search";

    private MockRestServiceServer server;
    private UsersDirectoryClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl(GATEWAY);
        server = MockRestServiceServer.bindTo(builder).build();
        RestClient http = builder.build();
        client = new UsersDirectoryClient(http, ServiceTokenProviderFixtures.http(http, TOKEN_PATH));
    }

    @AfterEach
    void tearDown() {
        server.verify();
    }

    private void expectToken() {
        server.expect(once(), requestTo(TOKEN_PATH))
                .andExpect(jsonPath("$.scope").value("users.directory.search"))
                .andExpect(jsonPath("$.audience").value("users-service"))
                .andExpect(jsonPath("$.organization_id").value(TestOrganization.ID.toString()))
                .andRespond(withSuccess("{\"access_token\":\"" + ServiceTokenProviderFixtures.ACCESS_TOKEN
                        + "\",\"token_type\":\"Bearer\",\"expires_in\":300}", MediaType.APPLICATION_JSON));
    }

    private static String page(int totalPages, String... emails) {
        StringBuilder content = new StringBuilder();
        for (String email : emails) {
            content.append(content.isEmpty() ? "" : ",").append("{\"email\":\"").append(email).append("\"}");
        }
        return "{\"content\":[" + content + "],\"page\":0,\"size\":50,\"total_elements\":0,"
                + "\"total_pages\":" + totalPages + "}";
    }

    @Test
    void readsEveryPageOfTheSearchAndAnswersLowercaseEmailsOnce() {
        expectToken();
        server.expect(once(), requestTo(startsWith(SEARCH_PATH)))
                .andExpect(queryParam("page", "0"))
                .andExpect(queryParam("size", "50"))
                .andExpect(queryParam("organization_id", TestOrganization.ID.toString()))
                .andExpect(header("Authorization", "Bearer " + ServiceTokenProviderFixtures.ACCESS_TOKEN))
                .andRespond(withSuccess(page(2, "Ana@Test.com", "luis@test.com"), MediaType.APPLICATION_JSON));
        server.expect(once(), requestTo(startsWith(SEARCH_PATH)))
                .andExpect(queryParam("page", "1"))
                .andRespond(withSuccess(page(2, "ana@test.com", "eva@test.com"), MediaType.APPLICATION_JSON));

        List<String> emails = client.searchEmails("  ana lopez ", TestOrganization.ID);

        assertEquals(List.of("ana@test.com", "luis@test.com", "eva@test.com"), emails);
    }

    @Test
    void answersTheIdsOfTheMatchingAccountsToo() {
        UUID accountId = UUID.fromString("00000000-0000-4000-8000-000000000021");
        expectToken();
        server.expect(once(), requestTo(startsWith(SEARCH_PATH)))
                .andRespond(withSuccess("{\"content\":[{\"user_id\":\"" + accountId + "\",\"email\":\"Garcia@Test.com\"},"
                        + "{\"user_id\":\"not-an-id\"}],\"total_pages\":1}", MediaType.APPLICATION_JSON));

        UsersDirectoryClient.Matches matches = client.search("garcía", TestOrganization.ID);

        assertEquals(List.of("garcia@test.com"), matches.emails());
        assertEquals(List.of(accountId), matches.userIds());
    }

    @Test
    void stopsAtTheReadCap() {
        expectToken();
        server.expect(times(4), requestTo(startsWith(SEARCH_PATH)))
                .andRespond(withSuccess(page(9, "a@test.com"), MediaType.APPLICATION_JSON));

        assertEquals(List.of("a@test.com"), client.searchEmails("ana", TestOrganization.ID));
    }

    @Test
    void doesNotAskForATermUsersWouldReject() {
        assertTrue(client.searchEmails("a", TestOrganization.ID).isEmpty());
        assertTrue(client.searchEmails("uno dos tres cuatro cinco", TestOrganization.ID).isEmpty());
        assertTrue(client.searchEmails("x".repeat(101), TestOrganization.ID).isEmpty());
        assertTrue(client.searchEmails(null, TestOrganization.ID).isEmpty());
        assertTrue(client.searchEmails("ana", null).isEmpty());
    }

    @Test
    void answersEmptyWhenUsersFails() {
        expectToken();
        server.expect(once(), requestTo(startsWith(SEARCH_PATH))).andRespond(withServerError());

        assertTrue(client.searchEmails("ana", TestOrganization.ID).isEmpty());
    }
}
