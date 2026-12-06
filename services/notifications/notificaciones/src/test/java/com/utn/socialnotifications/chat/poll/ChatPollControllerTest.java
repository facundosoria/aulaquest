package com.utn.socialnotifications.chat.poll;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;

/** The poll endpoints pass the caller through, and only staff roles see a poll as staff. */
class ChatPollControllerTest {

    private final ChatPollService service = mock(ChatPollService.class);
    private final ChatPollController controller = new ChatPollController(service);

    private final UUID poll = UUID.randomUUID();
    private final UUID user = UUID.randomUUID();
    private final ChatPollResponse response = mock(ChatPollResponse.class);

    @Test
    void createsAndVotesForTheCaller() {
        final UUID channel = UUID.randomUUID();
        final CreatePollRequest create = mock(CreatePollRequest.class);
        final VotePollRequest vote = mock(VotePollRequest.class);
        when(service.create(channel, user, create)).thenReturn(response);
        when(service.vote(poll, user, vote)).thenReturn(response);

        assertThat(controller.create(channel, user, create)).isSameAs(response);
        assertThat(controller.vote(poll, user, vote)).isSameAs(response);
    }

    @Test
    void professorsTeachersAndAdminsAreStaff() {
        for (final String role : new String[] {"ROLE_PROFESSOR", "ROLE_TEACHER", "ROLE_ADMIN"}) {
            controller.close(poll, user, as("ROLE_OTHER", role));
        }

        verify(service, times(3)).close(poll, user, true);
    }

    @Test
    void studentsAndAnonymousCallersAreNot() {
        controller.get(poll, user, as("ROLE_STUDENT"));
        controller.get(poll, user, null);

        verify(service, times(2)).get(poll, user, false);
    }

    private static Authentication as(final String... roles) {
        return UsernamePasswordAuthenticationToken.authenticated("u", null, AuthorityUtils.createAuthorityList(roles));
    }
}
