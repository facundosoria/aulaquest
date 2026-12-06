package ar.edu.utn.frc.tup.p4.community.users.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.integration.users.UserMiniProfile;
import ar.edu.utn.frc.tup.p4.community.integration.users.UserMiniProfiles;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.ErrorTypes;
import ar.edu.utn.frc.tup.p4.community.users.dtos.UserCardResponse;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;

class UserCardServiceTest {

    private final UUID userId = UUID.randomUUID();
    private UserMiniProfiles profiles;
    private UserCardService service;

    @BeforeEach
    void setUp() {
        profiles = mock(UserMiniProfiles.class);
        service = new UserCardService(profiles);
    }

    @Test
    void anActiveAccountGetsEveryFieldOfTheMiniProfile() {
        when(profiles.find(userId)).thenReturn(Optional.of(new UserMiniProfile(userId, "Ana María", "López",
                "anal", "https://garage.test/a", "https://garage.test/b", "Backend")));

        assertThat(service.card(userId)).isEqualTo(new UserCardResponse(UserCardResponse.Status.ACTIVE, userId,
                "Ana María", "López", "anal", "https://garage.test/a", "https://garage.test/b", "Backend"));
    }

    @Test
    void anAccountUsersDoesNotShowIsDeactivated() {
        when(profiles.find(userId)).thenReturn(Optional.empty());

        assertThat(service.card(userId)).isEqualTo(new UserCardResponse(UserCardResponse.Status.DEACTIVATED,
                userId, null, null, null, null, null, null));
    }

    @Test
    void usersUnreachableIsAServiceUnavailableWithRetryAfter() {
        when(profiles.find(userId)).thenThrow(new ResourceAccessException("Read timed out"));

        assertServiceUnavailable();
    }

    @Test
    void usersAnsweringAnErrorIsAServiceUnavailable() {
        when(profiles.find(userId)).thenThrow(new HttpServerErrorException(HttpStatus.BAD_GATEWAY));

        assertServiceUnavailable();
    }

    @Test
    void aMissingServiceTokenIsAServiceUnavailable() {
        when(profiles.find(userId)).thenThrow(new IllegalStateException("The token response carries no access_token"));

        assertServiceUnavailable();
    }

    private void assertServiceUnavailable() {
        final CommunityException failure = catchThrowableOfType(CommunityException.class, () -> service.card(userId));

        assertThat(failure.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(failure.getType()).isEqualTo(ErrorTypes.SERVICE_UNAVAILABLE);
        assertThat(failure.getRetryAfterSeconds()).isEqualTo(UserCardService.RETRY_AFTER_SECONDS);
        assertThat(failure.getMessage()).doesNotContain("token");
    }
}
