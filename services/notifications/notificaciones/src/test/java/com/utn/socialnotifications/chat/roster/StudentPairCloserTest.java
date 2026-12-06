package com.utn.socialnotifications.chat.roster;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.conversation.ArchiveEffect;
import com.utn.socialnotifications.chat.conversation.DirectPlan;
import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.conversation.RoomAccess;
import com.utn.socialnotifications.chat.conversation.RoomKind;
import com.utn.socialnotifications.chat.live.ChannelAccessNotice;
import com.utn.socialnotifications.chat.live.ChatDelivery;
import com.utn.socialnotifications.chat.model.ChannelStatus;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.model.ChatChannelMember;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class StudentPairCloserTest {

    private static final UUID CHANNEL = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID COURSE = UUID.fromString("00000000-0000-0000-0000-0000000000c1");
    private static final UUID OTHER = UUID.fromString("00000000-0000-0000-0000-0000000000c2");
    private static final UUID ADA = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
    private static final UUID BEA = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");

    @Mock
    private ChatChannelRepository channels;

    @Mock
    private ChatChannelMemberRepository members;

    @Mock
    private CourseRosterRepository roster;

    @Mock
    private ChatDelivery delivery;

    private StudentPairCloser closer;

    @BeforeEach
    void setUp() {
        closer = new StudentPairCloser(channels, members, roster, delivery);
    }

    @Test
    void theOnlySharedCourseClosesThePairAndNotifiesBothMembers() {
        ChatChannel channel = pair(COURSE);
        when(channels.findByCourseIdAndStatus(COURSE, ChannelStatus.ACTIVE)).thenReturn(List.of(channel));
        when(members.findByChannelIdAndLeftAtIsNull(CHANNEL)).thenReturn(List.of(member(ADA), member(BEA)));
        when(roster.findSharedActiveCourses(ADA, BEA)).thenReturn(List.of());

        closer.onCohortClosed(COURSE);

        assertEquals(ChannelStatus.READ_ONLY, channel.getStatus());
        ChannelAccessNotice notice = new ChannelAccessNotice(CHANNEL, ChannelStatus.READ_ONLY.name());
        verify(delivery).notifyChannelStatus(ADA, notice);
        verify(delivery).notifyChannelStatus(BEA, notice);
    }

    @Test
    void anotherActiveCourseKeepsTheChannelOpenAndMovesItsCourse() {
        ChatChannel channel = pair(COURSE);
        when(channels.findByCourseIdAndStatus(COURSE, ChannelStatus.ACTIVE)).thenReturn(List.of(channel));
        when(members.findByChannelIdAndLeftAtIsNull(CHANNEL)).thenReturn(List.of(member(ADA), member(BEA)));
        when(roster.findSharedActiveCourses(ADA, BEA)).thenReturn(List.of(OTHER));

        closer.onCohortClosed(COURSE);

        assertEquals(ChannelStatus.ACTIVE, channel.getStatus());
        assertEquals(OTHER, channel.getCourseId());
        verify(delivery, never()).notifyChannelStatus(any(UUID.class), any(ChannelAccessNotice.class));
    }

    @Test
    void aGroupChannelIsLeftAlone() {
        ChatChannel group = ChatChannel.fromPlan(CHANNEL, "curso",
                new DirectPlan(RoomKind.GROUP, COURSE, RoomAccess.OPEN, ArchiveEffect.UNTOUCHED, true, true, true),
                "group", Instant.parse("2026-03-08T04:00:00Z"), Organizations.ORG_A);
        when(channels.findByCourseIdAndStatus(COURSE, ChannelStatus.ACTIVE)).thenReturn(List.of(group));

        closer.onCohortClosed(COURSE);

        assertEquals(ChannelStatus.ACTIVE, group.getStatus());
        assertEquals(COURSE, group.getCourseId());
        verifyNoInteractions(members, roster, delivery);
    }

    private static ChatChannel pair(final UUID courseId) {
        return ChatChannel.fromPlan(CHANNEL, "ada y bea",
                new DirectPlan(RoomKind.STUDENT_PAIR, courseId, RoomAccess.OPEN,
                        ArchiveEffect.UNTOUCHED, false, false, false),
                "pair", Instant.parse("2026-03-08T04:00:00Z"), Organizations.ORG_A);
    }

    private static ChatChannelMember member(final UUID userId) {
        return new ChatChannelMember(UUID.randomUUID(), CHANNEL, userId, ParticipantRole.STUDENT,
                Instant.parse("2026-03-08T04:00:00Z"));
    }
}
