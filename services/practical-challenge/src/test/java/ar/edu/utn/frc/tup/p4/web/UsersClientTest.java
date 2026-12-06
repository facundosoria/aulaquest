package ar.edu.utn.frc.tup.p4.web;

import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.config.ServiceTokenClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class UsersClientTest {

    private static final UUID ORGANIZATION = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final String PROFILE_URL = "http://gateway.test/api/users/profile/u-1?organization_id=" + ORGANIZATION;

    private MockRestServiceServer server;
    private UsersClient client;
    private ServiceTokenClient tokens;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://gateway.test");
        server = MockRestServiceServer.bindTo(builder).build();
        tokens = mock(ServiceTokenClient.class);
        OrganizationAccess organizations = mock(OrganizationAccess.class);
        when(organizations.currentPersonOrganization()).thenReturn(ORGANIZATION);
        when(tokens.tokenForGatewayPeer("users-service", "users.profile.read", ORGANIZATION)).thenReturn("tok-1");
        client = new UsersClient(builder.build(), tokens, organizations);
    }

    @Test
    void requestsTokenAndProfileThroughGateway() {
        server.expect(requestTo(PROFILE_URL))
                .andExpect(header("Authorization", "Bearer tok-1"))
                .andRespond(withSuccess("{\"id\":\"u-1\"}", MediaType.APPLICATION_JSON));

        Map<String, Object> result = client.fetchUserProfile("u-1");

        assertThat(result).containsEntry("token", "obtained");
        assertThat(result.get("profile")).isInstanceOf(Map.class);
        server.verify();
    }

    @Test
    void recordsFailureWhenTokenProviderFails() {
        when(tokens.tokenForGatewayPeer("users-service", "users.profile.read", ORGANIZATION))
                .thenThrow(new IllegalStateException("token unavailable"));

        Map<String, Object> result = client.fetchUserProfile("u-1");

        assertThat(result.get("token")).asString().startsWith("FAILED");
        assertThat(result).doesNotContainKey("profile");
        server.verify();
    }

    @Test
    void recordsFailureWhenProfileCallFails() {
        server.expect(requestTo(PROFILE_URL))
                .andRespond(withServerError());

        Map<String, Object> result = client.fetchUserProfile("u-1");

        assertThat(result).containsEntry("token", "obtained");
        assertThat(result.get("profile")).asString().startsWith("FAILED");
    }
}
