package com.utn.socialnotifications.chat.retention.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.conversation.ArchiveEffect;
import com.utn.socialnotifications.chat.conversation.DirectPlan;
import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.conversation.RoomAccess;
import com.utn.socialnotifications.chat.conversation.RoomKind;
import com.utn.socialnotifications.chat.course.model.CourseMembershipProjection;
import com.utn.socialnotifications.chat.course.repository.CourseMembershipProjectionRepository;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.model.ChatChannelMember;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import com.utn.socialnotifications.chat.retention.event.ChatRetentionEventProducer;
import com.utn.socialnotifications.chat.retention.event.ChatRetentionStartedPayload;
import com.utn.socialnotifications.chat.retention.model.ChannelRetention;
import com.utn.socialnotifications.chat.retention.model.ChannelRetentionType;
import com.utn.socialnotifications.chat.retention.model.CourseRetentionProcessedEvent;
import com.utn.socialnotifications.chat.retention.model.RetentionStatus;
import com.utn.socialnotifications.chat.retention.policy.RetentionPolicyProvider;
import com.utn.socialnotifications.chat.retention.policy.RetentionPolicyUnavailableException;
import com.utn.socialnotifications.chat.retention.repository.ChannelRetentionRepository;
import com.utn.socialnotifications.chat.retention.repository.CourseRetentionProcessedEventRepository;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.time.Period;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/**
 * Unit tests for {@link RetentionStartServiceImpl} (HU 5/2 - T03).
 */
@DisplayName("HU 5/2 / T03 — Retention start service unit suite")
@SuppressWarnings({"PMD.CommentSize", "PMD.TooManyMethods"})
class RetentionStartServiceTest {

    private CourseRetentionProcessedEventRepository processedEvents;
    private ChatChannelRepository channelRepository;
    private ChatChannelMemberRepository memberRepository;
    private CourseMembershipProjectionRepository courseMembershipRepository;
    private ChannelRetentionRepository channelRetentionRepository;
    private ChatMessageRepository messageRepository;
    private RetentionPolicyProvider policyProvider;
    private RetentionExpirationCalculator expirationCalculator;
    private ChatRetentionEventProducer eventProducer;

    private RetentionStartServiceImpl service;

    private final UUID eventId = UUID.randomUUID();
    private final UUID courseId = UUID.randomUUID();
    private final Instant archivedAt = Instant.parse("2026-10-15T12:00:00Z");

    @BeforeEach
    void setUp() {
        processedEvents = mock(CourseRetentionProcessedEventRepository.class);
        channelRepository = mock(ChatChannelRepository.class);
        memberRepository = mock(ChatChannelMemberRepository.class);
        courseMembershipRepository = mock(CourseMembershipProjectionRepository.class);
        channelRetentionRepository = mock(ChannelRetentionRepository.class);
        messageRepository = mock(ChatMessageRepository.class);
        policyProvider = mock(RetentionPolicyProvider.class);
        expirationCalculator = new RetentionExpirationCalculator();
        eventProducer = mock(ChatRetentionEventProducer.class);

        when(policyProvider.retentionPeriod(Organizations.ORG_A)).thenReturn(Period.ofYears(5));

        service = new RetentionStartServiceImpl(
                processedEvents, channelRepository, memberRepository,
                courseMembershipRepository, channelRetentionRepository,
                messageRepository, policyProvider, expirationCalculator, eventProducer
        );
    }

    @Test
    @DisplayName("Repeated event with same event_id is skipped idempotently")
    void repeatedEventWithSameEventIdIsSkippedIdempotently() {
        when(processedEvents.existsById(eventId)).thenReturn(true);

        service.startRetentionForCourse(eventId, courseId, archivedAt);

        verify(channelRepository, never()).findByCourseId(any());
        verify(channelRetentionRepository, never()).save(any());
        verify(eventProducer, never()).publishRetentionStarted(any());
    }

    @Test
    @DisplayName("Course without channels finishes cleanly without error (BR-03)")
    void courseWithoutChannelsFinishesCleanlyWithoutError() {
        when(processedEvents.existsById(eventId)).thenReturn(false);
        when(channelRepository.findByCourseId(courseId)).thenReturn(List.of());

        service.startRetentionForCourse(eventId, courseId, archivedAt);

        verify(processedEvents).save(any(CourseRetentionProcessedEvent.class));
        verify(channelRetentionRepository, never()).save(any());
        verify(eventProducer, never()).publishRetentionStarted(any());
    }

    @Test
    @DisplayName("Social channels (GROUP, STUDENT_PAIR) are untouched (BR-01)")
    void socialChannelsAreUntouched() {
        final ChatChannel groupChannel = createChannel(UUID.randomUUID(), courseId, RoomKind.GROUP,
                ArchiveEffect.UNTOUCHED);
        final ChatChannel pairChannel = createChannel(UUID.randomUUID(), courseId, RoomKind.STUDENT_PAIR,
                ArchiveEffect.UNTOUCHED);

        when(processedEvents.existsById(eventId)).thenReturn(false);
        when(channelRepository.findByCourseId(courseId)).thenReturn(List.of(groupChannel, pairChannel));

        service.startRetentionForCourse(eventId, courseId, archivedAt);

        verify(channelRetentionRepository, never()).save(any());
        verify(messageRepository, never()).markChannelMessagesRetained(any());
        verify(eventProducer, never()).publishRetentionStarted(any());
        verify(processedEvents).save(any(CourseRetentionProcessedEvent.class));
    }

    @Test
    @DisplayName("Retains both STUDENT_TEACHER and TEACHER_TEACHER channels and emits Kafka events")
    void retainsBothStudentTeacherAndTeacherTeacherChannels() {
        final UUID studentTeacherChannelId = UUID.randomUUID();
        final UUID teacherTeacherChannelId = UUID.randomUUID();

        final ChatChannel stChannel = createChannel(studentTeacherChannelId, courseId,
                RoomKind.STUDENT_TEACHER, ArchiveEffect.RETAIN_UNDER_REGIME);
        final ChatChannel ttChannel = createChannel(teacherTeacherChannelId, courseId,
                RoomKind.STAFF, ArchiveEffect.RETAIN_UNDER_REGIME);

        final UUID teacher1 = UUID.randomUUID();
        final UUID teacher2 = UUID.randomUUID();
        final ChatChannelMember m1 = createMember(teacherTeacherChannelId, teacher1, ParticipantRole.PROFESSOR);
        final ChatChannelMember m2 = createMember(teacherTeacherChannelId, teacher2, ParticipantRole.PROFESSOR);

        when(processedEvents.existsById(eventId)).thenReturn(false);
        when(channelRepository.findByCourseId(courseId)).thenReturn(List.of(stChannel, ttChannel));
        when(channelRetentionRepository.existsById(any())).thenReturn(false);
        when(memberRepository.findByChannelIdAndLeftAtIsNull(teacherTeacherChannelId))
                .thenReturn(List.of(m1, m2));

        service.startRetentionForCourse(eventId, courseId, archivedAt);

        // Verify channel retention saved for both
        final ArgumentCaptor<ChannelRetention> retentionCaptor = ArgumentCaptor.forClass(ChannelRetention.class);
        verify(channelRetentionRepository, times(2)).save(retentionCaptor.capture());

        final List<ChannelRetention> savedRetentions = retentionCaptor.getAllValues();
        assertThat(savedRetentions).hasSize(2);

        final ChannelRetention stRetention = savedRetentions.stream()
                .filter(r -> r.getChannelId().equals(studentTeacherChannelId))
                .findFirst().orElseThrow();
        assertThat(stRetention.getChannelType()).isEqualTo(ChannelRetentionType.STUDENT_TEACHER);
        assertThat(stRetention.getRetentionStatus()).isEqualTo(RetentionStatus.VIGENTE);
        assertThat(stRetention.getRetentionPeriod()).isEqualTo("P5Y");
        assertThat(stRetention.getRetentionStartedAt()).isEqualTo(archivedAt);
        assertThat(stRetention.getRetentionExpiresAt()).isEqualTo(Instant.parse("2031-10-15T12:00:00Z"));

        final ChannelRetention ttRetention = savedRetentions.stream()
                .filter(r -> r.getChannelId().equals(teacherTeacherChannelId))
                .findFirst().orElseThrow();
        assertThat(ttRetention.getChannelType()).isEqualTo(ChannelRetentionType.TEACHER_TEACHER);

        // Verify messages marked retained
        verify(messageRepository).markChannelMessagesRetained(studentTeacherChannelId);
        verify(messageRepository).markChannelMessagesRetained(teacherTeacherChannelId);

        // Verify Kafka events dispatched
        final ArgumentCaptor<ChatRetentionStartedPayload> payloadCaptor =
                ArgumentCaptor.forClass(ChatRetentionStartedPayload.class);
        verify(eventProducer, times(2)).publishRetentionStarted(payloadCaptor.capture());

        final List<ChatRetentionStartedPayload> payloads = payloadCaptor.getAllValues();
        assertThat(payloads).hasSize(2);

        final ChatRetentionStartedPayload stPayload = payloads.stream()
                .filter(p -> p.channelId().equals(studentTeacherChannelId))
                .findFirst().orElseThrow();
        assertThat(stPayload.channelType()).isEqualTo(ChannelRetentionType.STUDENT_TEACHER);
        assertThat(stPayload.courseId()).isEqualTo(courseId);
        assertThat(stPayload.retentionStatus()).isEqualTo(RetentionStatus.VIGENTE);
        assertThat(stPayload.decisionAt()).isNull();
        assertThat(stPayload.decisionBy()).isNull();

        verify(processedEvents).save(any(CourseRetentionProcessedEvent.class));
    }

    @Test
    @DisplayName("Existing ChannelRetention prevents duplicate retention record and duplicate event")
    void existingRetentionRecordPreventsDuplicateChannelRetention() {
        final UUID channelId = UUID.randomUUID();
        final ChatChannel channel = createChannel(channelId, courseId, RoomKind.STUDENT_TEACHER,
                ArchiveEffect.RETAIN_UNDER_REGIME);

        when(processedEvents.existsById(eventId)).thenReturn(false);
        when(channelRepository.findByCourseId(courseId)).thenReturn(List.of(channel));
        when(channelRetentionRepository.existsById(channelId)).thenReturn(true);

        service.startRetentionForCourse(eventId, courseId, archivedAt);

        verify(channelRetentionRepository, never()).save(any());
        verify(messageRepository, never()).markChannelMessagesRetained(any());
        verify(eventProducer, never()).publishRetentionStarted(any());
        verify(processedEvents).save(any(CourseRetentionProcessedEvent.class));
    }

    @Test
    @DisplayName("Resolves teacher role via membership projection fallback when member role is null")
    void resolvesTeacherRoleViaMembershipProjectionFallback() {
        final UUID channelId = UUID.randomUUID();
        final UUID teacherId = UUID.randomUUID();
        final ChatChannel channel = createChannel(channelId, courseId, RoomKind.STAFF,
                ArchiveEffect.RETAIN_UNDER_REGIME);

        final ChatChannelMember memberWithNullRole = createMember(channelId, teacherId, null);

        when(processedEvents.existsById(eventId)).thenReturn(false);
        when(channelRepository.findByCourseId(courseId)).thenReturn(List.of(channel));
        when(channelRetentionRepository.existsById(channelId)).thenReturn(false);
        when(memberRepository.findByChannelIdAndLeftAtIsNull(channelId)).thenReturn(List.of(memberWithNullRole));
        when(courseMembershipRepository.findByCourseIdAndUserId(courseId, teacherId))
                .thenReturn(Optional.of(new CourseMembershipProjection(courseId, teacherId,
                        ParticipantRole.PROFESSOR, Instant.now())));

        service.startRetentionForCourse(eventId, courseId, archivedAt);

        final ArgumentCaptor<ChannelRetention> captor = ArgumentCaptor.forClass(ChannelRetention.class);
        verify(channelRetentionRepository).save(captor.capture());
        assertThat(captor.getValue().getChannelType()).isEqualTo(ChannelRetentionType.TEACHER_TEACHER);
    }

    @Test
    @DisplayName("When the outbox write fails, exception is thrown and event is not marked as processed")
    void outboxWriteFailureThrowsAndDoesNotMarkProcessed() {
        final UUID channelId = UUID.randomUUID();
        final ChatChannel channel = createChannel(channelId, courseId, RoomKind.STUDENT_TEACHER,
                ArchiveEffect.RETAIN_UNDER_REGIME);

        when(processedEvents.existsById(eventId)).thenReturn(false);
        when(channelRepository.findByCourseId(courseId)).thenReturn(List.of(channel));
        when(channelRetentionRepository.existsById(channelId)).thenReturn(false);

        doThrow(new IllegalStateException("Could not serialize chat event"))
                .when(eventProducer).publishRetentionStarted(any());

        assertThrows(IllegalStateException.class, () ->
                service.startRetentionForCourse(eventId, courseId, archivedAt));

        verify(processedEvents, never()).save(any());
    }

    @Test
    @DisplayName("Assigns retention until to AI messages in all channels of archived course (HU 5/4 - T02)")
    void assignsRetentionUntilToAiMessagesInAllChannels() {
        final UUID groupChannelId = UUID.randomUUID();
        final ChatChannel groupChannel = createChannel(groupChannelId, courseId, RoomKind.GROUP,
                ArchiveEffect.UNTOUCHED);

        when(processedEvents.existsById(eventId)).thenReturn(false);
        when(channelRepository.findByCourseId(courseId)).thenReturn(List.of(groupChannel));

        service.startRetentionForCourse(eventId, courseId, archivedAt);

        final Instant expectedExpiresAt = expirationCalculator.calculateExpiration(archivedAt, Period.ofYears(5));
        verify(messageRepository).assignAiRetentionUntil(groupChannelId, expectedExpiresAt);
    }

    @Test
    @DisplayName("Without a usable PAR-16 nothing is retained or recorded: the event can be retried")
    void missingRetentionPeriodFailsWithoutRetainingAnything() {
        final ChatChannel channel = createChannel(UUID.randomUUID(), courseId, RoomKind.STUDENT_TEACHER,
                ArchiveEffect.RETAIN_UNDER_REGIME);
        when(processedEvents.existsById(eventId)).thenReturn(false);
        when(channelRepository.findByCourseId(courseId)).thenReturn(List.of(channel));
        when(policyProvider.retentionPeriod(Organizations.ORG_A))
                .thenThrow(new RetentionPolicyUnavailableException(Organizations.ORG_A, "PAR-16", "no value"));

        assertThrows(RetentionPolicyUnavailableException.class,
                () -> service.startRetentionForCourse(eventId, courseId, archivedAt));

        verify(channelRetentionRepository, never()).save(any());
        verify(messageRepository, never()).markChannelMessagesRetained(any());
        verify(processedEvents, never()).save(any(CourseRetentionProcessedEvent.class));
        verify(eventProducer, never()).publishRetentionStarted(any());
    }

    @Test
    @DisplayName("The PAR-16 period is read for the organization that owns the channels")
    void retentionPeriodIsReadForTheOwningOrganization() {
        final ChatChannel channel = createChannel(UUID.randomUUID(), courseId, RoomKind.STUDENT_TEACHER,
                ArchiveEffect.RETAIN_UNDER_REGIME);
        when(processedEvents.existsById(eventId)).thenReturn(false);
        when(channelRepository.findByCourseId(courseId)).thenReturn(List.of(channel));
        when(channelRetentionRepository.existsById(any())).thenReturn(false);

        service.startRetentionForCourse(eventId, courseId, archivedAt);

        verify(policyProvider).retentionPeriod(Organizations.ORG_A);
        verify(policyProvider, never()).retentionPeriod(Organizations.ORG_B);
    }

    @Test
    @DisplayName("Channels of one course that belong to different organizations are refused")
    void channelsOfDifferentOrganizationsAreRefused() {
        final DirectPlan plan = new DirectPlan(RoomKind.STUDENT_TEACHER, courseId, RoomAccess.OPEN,
                ArchiveEffect.RETAIN_UNDER_REGIME, false, false, true);
        final ChatChannel foreign = ChatChannel.fromPlan(UUID.randomUUID(), "other", plan, "key-other",
                Instant.now(), Organizations.ORG_B);
        final ChatChannel own = createChannel(UUID.randomUUID(), courseId, RoomKind.STUDENT_TEACHER,
                ArchiveEffect.RETAIN_UNDER_REGIME);
        when(processedEvents.existsById(eventId)).thenReturn(false);
        when(channelRepository.findByCourseId(courseId)).thenReturn(List.of(own, foreign));

        assertThrows(IllegalStateException.class,
                () -> service.startRetentionForCourse(eventId, courseId, archivedAt));

        verify(policyProvider, never()).retentionPeriod(any());
        verify(channelRetentionRepository, never()).save(any());
    }

    private ChatChannel createChannel(final UUID id, final UUID targetCourseId,
                                      final RoomKind kind, final ArchiveEffect effect) {
        final DirectPlan plan = new DirectPlan(kind, targetCourseId, RoomAccess.OPEN, effect, false, false, true);
        return ChatChannel.fromPlan(id, "test-channel", plan, "key-" + id, Instant.now(), Organizations.ORG_A);
    }

    private ChatChannelMember createMember(final UUID channelId, final UUID userId, final ParticipantRole role) {
        final ChatChannelMember member = mock(ChatChannelMember.class);
        when(member.getChannelId()).thenReturn(channelId);
        when(member.getUserId()).thenReturn(userId);
        when(member.getMemberRole()).thenReturn(role);
        return member;
    }
}
