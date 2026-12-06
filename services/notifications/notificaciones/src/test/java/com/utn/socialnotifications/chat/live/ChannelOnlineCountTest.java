package com.utn.socialnotifications.chat.live;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.course.model.CourseMembershipProjection;
import com.utn.socialnotifications.chat.course.repository.CourseMembershipProjectionRepository;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.support.ChatFixtures;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * How many people of the course are online, under a group chat's title (HU3/18, T03).
 *
 * <p>It counts the members of the course who have the application open, not the ones looking at
 * this room: that is what the story asks for, and it is why the per-channel presence cannot answer
 * it.</p>
 */
@DisplayName("HU3/18 / T03 — Online count of a group chat")
class ChannelOnlineCountTest {

    private final UUID channelId = UUID.randomUUID();
    private final UUID courseId = UUID.randomUUID();
    private final UUID ana = UUID.randomUUID();
    private final UUID bruno = UUID.randomUUID();
    private final UUID sofia = UUID.randomUUID();

    private ChatUserPresence presence;
    private CourseMembershipProjectionRepository memberships;
    private ChatChannelRepository channels;
    private ChatChannelMemberRepository channelMembers;
    private ChatUserPresenceService service;

    @BeforeEach
    void setUp() {
        presence = mock(ChatUserPresence.class);
        memberships = mock(CourseMembershipProjectionRepository.class);
        channels = mock(ChatChannelRepository.class);
        channelMembers = mock(ChatChannelMemberRepository.class);
        service = new ChatUserPresenceService(presence, memberships,
                mock(com.utn.socialnotifications.chat.directory.global.DirectoryPersonRepository.class),
                channels, channelMembers);
        memberOfTheChannel(ana);
    }

    @Test
    @DisplayName("Counts the people of the course who have the application open")
    void countsThePeopleOfTheCourseWhoHaveTheApplicationOpen() {
        courseChannelWithMembers(ana, bruno, sofia);
        when(presence.onlineAmong(any())).thenReturn(Optional.of(Set.of(ana, sofia)));

        assertThat(service.onlineCountOf(channelId, ana)).isEqualTo(new ChannelOnlineCount(true, 2));
    }

    @Test
    @DisplayName("Nobody online is a real zero, not a missing answer")
    void nobodyOnlineIsARealZero() {
        courseChannelWithMembers(ana, bruno);
        when(presence.onlineAmong(any())).thenReturn(Optional.of(Set.of()));

        assertThat(service.onlineCountOf(channelId, ana)).isEqualTo(new ChannelOnlineCount(true, 0));
    }

    @Test
    @DisplayName("Only the course is asked about, so nobody from outside it is counted")
    void onlyTheCourseIsAskedAbout() {
        courseChannelWithMembers(ana, bruno);
        when(presence.onlineAmong(List.of(ana, bruno))).thenReturn(Optional.of(Set.of(ana)));

        // Had it asked about anybody else, the stub above would not have matched.
        assertThat(service.onlineCountOf(channelId, ana)).isEqualTo(new ChannelOnlineCount(true, 1));
    }

    @Test
    @DisplayName("Somebody outside the chat gets no data, and the count is never computed")
    void somebodyOutsideTheChatGetsNoData() {
        courseChannelWithMembers(ana, bruno);

        // Same choice the sibling endpoint makes: an outsider is told nothing, not even whether the
        // channel exists.
        assertThat(service.onlineCountOf(channelId, sofia)).isEqualTo(ChannelOnlineCount.noData());
        verifyNoInteractions(presence);
    }

    @Test
    @DisplayName("With presence unavailable the answer is no data, not zero")
    void withPresenceUnavailableTheAnswerIsNoData() {
        courseChannelWithMembers(ana, bruno);
        when(presence.onlineAmong(any())).thenReturn(Optional.empty());

        assertThat(service.onlineCountOf(channelId, ana)).isEqualTo(ChannelOnlineCount.noData());
    }

    @Test
    @DisplayName("A channel with no course has no course to count")
    void aChannelWithNoCourseHasNoCourseToCount() {
        when(channels.findById(channelId)).thenReturn(Optional.of(ChatFixtures.channel(channelId, "staff")));

        assertThat(service.onlineCountOf(channelId, ana)).isEqualTo(ChannelOnlineCount.noData());
        verifyNoInteractions(presence);
    }

    @Test
    @DisplayName("An unknown channel gets no data rather than a refusal")
    void anUnknownChannelGetsNoData() {
        when(channels.findById(channelId)).thenReturn(Optional.empty());

        assertThat(service.onlineCountOf(channelId, ana)).isEqualTo(ChannelOnlineCount.noData());
        verifyNoInteractions(presence);
    }

    private void courseChannelWithMembers(final UUID... members) {
        final ChatChannel channel = ChatFixtures.courseChannel(channelId, "group", courseId);
        when(channels.findById(channelId)).thenReturn(Optional.of(channel));
        when(memberships.findByCourseIdAndActiveTrue(courseId)).thenReturn(
                List.of(members).stream()
                        .map(member -> new CourseMembershipProjection(courseId, member,
                                ParticipantRole.STUDENT, Instant.now()))
                        .toList());
    }

    private void memberOfTheChannel(final UUID userId) {
        when(channelMembers.existsByChannelIdAndUserIdAndLeftAtIsNull(channelId, userId)).thenReturn(true);
    }
}
