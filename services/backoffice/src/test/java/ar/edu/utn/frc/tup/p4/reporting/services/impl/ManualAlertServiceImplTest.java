package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeErrorCode;
import ar.edu.utn.frc.tup.p4.common.exceptions.BusinessConflictException;
import ar.edu.utn.frc.tup.p4.common.exceptions.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.reporting.dtos.CohortRosterDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.ManualAlertRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.ManualAlertResponseDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.notices.ManualNoticeRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.ManualAlert;
import ar.edu.utn.frc.tup.p4.reporting.entities.ManualAlertRecipients;
import ar.edu.utn.frc.tup.p4.reporting.repositories.ManualAlertRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.CohortSummaryQuery;
import ar.edu.utn.frc.tup.p4.reporting.services.ManualNoticeService;
import ar.edu.utn.frc.tup.p4.reporting.services.audit.ManualAlertAuditor;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScope;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScopeResolver;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.modelmapper.ModelMapper;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit tests of {@link ManualAlertServiceImpl}: recipients, the per-author Idempotency-Key with
 * its request fingerprint, the course scope and the author of the alert.
 */
@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("ManualAlertServiceImpl: manual alerts sent to students of one course (#11865)")
class ManualAlertServiceImplTest {

    private static final String COURSE = "COH-2026-2W2";
    private static final String OTHER_COURSE = "COH-2026-2W3";
    private static final String KEY = "key-1";
    private static final String ACTOR = "usr-prof-1";
    private static final UUID ORGANIZATION = UUID.fromString("33333333-3333-4333-8333-333333333333");
    private static final String KEY_REUSED = "The Idempotency-Key was already used with a different request";
    private static final UUID STUDENT_A = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID STUDENT_B = UUID.fromString("22222222-2222-4222-8222-222222222222");

    @Mock
    private ManualAlertRepository manualAlertRepository;

    @Mock
    private ManualNoticeService manualNoticeService;

    @Mock
    private CohortSummaryQuery cohortSummaryQuery;

    @Mock
    private ReportScopeResolver reportScopeResolver;

    /** Records successful mutations only. */
    @Mock
    private ManualAlertAuditor auditor;

    /** Response mapper isolated from the service logic. */
    @Mock
    private ModelMapper modelMapper;

    private ManualAlertServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new ManualAlertServiceImpl(manualAlertRepository, manualNoticeService,
                new ManualAlertRecipientResolver(cohortSummaryQuery),
                reportScopeResolver, modelMapper, auditor);
        lenient().when(modelMapper.map(any(ManualAlert.class), eq(ManualAlertResponseDto.class)))
                .thenAnswer(invocation -> response(invocation.getArgument(0)));
        lenient().when(reportScopeResolver.resolve(any())).thenReturn(ReportScope.forOrganization(ORGANIZATION));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(ACTOR, null, List.of()));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("ALL_COURSE stores the alert and queues one notice per enrolled student, mapped field by field")
    void create_allCourse_storesTheAlertAndNotifiesEveryEnrolledStudent() {
        // GIVEN a roster with a duplicate and ids that are not UUIDs
        when(manualAlertRepository.findByCreatedByAndIdempotencyKey(ACTOR, KEY)).thenReturn(Optional.empty());
        when(cohortSummaryQuery.getCohortRoster(COURSE)).thenReturn(List.of(
                roster(STUDENT_A.toString()), roster(" " + STUDENT_B + " "), roster(STUDENT_A.toString()),
                roster("not-a-uuid"), roster(null), roster("  ")));
        when(manualAlertRepository.insertIfAbsent(any(ManualAlert.class))).thenReturn(1);
        final ManualAlertRequestDto request = request(ManualAlertRecipients.ALL_COURSE, null);
        request.setCourseId("  " + COURSE + "  ");

        // WHEN
        final ManualAlertResponseDto response = service.create(request, "  " + KEY + "  ");

        // THEN the stored alert carries the trimmed values and a SHA-256 fingerprint
        final ArgumentCaptor<ManualAlert> stored = ArgumentCaptor.forClass(ManualAlert.class);
        verify(manualAlertRepository).insertIfAbsent(stored.capture());
        final ManualAlert alert = stored.getValue();
        verify(auditor).created(alert);
        InOrder ordered = inOrder(manualAlertRepository, manualNoticeService, auditor);
        ordered.verify(manualAlertRepository).insertIfAbsent(alert);
        ordered.verify(manualNoticeService, times(2)).notify(any(), anyString(), eq(ACTOR), eq(ORGANIZATION));
        ordered.verify(auditor).created(alert);
        assertEquals(KEY, alert.getIdempotencyKey());
        assertEquals(COURSE, alert.getCourseId());
        assertEquals("Recuperatorio", alert.getTitle());
        assertEquals("El recuperatorio es el lunes.", alert.getMessage());
        assertEquals(2, alert.getNoticesCount());
        assertEquals(ACTOR, alert.getCreatedBy());
        assertThat(alert.getRequestHash()).matches("[0-9a-f]{64}");

        // AND each student gets the message with a key derived from the alert
        final ArgumentCaptor<ManualNoticeRequestDto> notices = ArgumentCaptor.forClass(ManualNoticeRequestDto.class);
        final ArgumentCaptor<String> keys = ArgumentCaptor.forClass(String.class);
        verify(manualNoticeService, times(2)).notify(notices.capture(), keys.capture(), eq(ACTOR), eq(ORGANIZATION));
        assertThat(notices.getAllValues()).extracting(ManualNoticeRequestDto::getStudentId)
                .containsExactly(STUDENT_A, STUDENT_B);
        assertThat(notices.getAllValues()).allSatisfy(notice -> {
            assertEquals(COURSE, notice.getCourseId());
            assertEquals("El recuperatorio es el lunes.", notice.getReason());
        });
        assertThat(keys.getAllValues()).containsExactly(
                "manual-alert-" + alert.getId() + "-student-" + STUDENT_A,
                "manual-alert-" + alert.getId() + "-student-" + STUDENT_B);

        // AND the response maps every field of the alert
        assertEquals(alert.getId(), response.getId());
        assertEquals(COURSE, response.getCourseId());
        assertEquals("Recuperatorio", response.getTitle());
        assertEquals("El recuperatorio es el lunes.", response.getMessage());
        assertEquals(ManualAlertRecipients.ALL_COURSE, response.getRecipients());
        assertEquals(2, response.getNoticesCount());
        assertEquals(ACTOR, response.getCreatedBy());
        assertEquals(alert.getCreatedAt(), response.getCreatedAt());
        assertFalse(response.isReplayed());
        verify(reportScopeResolver).resolve(COURSE);
    }

    @Test
    @DisplayName("SELECTED reads the roster once, checks every student and notifies only them")
    void create_selectedEnrolledStudents_notifiesOnlyTheChosenOnes() {
        // GIVEN
        when(manualAlertRepository.findByCreatedByAndIdempotencyKey(ACTOR, KEY)).thenReturn(Optional.empty());
        when(cohortSummaryQuery.getCohortRoster(COURSE))
                .thenReturn(List.of(roster(STUDENT_A.toString()), roster(STUDENT_B.toString())));
        when(manualAlertRepository.insertIfAbsent(any(ManualAlert.class))).thenReturn(1);
        final ManualAlertRequestDto request =
                request(ManualAlertRecipients.SELECTED, Arrays.asList(STUDENT_B, null, STUDENT_B));

        // WHEN
        final ManualAlertResponseDto response = service.create(request, KEY);

        // THEN
        assertEquals(1, response.getNoticesCount());
        assertEquals(ManualAlertRecipients.SELECTED, response.getRecipients());
        verify(cohortSummaryQuery, times(1)).getCohortRoster(COURSE);
        verify(cohortSummaryQuery, never()).isStudentEnrolled(anyString(), anyString());
        final ArgumentCaptor<ManualNoticeRequestDto> notice = ArgumentCaptor.forClass(ManualNoticeRequestDto.class);
        verify(manualNoticeService).notify(notice.capture(), anyString(), eq(ACTOR), eq(ORGANIZATION));
        assertEquals(STUDENT_B, notice.getValue().getStudentId());
    }

    @Test
    @DisplayName("SELECTED with no students is a 400 and stores nothing")
    void create_selectedWithoutStudents_throwsAndStoresNothing() {
        // GIVEN
        when(manualAlertRepository.findByCreatedByAndIdempotencyKey(ACTOR, KEY)).thenReturn(Optional.empty());
        final ManualAlertRequestDto request = request(ManualAlertRecipients.SELECTED, List.of());

        // WHEN
        final IllegalArgumentException exception =
                assertThrows(IllegalArgumentException.class, () -> service.create(request, KEY));

        // THEN
        assertEquals("student_ids must name at least one student when recipients is SELECTED",
                exception.getMessage());
        verify(manualAlertRepository, never()).insertIfAbsent(any());
        verifyNoInteractions(manualNoticeService);
    }

    @Test
    @DisplayName("SELECTED with a student outside the course is a 400 and sends nothing")
    void create_selectedStudentNotEnrolled_throwsAndSendsNothing() {
        // GIVEN
        when(manualAlertRepository.findByCreatedByAndIdempotencyKey(ACTOR, KEY)).thenReturn(Optional.empty());
        when(cohortSummaryQuery.getCohortRoster(COURSE)).thenReturn(List.of(roster(STUDENT_A.toString())));
        final ManualAlertRequestDto request = request(ManualAlertRecipients.SELECTED, List.of(STUDENT_A, STUDENT_B));

        // WHEN
        final IllegalArgumentException exception =
                assertThrows(IllegalArgumentException.class, () -> service.create(request, KEY));

        // THEN
        assertEquals("Student " + STUDENT_B + " is not enrolled in course " + COURSE, exception.getMessage());
        verify(manualAlertRepository, never()).insertIfAbsent(any());
        verifyNoInteractions(manualNoticeService);
    }

    @Test
    @DisplayName("ALL_COURSE with student_ids is a 400: the request would be ambiguous")
    void create_allCourseWithStudentIds_throws() {
        // GIVEN
        when(manualAlertRepository.findByCreatedByAndIdempotencyKey(ACTOR, KEY)).thenReturn(Optional.empty());
        final ManualAlertRequestDto request = request(ManualAlertRecipients.ALL_COURSE, List.of(STUDENT_A));

        // WHEN
        final IllegalArgumentException exception =
                assertThrows(IllegalArgumentException.class, () -> service.create(request, KEY));

        // THEN
        assertEquals("student_ids must be empty when recipients is ALL_COURSE", exception.getMessage());
        verify(manualAlertRepository, never()).insertIfAbsent(any());
        verifyNoInteractions(manualNoticeService);
    }

    @Test
    @DisplayName("ALL_COURSE on a course with no enrolled students is a 400")
    void create_allCourseEmptyRoster_throws() {
        // GIVEN
        when(manualAlertRepository.findByCreatedByAndIdempotencyKey(ACTOR, KEY)).thenReturn(Optional.empty());
        when(cohortSummaryQuery.getCohortRoster(COURSE)).thenReturn(List.of());
        final ManualAlertRequestDto request = request(ManualAlertRecipients.ALL_COURSE, null);

        // WHEN
        final IllegalArgumentException exception =
                assertThrows(IllegalArgumentException.class, () -> service.create(request, KEY));

        // THEN
        assertEquals("Course " + COURSE + " has no enrolled students to notify", exception.getMessage());
        verify(manualAlertRepository, never()).insertIfAbsent(any());
    }

    @Test
    @DisplayName("The same request with the same Idempotency-Key is a replay that stores and sends nothing")
    void create_existingKeySameRequest_returnsTheStoredAlertAsReplay() {
        // GIVEN the alert the first request stored
        final ManualAlert stored = storedBy(request(ManualAlertRecipients.ALL_COURSE, null));
        when(manualAlertRepository.findByCreatedByAndIdempotencyKey(ACTOR, KEY)).thenReturn(Optional.of(stored));

        // WHEN
        final ManualAlertResponseDto response = service.create(request(ManualAlertRecipients.ALL_COURSE, null), KEY);

        // THEN
        assertTrue(response.isReplayed());
        verifyNoInteractions(auditor);
        assertEquals(stored.getId(), response.getId());
        verify(manualAlertRepository, never()).insertIfAbsent(any());
        verifyNoInteractions(auditor, manualNoticeService, cohortSummaryQuery);
    }

    @Test
    @DisplayName("The same key with an edited message is a 409, never the old alert passed off as sent")
    void create_existingKeyEditedMessage_throwsConflictAndSendsNothing() {
        // GIVEN
        final ManualAlert stored = storedBy(request(ManualAlertRecipients.ALL_COURSE, null));
        when(manualAlertRepository.findByCreatedByAndIdempotencyKey(ACTOR, KEY)).thenReturn(Optional.of(stored));
        final ManualAlertRequestDto edited = request(ManualAlertRecipients.ALL_COURSE, null);
        edited.setMessage("El recuperatorio pasa al martes.");

        // WHEN
        final BusinessConflictException exception =
                assertThrows(BusinessConflictException.class, () -> service.create(edited, KEY));

        // THEN
        assertEquals(KEY_REUSED, exception.getReason());
        verifyNoInteractions(auditor);
        verify(manualAlertRepository, never()).insertIfAbsent(any());
        verifyNoInteractions(auditor, manualNoticeService, cohortSummaryQuery);
    }

    @Test
    @DisplayName("The same key on another course is a 409 that reveals nothing of the stored alert")
    void create_existingKeyOtherCourse_throwsConflict() {
        // GIVEN an alert of the same author in another course, visible when the RLS is bypassed
        final ManualAlert stored = storedBy(request(ManualAlertRecipients.ALL_COURSE, null));
        when(manualAlertRepository.findByCreatedByAndIdempotencyKey(ACTOR, KEY)).thenReturn(Optional.of(stored));
        final ManualAlertRequestDto otherCourse = request(ManualAlertRecipients.ALL_COURSE, null);
        otherCourse.setCourseId(OTHER_COURSE);

        // WHEN
        final BusinessConflictException exception =
                assertThrows(BusinessConflictException.class, () -> service.create(otherCourse, KEY));

        // THEN
        assertEquals(KEY_REUSED, exception.getReason());
        verifyNoInteractions(auditor);
        verify(reportScopeResolver).resolve(OTHER_COURSE);
        verifyNoInteractions(manualNoticeService);
    }

    @Test
    @DisplayName("The same students in another order are the same request; fewer students are not")
    void create_sameStudentsInAnotherOrder_isTheSameRequest() {
        // GIVEN the first request chose A and B
        when(cohortSummaryQuery.getCohortRoster(COURSE))
                .thenReturn(List.of(roster(STUDENT_A.toString()), roster(STUDENT_B.toString())));
        final ManualAlert stored = storedBy(request(ManualAlertRecipients.SELECTED, List.of(STUDENT_A, STUDENT_B)));
        when(manualAlertRepository.findByCreatedByAndIdempotencyKey(ACTOR, KEY)).thenReturn(Optional.of(stored));

        // WHEN
        final ManualAlertResponseDto reordered =
                service.create(request(ManualAlertRecipients.SELECTED, List.of(STUDENT_B, STUDENT_A)), KEY);
        final BusinessConflictException fewer = assertThrows(BusinessConflictException.class,
                () -> service.create(request(ManualAlertRecipients.SELECTED, List.of(STUDENT_A)), KEY));

        // THEN
        assertTrue(reordered.isReplayed());
        assertEquals(KEY_REUSED, fewer.getReason());
    }

    @Test
    @DisplayName("Moving text from the title to the message is a different request")
    void create_textMovedBetweenTitleAndMessage_changesTheFingerprint() {
        // GIVEN
        when(cohortSummaryQuery.getCohortRoster(COURSE)).thenReturn(List.of(roster(STUDENT_A.toString())));
        final ManualAlertRequestDto first = request(ManualAlertRecipients.ALL_COURSE, null);
        first.setTitle("ab");
        first.setMessage("c");
        final ManualAlertRequestDto second = request(ManualAlertRecipients.ALL_COURSE, null);
        second.setTitle("a");
        second.setMessage("bc");

        // WHEN
        final String firstHash = storedBy(first).getRequestHash();
        final String secondHash = storedBy(second).getRequestHash();

        // THEN
        assertNotEquals(firstHash, secondHash);
    }

    @Test
    @DisplayName("A concurrent request that stored the same alert first turns this one into a replay")
    void create_insertLostToAConcurrentSameRequest_returnsTheStoredAlertAsReplay() {
        // GIVEN
        final ManualAlert stored = storedBy(request(ManualAlertRecipients.ALL_COURSE, null));
        when(manualAlertRepository.findByCreatedByAndIdempotencyKey(ACTOR, KEY))
                .thenReturn(Optional.empty(), Optional.of(stored));
        when(manualAlertRepository.insertIfAbsent(any(ManualAlert.class))).thenReturn(0);

        // WHEN
        final ManualAlertResponseDto response = service.create(request(ManualAlertRecipients.ALL_COURSE, null), KEY);

        // THEN
        assertTrue(response.isReplayed());
        verifyNoInteractions(auditor);
        assertEquals(stored.getId(), response.getId());
        verifyNoInteractions(manualNoticeService);
    }

    @Test
    @DisplayName("A key held by an alert the course scope cannot read is a 409, not an internal error")
    void create_insertLostAndKeyOutOfScope_throwsConflict() {
        // GIVEN row level security hides the alert that holds the key (same author, another course)
        when(manualAlertRepository.findByCreatedByAndIdempotencyKey(ACTOR, KEY)).thenReturn(Optional.empty());
        when(cohortSummaryQuery.getCohortRoster(COURSE)).thenReturn(List.of(roster(STUDENT_A.toString())));
        when(manualAlertRepository.insertIfAbsent(any(ManualAlert.class))).thenReturn(0);
        final ManualAlertRequestDto request = request(ManualAlertRecipients.ALL_COURSE, null);

        // WHEN
        final BusinessConflictException exception =
                assertThrows(BusinessConflictException.class, () -> service.create(request, KEY));

        // THEN
        assertEquals(KEY_REUSED, exception.getReason());
        verifyNoInteractions(auditor);
        verifyNoInteractions(manualNoticeService);
    }

    @Test
    @DisplayName("A blank Idempotency-Key is a 400 before the scope or the database are touched")
    void create_blankIdempotencyKey_throwsBeforeAnythingElse() {
        // GIVEN
        final ManualAlertRequestDto request = request(ManualAlertRecipients.ALL_COURSE, null);

        // WHEN
        final IllegalArgumentException exception =
                assertThrows(IllegalArgumentException.class, () -> service.create(request, "   "));

        // THEN
        assertEquals("The Idempotency-Key header is mandatory", exception.getMessage());
        verifyNoInteractions(reportScopeResolver, manualAlertRepository, manualNoticeService);
    }

    @Test
    @DisplayName("A null Idempotency-Key is a 400")
    void create_nullIdempotencyKey_throws() {
        // GIVEN
        final ManualAlertRequestDto request = request(ManualAlertRecipients.ALL_COURSE, null);

        // WHEN
        final IllegalArgumentException exception =
                assertThrows(IllegalArgumentException.class, () -> service.create(request, null));

        // THEN
        assertEquals("The Idempotency-Key header is mandatory", exception.getMessage());
        verifyNoInteractions(reportScopeResolver);
    }

    @Test
    @DisplayName("An Idempotency-Key of 201 characters is a 400")
    void create_idempotencyKeyOverTheLimit_throws() {
        // GIVEN
        final ManualAlertRequestDto request = request(ManualAlertRecipients.ALL_COURSE, null);
        final String tooLong = "k".repeat(ManualAlert.IDEMPOTENCY_KEY_MAX_LENGTH + 1);

        // WHEN
        final IllegalArgumentException exception =
                assertThrows(IllegalArgumentException.class, () -> service.create(request, tooLong));

        // THEN
        assertEquals("The Idempotency-Key header must contain at most 200 characters", exception.getMessage());
        verifyNoInteractions(reportScopeResolver, manualAlertRepository);
    }

    @Test
    @DisplayName("An Idempotency-Key of exactly 200 characters is accepted")
    void create_idempotencyKeyAtTheLimit_isAccepted() {
        // GIVEN
        final String atTheLimit = "k".repeat(ManualAlert.IDEMPOTENCY_KEY_MAX_LENGTH);
        when(manualAlertRepository.findByCreatedByAndIdempotencyKey(ACTOR, atTheLimit)).thenReturn(Optional.empty());
        when(cohortSummaryQuery.getCohortRoster(COURSE)).thenReturn(List.of(roster(STUDENT_A.toString())));
        when(manualAlertRepository.insertIfAbsent(any(ManualAlert.class))).thenReturn(1);

        // WHEN
        final ManualAlertResponseDto response =
                service.create(request(ManualAlertRecipients.ALL_COURSE, null), atTheLimit);

        // THEN
        assertFalse(response.isReplayed());
        assertEquals(1, response.getNoticesCount());
    }

    @Test
    @DisplayName("A course the professor does not teach is a 403 that stores and sends nothing")
    void create_courseOutOfScope_propagatesTheDenial() {
        // GIVEN
        when(reportScopeResolver.resolve(COURSE)).thenThrow(new AccessDeniedException("denied"));
        final ManualAlertRequestDto request = request(ManualAlertRecipients.ALL_COURSE, null);

        // WHEN
        final AccessDeniedException exception =
                assertThrows(AccessDeniedException.class, () -> service.create(request, KEY));

        // THEN
        assertEquals("denied", exception.getMessage());
        verifyNoInteractions(manualAlertRepository, manualNoticeService, cohortSummaryQuery);
    }

    @Test
    @DisplayName("The course scope is applied before the key is looked up")
    void create_validRequest_resolvesTheScopeBeforeReadingTheKey() {
        // GIVEN
        final ManualAlert stored = storedBy(request(ManualAlertRecipients.ALL_COURSE, null));
        when(manualAlertRepository.findByCreatedByAndIdempotencyKey(ACTOR, KEY)).thenReturn(Optional.of(stored));

        // WHEN
        service.create(request(ManualAlertRecipients.ALL_COURSE, null), KEY);

        // THEN
        final InOrder order = inOrder(reportScopeResolver, manualAlertRepository);
        order.verify(reportScopeResolver).resolve(COURSE);
        order.verify(manualAlertRepository).findByCreatedByAndIdempotencyKey(ACTOR, KEY);
    }

    @Test
    @DisplayName("Without a named caller the alert is stored as created by 'system', and its key is looked up for 'system'")
    void create_noAuthentication_storesSystemAsAuthor() {
        // GIVEN
        SecurityContextHolder.clearContext();
        givenANewAlertForOneStudent("system");

        // WHEN
        final ManualAlertResponseDto response = service.create(request(ManualAlertRecipients.ALL_COURSE, null), KEY);

        // THEN
        assertEquals("system", response.getCreatedBy());
    }

    @Test
    @DisplayName("A blank caller name is stored as 'system'")
    void create_blankCallerName_storesSystemAsAuthor() {
        // GIVEN
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("  ", null, List.of()));
        givenANewAlertForOneStudent("system");

        // WHEN
        final ManualAlertResponseDto response = service.create(request(ManualAlertRecipients.ALL_COURSE, null), KEY);

        // THEN
        assertEquals("system", response.getCreatedBy());
    }

    @Test
    @DisplayName("A caller name longer than the column is cut to 64 characters")
    void create_longCallerName_isCutToTheColumnLength() {
        // GIVEN
        final String cut = "u".repeat(ManualAlert.IDENTIFIER_LENGTH);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("u".repeat(70), null, List.of()));
        givenANewAlertForOneStudent(cut);

        // WHEN
        final ManualAlertResponseDto response = service.create(request(ManualAlertRecipients.ALL_COURSE, null), KEY);

        // THEN
        assertEquals(cut, response.getCreatedBy());
    }

    @Test
    @DisplayName("list with a course resolves its scope and lists only that course")
    void list_withCourse_listsTheCourse() {
        // GIVEN
        final ManualAlert stored = storedBy(request(ManualAlertRecipients.ALL_COURSE, null));
        when(manualAlertRepository.findByOrganizationIdAndCourseIdAndDeletedAtIsNullOrderByCreatedAtDesc(ORGANIZATION, COURSE)).thenReturn(List.of(stored));

        // WHEN
        final List<ManualAlertResponseDto> alerts = service.list(" " + COURSE + " ");

        // THEN
        assertEquals(1, alerts.size());
        assertFalse(alerts.get(0).isReplayed());
        verify(reportScopeResolver).resolve(COURSE);
        verify(manualAlertRepository, never()).findAllByOrganizationIdAndDeletedAtIsNullOrderByCreatedAtDesc(ORGANIZATION);
    }

    @Test
    @DisplayName("list without a course resolves the platform scope (ADMIN) and lists every course")
    void list_blankCourse_listsThePlatform() {
        // GIVEN
        when(manualAlertRepository.findAllByOrganizationIdAndDeletedAtIsNullOrderByCreatedAtDesc(ORGANIZATION)).thenReturn(List.of());

        // WHEN
        final List<ManualAlertResponseDto> blank = service.list("  ");
        final List<ManualAlertResponseDto> missing = service.list(null);

        // THEN
        assertTrue(blank.isEmpty());
        assertTrue(missing.isEmpty());
        verify(reportScopeResolver, times(2)).resolve(null);
    }

    @Test
    @DisplayName("create stores the alert in the organization the scope resolved")
    void create_resolvedScope_storesTheOrganizationOfTheScope() {
        // GIVEN
        givenANewAlertForOneStudent(ACTOR);

        // WHEN
        service.create(request(ManualAlertRecipients.ALL_COURSE, null), KEY);

        // THEN
        final ArgumentCaptor<ManualAlert> stored = ArgumentCaptor.forClass(ManualAlert.class);
        verify(manualAlertRepository).insertIfAbsent(stored.capture());
        assertEquals(ORGANIZATION, stored.getValue().getOrganizationId());
    }

    @Test
    @DisplayName("list without a course never reads the alerts of another organization")
    void list_blankCourse_readsOnlyTheOrganizationOfTheScope() {
        // GIVEN
        when(manualAlertRepository.findAllByOrganizationIdAndDeletedAtIsNullOrderByCreatedAtDesc(ORGANIZATION)).thenReturn(List.of());

        // WHEN
        service.list(null);

        // THEN
        verify(manualAlertRepository).findAllByOrganizationIdAndDeletedAtIsNullOrderByCreatedAtDesc(ORGANIZATION);
        verify(manualAlertRepository, never()).findByOrganizationIdAndCourseIdAndDeletedAtIsNullOrderByCreatedAtDesc(any(), any());
    }

    private void givenANewAlertForOneStudent(final String author) {
        when(manualAlertRepository.findByCreatedByAndIdempotencyKey(author, KEY)).thenReturn(Optional.empty());
        when(cohortSummaryQuery.getCohortRoster(COURSE)).thenReturn(List.of(roster(STUDENT_A.toString())));
        when(manualAlertRepository.insertIfAbsent(any(ManualAlert.class))).thenReturn(1);
    }

    /**
     * Runs a first, successful creation of the request and returns the alert it stored, with its real
     * fingerprint. The interactions of that first call are cleared, so each test checks only its own.
     */
    private ManualAlert storedBy(final ManualAlertRequestDto request) {
        when(manualAlertRepository.findByCreatedByAndIdempotencyKey(ACTOR, KEY)).thenReturn(Optional.empty());
        if (request.getRecipients() == ManualAlertRecipients.ALL_COURSE) {
            when(cohortSummaryQuery.getCohortRoster(request.getCourseId().trim()))
                    .thenReturn(List.of(roster(STUDENT_A.toString())));
        }
        when(manualAlertRepository.insertIfAbsent(any(ManualAlert.class))).thenReturn(1);
        service.create(request, KEY);
        final ArgumentCaptor<ManualAlert> stored = ArgumentCaptor.forClass(ManualAlert.class);
        verify(manualAlertRepository).insertIfAbsent(stored.capture());
        clearInvocations(manualAlertRepository, manualNoticeService, cohortSummaryQuery, reportScopeResolver, auditor);
        return stored.getValue();
    }

    private static ManualAlertRequestDto request(final ManualAlertRecipients recipients, final List<UUID> studentIds) {
        return ManualAlertRequestDto.builder()
                .courseId(COURSE)
                .title("  Recuperatorio  ")
                .message("  El recuperatorio es el lunes.  ")
                .recipients(recipients)
                .studentIds(studentIds)
                .build();
    }

    private static CohortRosterDto roster(final String studentId) {
        final CohortRosterDto dto = new CohortRosterDto();
        dto.setCourseId(COURSE);
        dto.setStudentId(studentId);
        return dto;
    }
    @Test
    @DisplayName("A key held by an alert of another organization is a 409 without leaking replay")
    void create_keyHeldByOtherOrganization_throwsConflictWithoutLeaking() {
        // GIVEN: insert fails, but the existing alert belongs to another organization
        UUID otherOrg = UUID.fromString("99999999-9999-4999-8999-999999999999");
        ManualAlert foreignAlert = new ManualAlert();
        foreignAlert.setId(UUID.randomUUID());
        foreignAlert.setOrganizationId(otherOrg);
        foreignAlert.setCreatedBy(ACTOR);
        foreignAlert.setIdempotencyKey(KEY);

        when(manualAlertRepository.findByCreatedByAndIdempotencyKey(ACTOR, KEY))
                .thenReturn(Optional.empty(), Optional.of(foreignAlert));
        when(cohortSummaryQuery.getCohortRoster(COURSE)).thenReturn(List.of(roster(STUDENT_A.toString())));
        when(manualAlertRepository.insertIfAbsent(any(ManualAlert.class))).thenReturn(0);
        final ManualAlertRequestDto request = request(ManualAlertRecipients.ALL_COURSE, null);

        // WHEN
        final BusinessConflictException exception =
                assertThrows(BusinessConflictException.class, () -> service.create(request, KEY));

        // THEN
        assertEquals(KEY_REUSED, exception.getReason());
        verifyNoInteractions(auditor);
        verifyNoInteractions(manualNoticeService);
    }

    @Test
    @DisplayName("delete without an id rejects the input and writes nothing")
    void delete_nullId_rejectsInputAndWritesNothing() {
        // GIVEN / WHEN / THEN
        assertThrows(IllegalArgumentException.class, () -> service.delete(null));
        verify(manualAlertRepository, never()).markDeleted(any(), any(), any());
    }

    @Test
    @DisplayName("delete marks the alert of the organization as removed, never deletes the row and sends nothing")
    void delete_existingAlert_marksItRemovedWithoutPhysicalDeletion() {
        // GIVEN
        final UUID id = UUID.randomUUID();
        ManualAlert before = new ManualAlert();
        before.setId(id);
        when(manualAlertRepository.findByIdAndOrganizationId(id, ORGANIZATION)).thenReturn(Optional.of(before));
        when(manualAlertRepository.markDeleted(eq(id), eq(ORGANIZATION), any(OffsetDateTime.class))).thenReturn(1);

        // WHEN
        service.delete(id);

        // THEN: the organization-wide scope is asked, the row stays and no notice is retracted or sent
        verify(reportScopeResolver).resolve(null);
        verify(manualAlertRepository).markDeleted(eq(id), eq(ORGANIZATION), any(OffsetDateTime.class));
        verify(manualAlertRepository, never()).deleteById(any());
        verifyNoInteractions(manualNoticeService);
        InOrder ordered = inOrder(manualAlertRepository, auditor);
        ordered.verify(manualAlertRepository).findByIdAndOrganizationId(id, ORGANIZATION);
        ordered.verify(manualAlertRepository).markDeleted(eq(id), eq(ORGANIZATION), any(OffsetDateTime.class));
        ordered.verify(auditor).deleted(before);
    }

    @Test
    @DisplayName("delete of a missing, foreign or already removed alert is a 404 with the manual alert id")
    void delete_missingAlert_reportsNotFound() {
        // GIVEN
        final UUID id = UUID.randomUUID();

        // WHEN
        final ResourceNotFoundException error =
                assertThrows(ResourceNotFoundException.class, () -> service.delete(id));

        // THEN
        assertEquals(BackofficeErrorCode.BACKOFFICE_ALERT_NOT_FOUND, error.getErrorCode());
        assertEquals(String.valueOf(id), error.getParams().get("manual_alert_id"));
        verifyNoInteractions(auditor);
    }

    /** Builds the response fixture without running reflection-based mapping.
     * @param alert source alert
     * @return response supplied by the mapper mock
     */
    private ManualAlertResponseDto response(final ManualAlert alert) {
        return ManualAlertResponseDto.builder().id(alert.getId()).courseId(alert.getCourseId())
                .title(alert.getTitle()).message(alert.getMessage()).recipients(alert.getRecipients())
                .noticesCount(alert.getNoticesCount()).createdBy(alert.getCreatedBy())
                .createdAt(alert.getCreatedAt()).build();
    }

    /** A concurrent logical deletion must not generate a second audit. */
    @Test
    @DisplayName("Concurrent deletion returns 404 without audit")
    void delete_removedAfterPreRead_recordsNothing() {
        // GIVEN
        UUID id = UUID.randomUUID();
        when(manualAlertRepository.findByIdAndOrganizationId(id, ORGANIZATION))
                .thenReturn(Optional.of(new ManualAlert()));
        // WHEN
        assertThrows(ResourceNotFoundException.class, () -> service.delete(id));
        // THEN
        verify(manualAlertRepository).markDeleted(eq(id), eq(ORGANIZATION), any());
        verifyNoInteractions(auditor);
    }

    /** Notice failure prevents the success audit. */
    @Test
    @DisplayName("Notice failure does not record creation")
    void create_noticeFailure_recordsNothing() {
        // GIVEN
        givenANewAlertForOneStudent(ACTOR);
        doThrow(new IllegalStateException("Outbox unavailable")).when(manualNoticeService)
                .notify(any(), anyString(), eq(ACTOR), eq(ORGANIZATION));
        // WHEN
        assertThrows(IllegalStateException.class,
                () -> service.create(request(ManualAlertRecipients.ALL_COURSE, null), KEY));
        // THEN
        verifyNoInteractions(auditor);
    }

    /** Creation audit failures must reach the transaction interceptor. */
    @Test
    @DisplayName("Creation audit failure propagates for rollback")
    void create_auditFailure_propagatesException() {
        // GIVEN
        givenANewAlertForOneStudent(ACTOR);
        IllegalStateException failure = new IllegalStateException("Audit unavailable");
        doThrow(failure).when(auditor).created(any());
        // WHEN
        IllegalStateException thrown = assertThrows(IllegalStateException.class,
                () -> service.create(request(ManualAlertRecipients.ALL_COURSE, null), KEY));
        // THEN
        assertEquals(failure, thrown);
        verify(auditor).created(any());
    }

    /** Deletion audit failures must reach the transaction interceptor. */
    @Test
    @DisplayName("Deletion audit failure propagates for rollback")
    void delete_auditFailure_propagatesException() {
        // GIVEN
        UUID id = UUID.randomUUID();
        ManualAlert before = new ManualAlert();
        when(manualAlertRepository.findByIdAndOrganizationId(id, ORGANIZATION)).thenReturn(Optional.of(before));
        when(manualAlertRepository.markDeleted(eq(id), eq(ORGANIZATION), any())).thenReturn(1);
        IllegalStateException failure = new IllegalStateException("Audit unavailable");
        doThrow(failure).when(auditor).deleted(before);
        // WHEN
        IllegalStateException thrown = assertThrows(IllegalStateException.class, () -> service.delete(id));
        // THEN
        assertEquals(failure, thrown);
        verify(auditor).deleted(before);
    }

    @Test
    @DisplayName("delete without the organization-wide scope is denied before any write")
    void delete_deniedScope_neverWrites() {
        // GIVEN
        final UUID id = UUID.randomUUID();
        when(reportScopeResolver.resolve(null)).thenThrow(new AccessDeniedException("Administrator scope required"));

        // WHEN / THEN
        assertThrows(AccessDeniedException.class, () -> service.delete(id));
        verify(manualAlertRepository, never()).markDeleted(any(), any(), any());
    }
}
