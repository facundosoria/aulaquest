package com.utn.socialnotifications.chat.live;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.course.repository.CourseMembershipProjectionRepository;
import com.utn.socialnotifications.chat.directory.global.DirectoryPersonRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.web.InvalidChatRequestException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Reading the presence of several people at once, with the visibility rule applied (HU3/18, T02).
 *
 * <p>The chat is global, so every student and professor the directory lists shows online or
 * offline, whatever course they are in. The distinction that matters is between "offline" and "no
 * data": somebody the directory does not list, and somebody whose presence could not be read, both
 * answer unknown.</p>
 */
@DisplayName("HU3/18 / T02 — Presence of several people")
class ChatUserPresenceServiceTest {

    private final UUID bruno = UUID.randomUUID();
    private final UUID stranger = UUID.randomUUID();

    private ChatUserPresence presence;
    private DirectoryPersonRepository directory;
    private ChatUserPresenceService service;

    @BeforeEach
    void setUp() {
        presence = mock(ChatUserPresence.class);
        directory = mock(DirectoryPersonRepository.class);
        // The memberships and channel repositories only serve the group counter, which has its own test.
        service = new ChatUserPresenceService(presence, mock(CourseMembershipProjectionRepository.class), directory,
                mock(ChatChannelRepository.class), mock(ChatChannelMemberRepository.class));
    }

    @Test
    @DisplayName("Somebody of the directory who is connected reads online, shared course or not")
    void somebodyOfTheDirectoryWhoIsConnectedReadsOnline() {
        visible(bruno);
        when(presence.onlineAmong(any())).thenReturn(Optional.of(Set.of(bruno)));

        assertThat(service.statusOf(List.of(bruno)))
                .containsExactly(new UserPresenceView(bruno, UserPresenceStatus.ONLINE));
    }

    @Test
    @DisplayName("Somebody of the directory who is not connected reads offline")
    void somebodyOfTheDirectoryWhoIsNotConnectedReadsOffline() {
        visible(bruno);
        when(presence.onlineAmong(any())).thenReturn(Optional.of(Set.of()));

        assertThat(service.statusOf(List.of(bruno)))
                .containsExactly(new UserPresenceView(bruno, UserPresenceStatus.OFFLINE));
    }

    @Test
    @DisplayName("Somebody the directory does not list reads unknown, never offline")
    void somebodyTheDirectoryDoesNotListReadsUnknown() {
        visible(bruno);
        when(presence.onlineAmong(any())).thenReturn(Optional.of(Set.of(bruno)));

        // An admin, an inactive account or an unknown id: answering offline would already say the
        // account exists and is not connected. Unknown says nothing at all, which is the point.
        assertThat(service.statusOf(List.of(bruno, stranger)))
                .containsExactly(new UserPresenceView(bruno, UserPresenceStatus.ONLINE),
                        new UserPresenceView(stranger, UserPresenceStatus.UNKNOWN));
    }

    @Test
    @DisplayName("Somebody not visible is never asked about to Redis")
    void somebodyNotVisibleIsNeverAskedAboutToRedis() {
        visible(bruno);
        when(presence.onlineAmong(any())).thenReturn(Optional.of(Set.of()));

        service.statusOf(List.of(bruno, stranger));

        verify(presence).onlineAmong(eq(List.of(bruno)));
    }

    @Test
    @DisplayName("With no presence data even a visible person reads unknown")
    void withNoPresenceDataEvenAVisiblePersonReadsUnknown() {
        visible(bruno);
        when(presence.onlineAmong(any())).thenReturn(Optional.empty());

        assertThat(service.statusOf(List.of(bruno)))
                .containsExactly(new UserPresenceView(bruno, UserPresenceStatus.UNKNOWN));
    }

    @Test
    @DisplayName("The answer keeps the order asked and repeats nobody")
    void theAnswerKeepsTheOrderAskedAndRepeatsNobody() {
        visible(bruno, stranger);
        when(presence.onlineAmong(any())).thenReturn(Optional.of(Set.of(stranger)));

        assertThat(service.statusOf(List.of(stranger, bruno, stranger)))
                .containsExactly(new UserPresenceView(stranger, UserPresenceStatus.ONLINE),
                        new UserPresenceView(bruno, UserPresenceStatus.OFFLINE));
    }

    @Test
    @DisplayName("Asking about nobody answers nothing and touches nothing")
    void askingAboutNobodyAnswersNothingAndTouchesNothing() {
        assertThat(service.statusOf(List.of())).isEmpty();

        verifyNoInteractions(presence, directory);
    }

    @Test
    @DisplayName("Asking about more people than the cap is rejected")
    void askingAboutMorePeopleThanTheCapIsRejected() {
        final List<UUID> tooMany = new ArrayList<>();
        for (int person = 0; person <= ChatUserPresenceService.MAX_USER_IDS; person++) {
            tooMany.add(UUID.randomUUID());
        }

        assertThatThrownBy(() -> service.statusOf(tooMany))
                .isInstanceOf(InvalidChatRequestException.class);

        verifyNoInteractions(presence, directory);
    }

    @Test
    @DisplayName("Exactly the cap is accepted")
    void exactlyTheCapIsAccepted() {
        final List<UUID> atTheCap = new ArrayList<>();
        for (int person = 0; person < ChatUserPresenceService.MAX_USER_IDS; person++) {
            atTheCap.add(UUID.randomUUID());
        }
        when(directory.findListedIds(any())).thenReturn(List.of());
        when(presence.onlineAmong(any())).thenReturn(Optional.of(Set.of()));

        assertThat(service.statusOf(atTheCap)).hasSize(ChatUserPresenceService.MAX_USER_IDS);
    }

    /**
     * Makes the directory list these people.
     *
     * @param peers active students or professors.
     */
    private void visible(final UUID... peers) {
        final List<UUID> ids = List.of(peers);
        when(directory.findListedIds(any(Collection.class)))
                .thenAnswer(invocation -> {
                    final Collection<UUID> asked = invocation.getArgument(0);
                    return ids.stream().filter(asked::contains).toList();
                });
    }
}
