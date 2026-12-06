package com.utn.socialnotifications.chat.retention.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.conversation.ArchiveEffect;
import com.utn.socialnotifications.chat.conversation.DirectPlan;
import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.conversation.RoomAccess;
import com.utn.socialnotifications.chat.conversation.RoomKind;
import com.utn.socialnotifications.chat.course.repository.CourseMembershipProjectionRepository;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.model.ChatChannelMember;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import com.utn.socialnotifications.chat.retention.event.ChatRetentionEventProducer;
import com.utn.socialnotifications.chat.retention.model.ChannelRetention;
import com.utn.socialnotifications.chat.retention.model.ChannelRetentionType;
import com.utn.socialnotifications.chat.retention.policy.RetentionPolicyProvider;
import com.utn.socialnotifications.chat.retention.repository.ChannelRetentionRepository;
import com.utn.socialnotifications.chat.retention.repository.CourseRetentionProcessedEventRepository;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.time.Period;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** Which staff and direct rooms keep academic retention, judged by their members or their archive effect. */
class RetentionStartChannelTypeTest {

    private final ChatChannelRepository channels = mock(ChatChannelRepository.class);
    private final ChatChannelMemberRepository members = mock(ChatChannelMemberRepository.class);
    private final CourseMembershipProjectionRepository memberships = mock(CourseMembershipProjectionRepository.class);
    private final ChannelRetentionRepository retentions = mock(ChannelRetentionRepository.class);
    private final ChatRetentionEventProducer events = mock(ChatRetentionEventProducer.class);
    private RetentionStartServiceImpl service;

    private final UUID event = UUID.randomUUID();
    private final UUID course = UUID.randomUUID();
    private final Instant archivedAt = Instant.parse("2026-10-15T12:00:00Z");

    @BeforeEach
    void setUp() {
        final RetentionPolicyProvider policy = mock(RetentionPolicyProvider.class);
        when(policy.retentionPeriod(Organizations.ORG_A)).thenReturn(Period.ofYears(5));
        service = new RetentionStartServiceImpl(mock(CourseRetentionProcessedEventRepository.class), channels,
                members, memberships, retentions, mock(ChatMessageRepository.class), policy,
                new RetentionExpirationCalculator(), events);
        when(memberships.findByCourseIdAndUserId(any(), any())).thenReturn(Optional.empty());
    }

    @Test
    void anEmptyRoomUnderTheRegimeIsRetainedAsStudentTeacher() {
        final ChatChannel room = room(RoomKind.DIRECT, ArchiveEffect.RETAIN_UNDER_REGIME, List.of());

        service.startRetentionForCourse(event, course, archivedAt);

        assertThat(retained(room)).isEqualTo(ChannelRetentionType.STUDENT_TEACHER);
    }

    @Test
    void anEmptyRoomOutsideTheRegimeIsSkipped() {
        room(RoomKind.DIRECT, ArchiveEffect.UNTOUCHED, List.of());

        service.startRetentionForCourse(event, course, archivedAt);

        verify(retentions, never()).save(any());
    }

    @Test
    void aStudentAndAProfessorMakeAStudentTeacherRoom() {
        final List<ChatChannelMember> people = List.of(member(ParticipantRole.STUDENT),
                member(ParticipantRole.PROFESSOR));
        final ChatChannel room = room(RoomKind.STAFF, ArchiveEffect.UNTOUCHED, people);

        service.startRetentionForCourse(event, course, archivedAt);

        assertThat(retained(room)).isEqualTo(ChannelRetentionType.STUDENT_TEACHER);
    }

    @Test
    void membersWithoutAKnownMixFallBackToTheArchiveEffect() {
        final List<ChatChannelMember> people = List.of(member(ParticipantRole.STUDENT), member(null));
        final ChatChannel room = room(RoomKind.STAFF, ArchiveEffect.RETAIN_UNDER_REGIME, people);

        service.startRetentionForCourse(event, course, archivedAt);

        assertThat(retained(room)).isEqualTo(ChannelRetentionType.STUDENT_TEACHER);
    }

    @Test
    void membersWithoutAKnownMixOutsideTheRegimeAreSkipped() {
        final List<ChatChannelMember> people = List.of(member(null));
        room(RoomKind.STAFF, ArchiveEffect.UNTOUCHED, people);

        service.startRetentionForCourse(event, course, archivedAt);

        verify(retentions, never()).save(any());
    }

    private ChatChannel room(final RoomKind kind, final ArchiveEffect effect, final List<ChatChannelMember> people) {
        final DirectPlan plan = new DirectPlan(kind, course, RoomAccess.OPEN, effect, false, false, true);
        final UUID id = UUID.randomUUID();
        final ChatChannel channel = ChatChannel.fromPlan(id, "room", plan, "key-" + id, Instant.now(),
                Organizations.ORG_A);
        when(channels.findByCourseId(course)).thenReturn(List.of(channel));
        when(members.findByChannelIdAndLeftAtIsNull(id)).thenReturn(people);
        return channel;
    }

    private static ChatChannelMember member(final ParticipantRole role) {
        final ChatChannelMember member = mock(ChatChannelMember.class);
        when(member.getUserId()).thenReturn(UUID.randomUUID());
        when(member.getMemberRole()).thenReturn(role);
        return member;
    }

    private ChannelRetentionType retained(final ChatChannel room) {
        final ArgumentCaptor<ChannelRetention> saved = ArgumentCaptor.forClass(ChannelRetention.class);
        verify(retentions).save(saved.capture());
        assertThat(saved.getValue().getChannelId()).isEqualTo(room.getId());
        return saved.getValue().getChannelType();
    }
}
