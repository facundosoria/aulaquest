package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.events.OutboxEventRequestDto;
import ar.edu.utn.frc.tup.p4.administration.services.DomainEventOutbox;
import ar.edu.utn.frc.tup.p4.reporting.dtos.events.ManualStudentNoticeRequestedPayloadDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.notices.ManualNoticeRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.notices.ManualNoticeResultDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.NoticeDispatch;
import ar.edu.utn.frc.tup.p4.reporting.repositories.NoticeDispatchRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link ManualNoticeServiceImpl}.
 */
@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("ManualNoticeServiceImpl unit tests")
class ManualNoticeServiceImplTest {

    private static final String COURSE_ID = "COH-2026-2W2";
    private static final UUID STUDENT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final String REASON = "Pedagogical practice reinforcement";
    private static final String IDEMPOTENCY_KEY = "client-key-123";
    private static final String ACTOR_ID = "teacher-user-456";
    private static final String TOPIC = "notifications.events";
    private static final UUID ORGANIZATION_ID = UUID.fromString("22222222-2222-4222-8222-222222222222");

    @Mock
    private NoticeDispatchRepository noticeDispatchRepository;

    @Mock
    private DomainEventOutbox domainEventOutbox;

    private ManualNoticeServiceImpl manualNoticeService;

    @BeforeEach
    void setUp() {
        manualNoticeService = new ManualNoticeServiceImpl(noticeDispatchRepository, domainEventOutbox, TOPIC);
    }

    @Test
    @DisplayName("notify with a new idempotency key stores notice and appends outbox event")
    void notify_whenKeyIsNew_persistsNoticeAndAppendsEvent() {
        // GIVEN
        ManualNoticeRequestDto request = ManualNoticeRequestDto.builder()
                .courseId(COURSE_ID)
                .studentId(STUDENT_ID)
                .reason(REASON)
                .build();
        when(noticeDispatchRepository.findByOrganizationIdAndIdempotencyKey(
                ORGANIZATION_ID, IDEMPOTENCY_KEY))
                .thenReturn(Optional.empty());
        when(noticeDispatchRepository.insertIfAbsent(any(NoticeDispatch.class))).thenReturn(1);

        // WHEN
        ManualNoticeResultDto result = manualNoticeService.notify(request, IDEMPOTENCY_KEY, ACTOR_ID, ORGANIZATION_ID);

        // THEN
        assertNotNull(result);
        assertNotNull(result.getNoticeId());
        assertNotNull(result.getCreatedAt());
        assertFalse(result.isReplayed());

        ArgumentCaptor<NoticeDispatch> noticeCaptor = ArgumentCaptor.forClass(NoticeDispatch.class);
        verify(noticeDispatchRepository).insertIfAbsent(noticeCaptor.capture());
        NoticeDispatch saved = noticeCaptor.getValue();
        assertEquals(ORGANIZATION_ID, saved.getOrganizationId());
        assertEquals(IDEMPOTENCY_KEY, saved.getIdempotencyKey());
        assertEquals(COURSE_ID, saved.getCourseId());
        assertEquals(STUDENT_ID, saved.getStudentId());
        assertEquals(REASON, saved.getReason());
        assertEquals(ACTOR_ID, saved.getRequestedBy());
        assertNotNull(saved.getCreatedAt());

        ArgumentCaptor<OutboxEventRequestDto> outboxCaptor = ArgumentCaptor.forClass(OutboxEventRequestDto.class);
        verify(domainEventOutbox).append(outboxCaptor.capture());
        OutboxEventRequestDto outboxEvent = outboxCaptor.getValue();
        assertEquals("NoticeDispatch", outboxEvent.getAggregateType());
        assertEquals(saved.getId().toString(), outboxEvent.getAggregateId());
        assertEquals(STUDENT_ID.toString(), outboxEvent.getPartitionKey());
        assertEquals("MANUAL_STUDENT_NOTICE_REQUESTED", outboxEvent.getEventType());
        assertEquals(TOPIC, outboxEvent.getTopic());
        assertEquals(ORGANIZATION_ID, outboxEvent.getOrganizationId());
        assertTrue(outboxEvent.getPayload() instanceof ManualStudentNoticeRequestedPayloadDto);

        ManualStudentNoticeRequestedPayloadDto payload =
                (ManualStudentNoticeRequestedPayloadDto) outboxEvent.getPayload();
        assertEquals(saved.getId(), payload.getNoticeId());
        assertEquals(COURSE_ID, payload.getCourseId());
        assertEquals(COURSE_ID, payload.getCourseCohortId());
        assertEquals(STUDENT_ID, payload.getStudentId());
        assertEquals(REASON, payload.getReason());
        assertEquals(ACTOR_ID, payload.getSentBy());
        assertEquals("backoffice-service", payload.getSource());
    }

    @Test
    @DisplayName("notify with an existing idempotency key returns stored result with replayed true and no side effects")
    void notify_whenKeyExists_returnsStoredAndDoesNotAppendEvent() {
        // GIVEN
        ManualNoticeRequestDto request = ManualNoticeRequestDto.builder()
                .courseId(COURSE_ID)
                .studentId(STUDENT_ID)
                .reason(REASON)
                .build();
        UUID existingId = UUID.randomUUID();
        OffsetDateTime existingCreatedAt = OffsetDateTime.now(ZoneOffset.UTC).minusHours(1);
        NoticeDispatch stored = new NoticeDispatch();
        stored.setId(existingId);
        stored.setIdempotencyKey(IDEMPOTENCY_KEY);
        stored.setCourseId(COURSE_ID);
        stored.setStudentId(STUDENT_ID);
        stored.setReason(REASON);
        stored.setRequestedBy(ACTOR_ID);
        stored.setCreatedAt(existingCreatedAt);
        when(noticeDispatchRepository.findByOrganizationIdAndIdempotencyKey(
                ORGANIZATION_ID, IDEMPOTENCY_KEY))
                .thenReturn(Optional.of(stored));

        // WHEN
        ManualNoticeResultDto result = manualNoticeService.notify(request, IDEMPOTENCY_KEY, ACTOR_ID, ORGANIZATION_ID);

        // THEN
        assertNotNull(result);
        assertEquals(existingId, result.getNoticeId());
        assertEquals(existingCreatedAt, result.getCreatedAt());
        assertTrue(result.isReplayed());
        verify(noticeDispatchRepository, never()).insertIfAbsent(any());
        verify(domainEventOutbox, never()).append(any());
    }

    @Test
    @DisplayName("notify when concurrent duplicate key occurs and insert returns zero returns replayed")
    void notify_whenConcurrentDuplicateKey_insertReturnsZeroAndReturnsReplayed() {
        // GIVEN
        ManualNoticeRequestDto request = ManualNoticeRequestDto.builder()
                .courseId(COURSE_ID)
                .studentId(STUDENT_ID)
                .reason(REASON)
                .build();
        UUID existingId = UUID.randomUUID();
        OffsetDateTime existingCreatedAt = OffsetDateTime.now(ZoneOffset.UTC).minusSeconds(5);
        NoticeDispatch stored = new NoticeDispatch();
        stored.setId(existingId);
        stored.setIdempotencyKey(IDEMPOTENCY_KEY);
        stored.setCourseId(COURSE_ID);
        stored.setStudentId(STUDENT_ID);
        stored.setReason(REASON);
        stored.setRequestedBy(ACTOR_ID);
        stored.setCreatedAt(existingCreatedAt);

        when(noticeDispatchRepository.findByOrganizationIdAndIdempotencyKey(ORGANIZATION_ID, IDEMPOTENCY_KEY))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(stored));
        when(noticeDispatchRepository.insertIfAbsent(any(NoticeDispatch.class))).thenReturn(0);

        // WHEN
        ManualNoticeResultDto result = manualNoticeService.notify(request, IDEMPOTENCY_KEY, ACTOR_ID, ORGANIZATION_ID);

        // THEN
        assertNotNull(result);
        assertEquals(existingId, result.getNoticeId());
        assertEquals(existingCreatedAt, result.getCreatedAt());
        assertTrue(result.isReplayed());
        verify(domainEventOutbox, never()).append(any());
    }

    @Test
    @DisplayName("notify with null request throws IllegalArgumentException")
    void notify_whenRequestIsNull_throwsIllegalArgumentException() {
        // GIVEN
        ManualNoticeRequestDto request = null;

        // WHEN
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> manualNoticeService.notify(request, IDEMPOTENCY_KEY, ACTOR_ID, ORGANIZATION_ID));

        // THEN
        assertEquals("The notice request must not be null", exception.getMessage());
    }

    @Test
    @DisplayName("notify with null courseId throws IllegalArgumentException")
    void notify_whenCourseIdIsNull_throwsIllegalArgumentException() {
        // GIVEN
        ManualNoticeRequestDto request = ManualNoticeRequestDto.builder()
                .courseId(null)
                .studentId(STUDENT_ID)
                .reason(REASON)
                .build();

        // WHEN
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> manualNoticeService.notify(request, IDEMPOTENCY_KEY, ACTOR_ID, ORGANIZATION_ID));

        // THEN
        assertEquals("The course_id is mandatory", exception.getMessage());
    }

    @Test
    @DisplayName("notify with blank courseId throws IllegalArgumentException")
    void notify_whenCourseIdIsBlank_throwsIllegalArgumentException() {
        // GIVEN
        ManualNoticeRequestDto request = ManualNoticeRequestDto.builder()
                .courseId("   ")
                .studentId(STUDENT_ID)
                .reason(REASON)
                .build();

        // WHEN
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> manualNoticeService.notify(request, IDEMPOTENCY_KEY, ACTOR_ID, ORGANIZATION_ID));

        // THEN
        assertEquals("The course_id is mandatory", exception.getMessage());
    }

    @Test
    @DisplayName("notify with courseId exceeding 64 characters throws IllegalArgumentException")
    void notify_whenCourseIdExceeds64Chars_throwsIllegalArgumentException() {
        // GIVEN
        ManualNoticeRequestDto request = ManualNoticeRequestDto.builder()
                .courseId("c".repeat(65))
                .studentId(STUDENT_ID)
                .reason(REASON)
                .build();

        // WHEN
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> manualNoticeService.notify(request, IDEMPOTENCY_KEY, ACTOR_ID, ORGANIZATION_ID));

        // THEN
        assertEquals("The course_id must contain at most 64 characters", exception.getMessage());
    }

    @Test
    @DisplayName("notify with null studentId throws IllegalArgumentException")
    void notify_whenStudentIdIsNull_throwsIllegalArgumentException() {
        // GIVEN
        ManualNoticeRequestDto request = ManualNoticeRequestDto.builder()
                .courseId(COURSE_ID)
                .studentId(null)
                .reason(REASON)
                .build();

        // WHEN
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> manualNoticeService.notify(request, IDEMPOTENCY_KEY, ACTOR_ID, ORGANIZATION_ID));

        // THEN
        assertEquals("The student_id is mandatory", exception.getMessage());
    }

    @Test
    @DisplayName("notify with null reason throws IllegalArgumentException")
    void notify_whenReasonIsNull_throwsIllegalArgumentException() {
        // GIVEN
        ManualNoticeRequestDto request = ManualNoticeRequestDto.builder()
                .courseId(COURSE_ID)
                .studentId(STUDENT_ID)
                .reason(null)
                .build();

        // WHEN
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> manualNoticeService.notify(request, IDEMPOTENCY_KEY, ACTOR_ID, ORGANIZATION_ID));

        // THEN
        assertEquals("The reason is mandatory", exception.getMessage());
    }

    @Test
    @DisplayName("notify with blank reason throws IllegalArgumentException")
    void notify_whenReasonIsBlank_throwsIllegalArgumentException() {
        // GIVEN
        ManualNoticeRequestDto request = ManualNoticeRequestDto.builder()
                .courseId(COURSE_ID)
                .studentId(STUDENT_ID)
                .reason("   \t\n  ")
                .build();

        // WHEN
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> manualNoticeService.notify(request, IDEMPOTENCY_KEY, ACTOR_ID, ORGANIZATION_ID));

        // THEN
        assertEquals("The reason is mandatory", exception.getMessage());
    }

    @Test
    @DisplayName("notify with reason exceeding 450 characters throws IllegalArgumentException")
    void notify_whenReasonExceeds450Chars_throwsIllegalArgumentException() {
        // GIVEN
        String oversizedReason = "a".repeat(451);
        ManualNoticeRequestDto request = ManualNoticeRequestDto.builder()
                .courseId(COURSE_ID)
                .studentId(STUDENT_ID)
                .reason(oversizedReason)
                .build();

        // WHEN
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> manualNoticeService.notify(request, IDEMPOTENCY_KEY, ACTOR_ID, ORGANIZATION_ID));

        // THEN
        assertEquals("The reason must contain at most 450 characters", exception.getMessage());
    }

    @Test
    @DisplayName("notify with reason exactly 450 characters persists notice successfully")
    void notify_whenReasonIs450CharsExact_persistsNotice() {
        // GIVEN
        String exactReason = "r".repeat(450);
        ManualNoticeRequestDto request = ManualNoticeRequestDto.builder()
                .courseId(COURSE_ID)
                .studentId(STUDENT_ID)
                .reason(exactReason)
                .build();
        when(noticeDispatchRepository.findByOrganizationIdAndIdempotencyKey(
                ORGANIZATION_ID, IDEMPOTENCY_KEY))
                .thenReturn(Optional.empty());
        when(noticeDispatchRepository.insertIfAbsent(any(NoticeDispatch.class))).thenReturn(1);

        // WHEN
        ManualNoticeResultDto result = manualNoticeService.notify(request, IDEMPOTENCY_KEY, ACTOR_ID, ORGANIZATION_ID);

        // THEN
        assertNotNull(result);
        assertFalse(result.isReplayed());
        ArgumentCaptor<NoticeDispatch> captor = ArgumentCaptor.forClass(NoticeDispatch.class);
        verify(noticeDispatchRepository).insertIfAbsent(captor.capture());
        assertEquals(450, captor.getValue().getReason().length());
    }

    @Test
    @DisplayName("notify with null idempotency key throws IllegalArgumentException")
    void notify_whenIdempotencyKeyIsNull_throwsIllegalArgumentException() {
        // GIVEN
        ManualNoticeRequestDto request = ManualNoticeRequestDto.builder()
                .courseId(COURSE_ID)
                .studentId(STUDENT_ID)
                .reason(REASON)
                .build();

        // WHEN
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> manualNoticeService.notify(request, null, ACTOR_ID, ORGANIZATION_ID));

        // THEN
        assertEquals("The idempotency key is mandatory", exception.getMessage());
    }

    @Test
    @DisplayName("notify with blank idempotency key throws IllegalArgumentException")
    void notify_whenIdempotencyKeyIsBlank_throwsIllegalArgumentException() {
        // GIVEN
        ManualNoticeRequestDto request = ManualNoticeRequestDto.builder()
                .courseId(COURSE_ID)
                .studentId(STUDENT_ID)
                .reason(REASON)
                .build();

        // WHEN
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> manualNoticeService.notify(request, "   ", ACTOR_ID, ORGANIZATION_ID));

        // THEN
        assertEquals("The idempotency key is mandatory", exception.getMessage());
    }

    @Test
    @DisplayName("notify with idempotency key exceeding 200 characters throws IllegalArgumentException")
    void notify_whenIdempotencyKeyExceeds200Chars_throwsIllegalArgumentException() {
        // GIVEN
        ManualNoticeRequestDto request = ManualNoticeRequestDto.builder()
                .courseId(COURSE_ID)
                .studentId(STUDENT_ID)
                .reason(REASON)
                .build();

        // WHEN
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> manualNoticeService.notify(request, "k".repeat(201), ACTOR_ID, ORGANIZATION_ID));

        // THEN
        assertEquals("The idempotency key must contain at most 200 characters", exception.getMessage());
    }

    @Test
    @DisplayName("notify with idempotency key exactly 200 characters persists notice successfully")
    void notify_whenIdempotencyKeyIs200CharsExact_persistsNotice() {
        // GIVEN
        String exactKey = "k".repeat(200);
        ManualNoticeRequestDto request = ManualNoticeRequestDto.builder()
                .courseId(COURSE_ID)
                .studentId(STUDENT_ID)
                .reason(REASON)
                .build();
        when(noticeDispatchRepository.findByOrganizationIdAndIdempotencyKey(
                ORGANIZATION_ID, exactKey))
                .thenReturn(Optional.empty());
        when(noticeDispatchRepository.insertIfAbsent(any(NoticeDispatch.class))).thenReturn(1);

        // WHEN
        ManualNoticeResultDto result = manualNoticeService.notify(request, exactKey, ACTOR_ID, ORGANIZATION_ID);

        // THEN
        assertNotNull(result);
        assertFalse(result.isReplayed());
        ArgumentCaptor<NoticeDispatch> captor = ArgumentCaptor.forClass(NoticeDispatch.class);
        verify(noticeDispatchRepository).insertIfAbsent(captor.capture());
        assertEquals(200, captor.getValue().getIdempotencyKey().length());
    }

    @Test
    @DisplayName("notify with null actorId throws IllegalArgumentException")
    void notify_whenActorIdIsNull_throwsIllegalArgumentException() {
        // GIVEN
        ManualNoticeRequestDto request = ManualNoticeRequestDto.builder()
                .courseId(COURSE_ID)
                .studentId(STUDENT_ID)
                .reason(REASON)
                .build();

        // WHEN
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> manualNoticeService.notify(request, IDEMPOTENCY_KEY, null, ORGANIZATION_ID));

        // THEN
        assertEquals("The actor is mandatory", exception.getMessage());
    }

    @Test
    @DisplayName("notify with blank actorId throws IllegalArgumentException")
    void notify_whenActorIdIsBlank_throwsIllegalArgumentException() {
        // GIVEN
        ManualNoticeRequestDto request = ManualNoticeRequestDto.builder()
                .courseId(COURSE_ID)
                .studentId(STUDENT_ID)
                .reason(REASON)
                .build();

        // WHEN
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> manualNoticeService.notify(request, IDEMPOTENCY_KEY, "   ", ORGANIZATION_ID));

        // THEN
        assertEquals("The actor is mandatory", exception.getMessage());
    }

    @Test
    @DisplayName("notify with actorId exceeding 64 characters throws IllegalArgumentException")
    void notify_whenActorIdExceeds64Chars_throwsIllegalArgumentException() {
        // GIVEN
        ManualNoticeRequestDto request = ManualNoticeRequestDto.builder()
                .courseId(COURSE_ID)
                .studentId(STUDENT_ID)
                .reason(REASON)
                .build();

        // WHEN
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> manualNoticeService.notify(request, IDEMPOTENCY_KEY, "a".repeat(65), ORGANIZATION_ID));

        // THEN
        assertEquals("The actor must contain at most 64 characters", exception.getMessage());
    }

    @Test
    @DisplayName("notify trims courseId, reason, idempotencyKey and actorId before saving")
    void notify_whenInputsHaveSurroundingSpaces_trimsValues() {
        // GIVEN
        ManualNoticeRequestDto request = ManualNoticeRequestDto.builder()
                .courseId("  " + COURSE_ID + "  ")
                .studentId(STUDENT_ID)
                .reason("  " + REASON + "  ")
                .build();
        String untrimmedKey = "  " + IDEMPOTENCY_KEY + "  ";
        String untrimmedActor = "  " + ACTOR_ID + "  ";
        when(noticeDispatchRepository.findByOrganizationIdAndIdempotencyKey(
                ORGANIZATION_ID, IDEMPOTENCY_KEY))
                .thenReturn(Optional.empty());
        when(noticeDispatchRepository.insertIfAbsent(any(NoticeDispatch.class))).thenReturn(1);

        // WHEN
        ManualNoticeResultDto result = manualNoticeService.notify(request, untrimmedKey, untrimmedActor, ORGANIZATION_ID);

        // THEN
        assertNotNull(result);
        ArgumentCaptor<NoticeDispatch> captor = ArgumentCaptor.forClass(NoticeDispatch.class);
        verify(noticeDispatchRepository).insertIfAbsent(captor.capture());
        NoticeDispatch saved = captor.getValue();
        assertEquals(COURSE_ID, saved.getCourseId());
        assertEquals(REASON, saved.getReason());
        assertEquals(IDEMPOTENCY_KEY, saved.getIdempotencyKey());
        assertEquals(ACTOR_ID, saved.getRequestedBy());
    }

    @Test
    @DisplayName("notify without the organization of the course is refused before touching the database")
    void notify_whenOrganizationIsMissing_throwsAndStoresNothing() {
        // GIVEN
        ManualNoticeRequestDto request = ManualNoticeRequestDto.builder()
                .courseId(COURSE_ID)
                .studentId(STUDENT_ID)
                .reason(REASON)
                .build();

        // WHEN / THEN
        assertThrows(IllegalStateException.class,
                () -> manualNoticeService.notify(request, IDEMPOTENCY_KEY, ACTOR_ID, null));
        verify(noticeDispatchRepository, never()).insertIfAbsent(any());
        verify(domainEventOutbox, never()).append(any());
    }

    @Test
    @DisplayName("notify looks the key up inside the organization, so another organization never replays it")
    void notify_whenKeyBelongsToAnotherOrganization_createsItsOwnNotice() {
        // GIVEN
        UUID otherOrganization = UUID.fromString("99999999-9999-4999-8999-999999999999");
        ManualNoticeRequestDto request = ManualNoticeRequestDto.builder()
                .courseId(COURSE_ID)
                .studentId(STUDENT_ID)
                .reason(REASON)
                .build();
        when(noticeDispatchRepository.findByOrganizationIdAndIdempotencyKey(
                otherOrganization, IDEMPOTENCY_KEY)).thenReturn(Optional.empty());
        when(noticeDispatchRepository.insertIfAbsent(any(NoticeDispatch.class))).thenReturn(1);

        // WHEN
        ManualNoticeResultDto result =
                manualNoticeService.notify(request, IDEMPOTENCY_KEY, ACTOR_ID, otherOrganization);

        // THEN
        assertFalse(result.isReplayed());
        verify(noticeDispatchRepository, never()).findByOrganizationIdAndIdempotencyKey(
                ORGANIZATION_ID, IDEMPOTENCY_KEY);
        ArgumentCaptor<OutboxEventRequestDto> outbox = ArgumentCaptor.forClass(OutboxEventRequestDto.class);
        verify(domainEventOutbox).append(outbox.capture());
        assertEquals(otherOrganization, outbox.getValue().getOrganizationId());
    }
}
