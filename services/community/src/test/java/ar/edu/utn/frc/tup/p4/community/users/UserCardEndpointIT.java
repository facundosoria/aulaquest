package ar.edu.utn.frc.tup.p4.community.users;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.integration.users.UserMiniProfile;
import ar.edu.utn.frc.tup.p4.community.integration.users.UsersClient;
import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.IdentityRequests;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.web.client.ResourceAccessException;

/**
 * Author card (HU-C5.2-T1) through the full security and web stack.
 * users-service is the mocked {@link UsersClient}; its HTTP contract, the 404
 * included, is covered by {@code UsersClientTest}, and the fifty-minute expiry
 * by {@code UserMiniProfilesTest}.
 */
class UserCardEndpointIT extends AbstractIntegrationTest {

    private final UUID author = UUID.randomUUID();

    @Test
    void anActiveAuthorGetsTheMiniProfileInSnakeCase() throws Exception {
        when(usersClient.miniProfile(eq(author), any())).thenReturn(Optional.of(new UserMiniProfile(author, "Ana María",
                "López", "anal", "https://garage.test/a?sig=1", null, "Backend")));

        mvc.perform(get(path(author)).with(asStudent()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.id").value(author.toString()))
                .andExpect(jsonPath("$.first_names").value("Ana María"))
                .andExpect(jsonPath("$.last_names").value("López"))
                .andExpect(jsonPath("$.github_username").value("anal"))
                .andExpect(jsonPath("$.avatar_url").value("https://garage.test/a?sig=1"))
                .andExpect(jsonPath("$.banner_url").isEmpty())
                .andExpect(jsonPath("$.description").value("Backend"));
    }

    @Test
    void anAccountUsersDoesNotShowIsDeactivated() throws Exception {
        when(usersClient.miniProfile(eq(author), any())).thenReturn(Optional.empty());

        mvc.perform(get(path(author)).with(asStudent()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DEACTIVATED"))
                .andExpect(jsonPath("$.id").value(author.toString()))
                .andExpect(jsonPath("$.first_names").isEmpty())
                .andExpect(jsonPath("$.avatar_url").isEmpty());
    }

    @Test
    void theSecondCardWithinTheTtlComesFromTheCache() throws Exception {
        when(usersClient.miniProfile(eq(author), any())).thenReturn(Optional.empty());

        mvc.perform(get(path(author)).with(asStudent())).andExpect(status().isOk());
        mvc.perform(get(path(author)).with(IdentityRequests.asUser(UUID.randomUUID(), "PROFESSOR")))
                .andExpect(status().isOk());

        verify(usersClient, times(1)).miniProfile(eq(author), any());
    }

    @Test
    void usersDownIsAServiceUnavailableThatTheNextRequestRetries() throws Exception {
        when(usersClient.miniProfile(eq(author), any())).thenThrow(new ResourceAccessException("Connection refused"));

        mvc.perform(get(path(author)).with(asStudent()))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string("Retry-After", "30"))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/service-unavailable"));
        mvc.perform(get(path(author)).with(asStudent())).andExpect(status().isServiceUnavailable());

        verify(usersClient, times(2)).miniProfile(eq(author), any());
    }

    @Test
    void aServiceCallerIsForbidden() throws Exception {
        mvc.perform(get(path(author)).with(IdentityRequests.asService("notifications-service")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/access-denied"));

        verify(usersClient, never()).miniProfile(any(), any());
    }

    @Test
    void anAnonymousCallerIsUnauthorized() throws Exception {
        mvc.perform(get(path(author))).andExpect(status().isUnauthorized());

        verify(usersClient, never()).miniProfile(any(), any());
    }

    @Test
    void anIdThatIsNotAUuidIsABadRequest() throws Exception {
        mvc.perform(get("/api/community/users/not-a-uuid/card").with(asStudent()))
                .andExpect(status().isBadRequest());

        verify(usersClient, never()).miniProfile(any(), any());
    }

    private static String path(final UUID userId) {
        return "/api/community/users/" + userId + "/card";
    }

    private static RequestPostProcessor asStudent() {
        return IdentityRequests.asUser(UUID.randomUUID(), "STUDENT");
    }
}
