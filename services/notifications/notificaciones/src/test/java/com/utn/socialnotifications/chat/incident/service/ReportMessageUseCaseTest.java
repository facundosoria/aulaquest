package com.utn.socialnotifications.chat.incident.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.message.MessageNotFoundException;
import com.utn.socialnotifications.chat.security.MissingUserIdentityException;
import com.utn.socialnotifications.chat.incident.dto.ChatMessageReportedPayload;
import com.utn.socialnotifications.chat.incident.dto.ReportMessageRequest;
import com.utn.socialnotifications.chat.conversation.RoomKind;
import com.utn.socialnotifications.chat.incident.exception.CannotReportOwnMessageException;
import com.utn.socialnotifications.chat.incident.exception.CannotReportStudentPairMessageException;
import com.utn.socialnotifications.chat.incident.exception.NotChannelMemberException;
import com.utn.socialnotifications.chat.incident.model.ChatIncident;
import com.utn.socialnotifications.chat.incident.model.ChatIncidentReason;
import com.utn.socialnotifications.chat.incident.model.ChatIncidentStatus;
import com.utn.socialnotifications.chat.incident.model.ReportReason;
import com.utn.socialnotifications.chat.incident.ratelimit.ReportRateLimiter;
import com.utn.socialnotifications.chat.incident.repository.ChatIncidentRepository;
import com.utn.socialnotifications.chat.message.thread.ThreadContext;
import com.utn.socialnotifications.chat.message.thread.ThreadContextProvider;
import com.utn.socialnotifications.chat.model.AuthorRole;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.model.ModerationStatus;
import com.utn.socialnotifications.chat.model.RetentionClass;
import com.utn.socialnotifications.chat.outbox.ChatOutboxWriter;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Unit tests for {@link ReportMessageUseCase} (HU 5/3 - T03, HU-12 T03).
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("HU 5/3 / T03 — ReportMessageUseCase Test Suite")
@SuppressWarnings({"PMD.CommentSize", "PMD.ExcessiveImports", "PMD.AvoidDuplicateLiterals"})
class ReportMessageUseCaseTest {

    @Mock
    private ChatMessageRepository messageRepository;

    @Mock
    private ChatChannelRepository channelRepository;

    @Mock
    private ChatChannelMemberRepository memberRepository;

    @Mock
    private ChatIncidentRepository incidentRepository;

    @Mock
    private IncidentRetentionService retentionService;

    @Mock
    private ThreadContextProvider contextProvider;

    @Mock
    private ReportRateLimiter rateLimiter;

    @Mock
    private ChatOutboxWriter outboxWriter;

    @Mock
    private IncidentAiReviewService incidentAiReviewService;

    private ReportMessageUseCase useCase;

    private final UUID channelId = UUID.randomUUID();
    private final UUID courseId = UUID.randomUUID();
    private final UUID authorId = UUID.randomUUID();
    private final UUID reporterId = UUID.randomUUID();
    private final UUID messageId = UUID.randomUUID();
    private final Instant now = Instant.now();

    @BeforeEach
    void setUp() {
        lenient().when(incidentRepository.save(any(ChatIncident.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        lenient().when(incidentRepository.existsByOriginMessageIdAndReasonAndStatus(
                any(), any(), eq(ChatIncidentStatus.RESUELTO))).thenReturn(false);
        useCase = new ReportMessageUseCase(
                messageRepository,
                channelRepository,
                memberRepository,
                incidentRepository,
                retentionService,
                contextProvider,
                rateLimiter,
                outboxWriter,
                incidentAiReviewService
        );
    }

    private ChatMessage createMessage(final UUID author) {
        return ChatMessage.builder()
                .id(messageId)
                .channelId(channelId)
                .author(author, AuthorRole.STUDENT)
                .content("Mensaje de prueba")
                .retentionClass(RetentionClass.SOCIAL)
                .moderationStatus(ModerationStatus.ALLOWED)
                .publishedAt(now)
                .createdAt(now)
                .build();
    }

    private ChatChannel groupChannel() {
        ChatChannel channel = mock(ChatChannel.class);
        lenient().when(channel.getId()).thenReturn(channelId);
        lenient().when(channel.getCourseId()).thenReturn(courseId);
        when(channel.getRoomKind()).thenReturn(RoomKind.GROUP);
        return channel;
    }

    @Test
    @DisplayName("Valid report opens an incident, retains synchronously, and records an outbox event")
    void validReportOpensIncidentAndRetainsSynchronously() {
        ChatMessage message = createMessage(authorId);

        ChatChannel channel = groupChannel();

        ThreadContext threadContext = ThreadContext.empty();

        ChatIncident expectedIncident = ChatIncident.builder()
                .withId(UUID.randomUUID())
                .withOriginMessageId(messageId)
                .withReporterId(reporterId)
                .withReason(ChatIncidentReason.USER_REPORT)
                .withStatus(ChatIncidentStatus.ABIERTO)
                .withReportReason(ReportReason.HARASSMENT)
                .withReportComment("Comentario explicativo")
                .withCourseId(courseId)
                .withChannelId(channelId)
                .withOpenedAt(now)
                .build();

        when(messageRepository.findById(messageId)).thenReturn(Optional.of(message));
        when(memberRepository.existsByChannelIdAndUserIdAndLeftAtIsNull(channelId, reporterId)).thenReturn(true);
        when(incidentRepository.findByOriginMessageIdAndReporterIdAndReasonAndStatus(
                messageId, reporterId, ChatIncidentReason.USER_REPORT, ChatIncidentStatus.ABIERTO))
                .thenReturn(Optional.empty());
        when(channelRepository.findById(channelId)).thenReturn(Optional.of(channel));
        when(contextProvider.contextFor(channelId, null, now)).thenReturn(threadContext);
        when(retentionService.retainOnUserReport(message, courseId, reporterId, ReportReason.HARASSMENT, "Comentario explicativo", threadContext))
                .thenReturn(expectedIncident);

        ReportMessageRequest request = new ReportMessageRequest(ReportReason.HARASSMENT, "Comentario explicativo");
        ChatIncident result = useCase.report(messageId, reporterId, request);

        assertThat(result).isNotNull();
        assertThat(result.getOriginMessageId()).isEqualTo(messageId);
        assertThat(result.getReporterId()).isEqualTo(reporterId);
        assertThat(result.getReason()).isEqualTo(ChatIncidentReason.USER_REPORT);

        verify(rateLimiter).acquire(reporterId);
        verify(retentionService).retainOnUserReport(message, courseId, reporterId, ReportReason.HARASSMENT, "Comentario explicativo", threadContext);
        verify(outboxWriter).enqueue(
                any(UUID.class),
                eq(ReportMessageUseCase.EVENT_TYPE_MESSAGE_REPORTED),
                eq(ReportMessageUseCase.AGGREGATE_CHAT_INCIDENT),
                eq(expectedIncident.getId()),
                any()
        );
    }

    @Test
    @DisplayName("Duplicate report by same user returns existing open incident without creating duplicate")
    void duplicateReportReturnsExistingOpenIncident() {
        ChatMessage message = createMessage(authorId);

        ChatIncident existingIncident = ChatIncident.builder()
                .withId(UUID.randomUUID())
                .withOriginMessageId(messageId)
                .withReporterId(reporterId)
                .withReason(ChatIncidentReason.USER_REPORT)
                .withStatus(ChatIncidentStatus.ABIERTO)
                .withReportReason(ReportReason.SPAM)
                .withCourseId(courseId)
                .withChannelId(channelId)
                .withOpenedAt(now)
                .build();

        when(messageRepository.findById(messageId)).thenReturn(Optional.of(message));
        when(memberRepository.existsByChannelIdAndUserIdAndLeftAtIsNull(channelId, reporterId)).thenReturn(true);
        when(incidentRepository.findByOriginMessageIdAndReporterIdAndReasonAndStatus(
                messageId, reporterId, ChatIncidentReason.USER_REPORT, ChatIncidentStatus.ABIERTO))
                .thenReturn(Optional.of(existingIncident));

        ReportMessageRequest request = new ReportMessageRequest(ReportReason.SPAM, "Spam recurrente");
        ChatIncident result = useCase.report(messageId, reporterId, request);

        assertThat(result).isSameAs(existingIncident);
        verify(rateLimiter).acquire(reporterId);
        verify(retentionService, never()).retainOnUserReport(any(), any(), any(), any(), any(), any());
        verify(outboxWriter, never()).enqueue(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("BR-01: User cannot report their own message -> CannotReportOwnMessageException")
    void cannotReportOwnMessageThrowsException() {
        ChatMessage message = createMessage(reporterId); // author is the reporter

        when(messageRepository.findById(messageId)).thenReturn(Optional.of(message));

        ReportMessageRequest request = new ReportMessageRequest(ReportReason.INAPPROPRIATE_CONTENT, null);
        assertThrows(CannotReportOwnMessageException.class, () -> useCase.report(messageId, reporterId, request));

        verify(rateLimiter).acquire(reporterId);
        verify(memberRepository, never()).existsByChannelIdAndUserIdAndLeftAtIsNull(any(), any());
        verify(retentionService, never()).retainOnUserReport(any(), any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("BR-01: Non-channel member cannot report message -> NotChannelMemberException")
    void notChannelMemberThrowsException() {
        ChatMessage message = createMessage(authorId);

        when(messageRepository.findById(messageId)).thenReturn(Optional.of(message));
        when(memberRepository.existsByChannelIdAndUserIdAndLeftAtIsNull(channelId, reporterId)).thenReturn(false);

        ReportMessageRequest request = new ReportMessageRequest(ReportReason.HATE_SPEECH, null);
        assertThrows(NotChannelMemberException.class, () -> useCase.report(messageId, reporterId, request));

        verify(rateLimiter).acquire(reporterId);
        verify(retentionService, never()).retainOnUserReport(any(), any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("Reporting non-existent message throws MessageNotFoundException")
    void messageNotFoundThrowsException() {
        when(messageRepository.findById(messageId)).thenReturn(Optional.empty());

        ReportMessageRequest request = new ReportMessageRequest(ReportReason.OTHER, "No existe");
        assertThrows(MessageNotFoundException.class, () -> useCase.report(messageId, reporterId, request));

        verify(rateLimiter).acquire(reporterId);
        verify(retentionService, never()).retainOnUserReport(any(), any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("Null reporter identity throws MissingUserIdentityException")
    void nullReporterThrowsMissingUserIdentityException() {
        ReportMessageRequest request = new ReportMessageRequest(ReportReason.VIOLENCE, null);
        assertThrows(MissingUserIdentityException.class, () -> useCase.report(messageId, null, request));

        verify(rateLimiter, never()).acquire(any());
        verify(messageRepository, never()).findById(any());
    }

    @Test
    @DisplayName("HU-12 T03: First report dispatches async AI review and holds the message as PENDING")
    void firstReportDispatchesAsyncAiReview() {
        ChatMessage message = createMessage(authorId);
        ChatChannel channel = groupChannel();

        ThreadContext threadContext = ThreadContext.empty();
        ChatIncident expectedIncident = ChatIncident.builder()
                .withId(UUID.randomUUID())
                .withOriginMessageId(messageId)
                .withReporterId(reporterId)
                .withReason(ChatIncidentReason.USER_REPORT)
                .withStatus(ChatIncidentStatus.ABIERTO)
                .withReportReason(ReportReason.HARASSMENT)
                .withCourseId(courseId)
                .withChannelId(channelId)
                .withOpenedAt(now)
                .build();

        when(messageRepository.findById(messageId)).thenReturn(Optional.of(message));
        when(memberRepository.existsByChannelIdAndUserIdAndLeftAtIsNull(channelId, reporterId)).thenReturn(true);
        when(incidentRepository.findByOriginMessageIdAndReporterIdAndReasonAndStatus(
                messageId, reporterId, ChatIncidentReason.USER_REPORT, ChatIncidentStatus.ABIERTO))
                .thenReturn(Optional.empty());
        when(incidentRepository.existsByOriginMessageIdAndReason(messageId, ChatIncidentReason.USER_REPORT))
                .thenReturn(false);
        when(channelRepository.findById(channelId)).thenReturn(Optional.of(channel));
        when(contextProvider.contextFor(channelId, null, now)).thenReturn(threadContext);
        when(retentionService.retainOnUserReport(message, courseId, reporterId, ReportReason.HARASSMENT, "Acoso grave", threadContext))
                .thenReturn(expectedIncident);

        ReportMessageRequest request = new ReportMessageRequest(ReportReason.HARASSMENT, "Acoso grave");
        ChatIncident result = useCase.report(messageId, reporterId, request);

        assertThat(result).isNotNull();
        assertThat(result.getSeverity()).isNull();
        assertThat(message.getModerationStatus()).isEqualTo(ModerationStatus.PENDING);
        assertThat(message.getPublishedAt()).isEqualTo(now);
        verify(messageRepository).save(message);

        verify(incidentAiReviewService).reviewAsync(messageId, channelId, courseId);

        verify(outboxWriter).enqueue(
                any(UUID.class),
                eq(ReportMessageUseCase.EVENT_TYPE_MESSAGE_REPORTED),
                eq(ReportMessageUseCase.AGGREGATE_CHAT_INCIDENT),
                eq(expectedIncident.getId()),
                any(ChatMessageReportedPayload.class)
        );

        verify(outboxWriter, never()).enqueue(
                any(UUID.class),
                eq(ReportMessageUseCase.EVENT_TYPE_MODERATION_INCIDENT_CREATED),
                any(),
                any(),
                any()
        );
    }

    @Test
    @DisplayName("HU-12 T03 BR-02: Second reporter on same message does NOT re-trigger AI review")
    void secondReportDoesNotRetriggerAiReview() {
        ChatMessage message = createMessage(authorId);
        ChatChannel channel = groupChannel();

        ThreadContext threadContext = ThreadContext.empty();
        ChatIncident expectedIncident = ChatIncident.builder()
                .withId(UUID.randomUUID())
                .withOriginMessageId(messageId)
                .withReporterId(reporterId)
                .withReason(ChatIncidentReason.USER_REPORT)
                .withStatus(ChatIncidentStatus.ABIERTO)
                .withReportReason(ReportReason.SPAM)
                .withCourseId(courseId)
                .withChannelId(channelId)
                .withOpenedAt(now)
                .build();

        when(messageRepository.findById(messageId)).thenReturn(Optional.of(message));
        when(memberRepository.existsByChannelIdAndUserIdAndLeftAtIsNull(channelId, reporterId)).thenReturn(true);
        when(incidentRepository.findByOriginMessageIdAndReporterIdAndReasonAndStatus(
                messageId, reporterId, ChatIncidentReason.USER_REPORT, ChatIncidentStatus.ABIERTO))
                .thenReturn(Optional.empty());
        // BR-02: another reporter already has an open incident for this message
        when(incidentRepository.existsByOriginMessageIdAndReason(messageId, ChatIncidentReason.USER_REPORT))
                .thenReturn(true);
        when(channelRepository.findById(channelId)).thenReturn(Optional.of(channel));
        when(contextProvider.contextFor(channelId, null, now)).thenReturn(threadContext);
        when(retentionService.retainOnUserReport(message, courseId, reporterId, ReportReason.SPAM, null, threadContext))
                .thenReturn(expectedIncident);

        ReportMessageRequest request = new ReportMessageRequest(ReportReason.SPAM, null);
        ChatIncident result = useCase.report(messageId, reporterId, request);

        assertThat(result).isNotNull();
        verify(incidentAiReviewService, never()).reviewAsync(any(), any(), any());
        verify(outboxWriter).enqueue(any(), eq(ReportMessageUseCase.EVENT_TYPE_MESSAGE_REPORTED), any(), any(), any());
    }

    @Test
    @DisplayName("REPORTED outbox event carries null severity (AI review runs asynchronously)")
    void reportedOutboxEventHasNullSeverity() {
        ChatMessage message = createMessage(authorId);
        ChatChannel channel = groupChannel();

        ThreadContext threadContext = ThreadContext.empty();
        ChatIncident expectedIncident = ChatIncident.builder()
                .withId(UUID.randomUUID())
                .withOriginMessageId(messageId)
                .withReporterId(reporterId)
                .withReason(ChatIncidentReason.USER_REPORT)
                .withStatus(ChatIncidentStatus.ABIERTO)
                .withReportReason(ReportReason.HARASSMENT)
                .withReportComment("Acoso persistido")
                .withCourseId(courseId)
                .withChannelId(channelId)
                .withOpenedAt(now)
                .build();

        when(messageRepository.findById(messageId)).thenReturn(Optional.of(message));
        when(memberRepository.existsByChannelIdAndUserIdAndLeftAtIsNull(channelId, reporterId)).thenReturn(true);
        when(incidentRepository.findByOriginMessageIdAndReporterIdAndReasonAndStatus(
                messageId, reporterId, ChatIncidentReason.USER_REPORT, ChatIncidentStatus.ABIERTO))
                .thenReturn(Optional.empty());
        when(channelRepository.findById(channelId)).thenReturn(Optional.of(channel));
        when(contextProvider.contextFor(channelId, null, now)).thenReturn(threadContext);
        when(retentionService.retainOnUserReport(
                message, courseId, reporterId, ReportReason.HARASSMENT, "Acoso persistido", threadContext))
                .thenReturn(expectedIncident);

        ReportMessageRequest request = new ReportMessageRequest(ReportReason.HARASSMENT, "Acoso persistido");
        useCase.report(messageId, reporterId, request);

        verify(outboxWriter).enqueue(
                any(UUID.class),
                eq(ReportMessageUseCase.EVENT_TYPE_MESSAGE_REPORTED),
                eq(ReportMessageUseCase.AGGREGATE_CHAT_INCIDENT),
                eq(expectedIncident.getId()),
                any(ChatMessageReportedPayload.class)
        );
        verify(incidentRepository, never()).save(any());
    }

    @Test
    @DisplayName("ReportMessageUseCase constructed without AI review service retains gracefully without scheduling review")
    void reportWithoutAiReviewServiceRetainsGracefully() {
        ReportMessageUseCase standaloneUseCase = new ReportMessageUseCase(
                messageRepository,
                channelRepository,
                memberRepository,
                incidentRepository,
                retentionService,
                contextProvider,
                rateLimiter,
                outboxWriter
        );

        ChatMessage message = createMessage(authorId);
        ChatChannel channel = groupChannel();

        ThreadContext threadContext = ThreadContext.empty();
        ChatIncident expectedIncident = ChatIncident.builder()
                .withId(UUID.randomUUID())
                .withOriginMessageId(messageId)
                .withReporterId(reporterId)
                .withReason(ChatIncidentReason.USER_REPORT)
                .withStatus(ChatIncidentStatus.ABIERTO)
                .withReportReason(ReportReason.SPAM)
                .withCourseId(courseId)
                .withChannelId(channelId)
                .withOpenedAt(now)
                .build();

        when(messageRepository.findById(messageId)).thenReturn(Optional.of(message));
        when(memberRepository.existsByChannelIdAndUserIdAndLeftAtIsNull(channelId, reporterId)).thenReturn(true);
        when(incidentRepository.findByOriginMessageIdAndReporterIdAndReasonAndStatus(
                messageId, reporterId, ChatIncidentReason.USER_REPORT, ChatIncidentStatus.ABIERTO))
                .thenReturn(Optional.empty());
        when(channelRepository.findById(channelId)).thenReturn(Optional.of(channel));
        when(contextProvider.contextFor(channelId, null, now)).thenReturn(threadContext);
        when(retentionService.retainOnUserReport(message, courseId, reporterId, ReportReason.SPAM, null, threadContext))
                .thenReturn(expectedIncident);

        ReportMessageRequest request = new ReportMessageRequest(ReportReason.SPAM, null);
        ChatIncident result = standaloneUseCase.report(messageId, reporterId, request);

        assertThat(result).isNotNull();
        assertThat(message.getModerationStatus()).isEqualTo(ModerationStatus.PENDING);
        verify(messageRepository).save(message);
        verify(incidentAiReviewService, never()).reviewAsync(any(), any(), any());
        verify(outboxWriter).enqueue(
                any(UUID.class),
                eq(ReportMessageUseCase.EVENT_TYPE_MESSAGE_REPORTED),
                eq(ReportMessageUseCase.AGGREGATE_CHAT_INCIDENT),
                eq(expectedIncident.getId()),
                any(ChatMessageReportedPayload.class)
        );
    }

    @ParameterizedTest
    @EnumSource(value = RoomKind.class,
            names = {"STUDENT_PAIR", "DIRECT", "FRIEND_GROUP", "STAFF", "ADMIN_DIRECT"})
    @DisplayName("A5: Reports are denied in student pairs, directs, social groups, staff and support rooms")
    void reportsAreDeniedInRoomsWithoutModerationReports(final RoomKind kind) {
        ChatMessage message = createMessage(authorId);
        ChatChannel channel = mock(ChatChannel.class);
        when(channel.getRoomKind()).thenReturn(kind);
        when(messageRepository.findById(messageId)).thenReturn(Optional.of(message));
        when(memberRepository.existsByChannelIdAndUserIdAndLeftAtIsNull(channelId, reporterId)).thenReturn(true);
        when(incidentRepository.findByOriginMessageIdAndReporterIdAndReasonAndStatus(
                messageId, reporterId, ChatIncidentReason.USER_REPORT, ChatIncidentStatus.ABIERTO))
                .thenReturn(Optional.empty());
        when(channelRepository.findById(channelId)).thenReturn(Optional.of(channel));

        assertThrows(CannotReportStudentPairMessageException.class,
                () -> useCase.report(messageId, reporterId, new ReportMessageRequest(ReportReason.SPAM, null)));
        verify(retentionService, never()).retainOnUserReport(any(), any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("A5b: The student-teacher room accepts reports under the course it belongs to")
    void reportsAreAcceptedInTheStudentTeacherRoom() {
        ChatMessage message = createMessage(authorId);
        ChatChannel channel = mock(ChatChannel.class);
        lenient().when(channel.getId()).thenReturn(channelId);
        lenient().when(channel.getCourseId()).thenReturn(courseId);
        when(channel.getRoomKind()).thenReturn(RoomKind.STUDENT_TEACHER);
        ThreadContext threadContext = ThreadContext.empty();
        ChatIncident incident = ChatIncident.builder()
                .withId(UUID.randomUUID())
                .withOriginMessageId(messageId)
                .withReporterId(reporterId)
                .withReason(ChatIncidentReason.USER_REPORT)
                .withStatus(ChatIncidentStatus.ABIERTO)
                .withReportReason(ReportReason.SPAM)
                .withCourseId(courseId)
                .withChannelId(channelId)
                .withOpenedAt(now)
                .build();
        when(messageRepository.findById(messageId)).thenReturn(Optional.of(message));
        when(memberRepository.existsByChannelIdAndUserIdAndLeftAtIsNull(channelId, reporterId)).thenReturn(true);
        when(incidentRepository.findByOriginMessageIdAndReporterIdAndReasonAndStatus(
                messageId, reporterId, ChatIncidentReason.USER_REPORT, ChatIncidentStatus.ABIERTO))
                .thenReturn(Optional.empty());
        when(channelRepository.findById(channelId)).thenReturn(Optional.of(channel));
        when(contextProvider.contextFor(channelId, null, now)).thenReturn(threadContext);
        when(retentionService.retainOnUserReport(message, courseId, reporterId, ReportReason.SPAM, null, threadContext))
                .thenReturn(incident);

        ChatIncident result = useCase.report(messageId, reporterId, new ReportMessageRequest(ReportReason.SPAM, null));

        assertThat(result).isSameAs(incident);
        assertThat(message.getModerationStatus()).isEqualTo(ModerationStatus.PENDING);
        verify(incidentAiReviewService).reviewAsync(messageId, channelId, courseId);
    }

    @Test
    @DisplayName("A resolved report cannot be opened again")
    void resolvedReportCannotBeOpenedAgain() {
        ChatMessage message = createMessage(authorId);
        ChatChannel channel = groupChannel();
        when(messageRepository.findById(messageId)).thenReturn(Optional.of(message));
        when(memberRepository.existsByChannelIdAndUserIdAndLeftAtIsNull(channelId, reporterId)).thenReturn(true);
        when(incidentRepository.findByOriginMessageIdAndReporterIdAndReasonAndStatus(
                messageId, reporterId, ChatIncidentReason.USER_REPORT, ChatIncidentStatus.ABIERTO))
                .thenReturn(Optional.empty());
        when(incidentRepository.existsByOriginMessageIdAndReasonAndStatus(
                messageId, ChatIncidentReason.USER_REPORT, ChatIncidentStatus.RESUELTO)).thenReturn(true);
        when(channelRepository.findById(channelId)).thenReturn(Optional.of(channel));

        assertThrows(CannotReportStudentPairMessageException.class,
                () -> useCase.report(messageId, reporterId, new ReportMessageRequest(ReportReason.SPAM, null)));
        verify(retentionService, never()).retainOnUserReport(any(), any(), any(), any(), any(), any());
    }
}
