package ar.edu.utn.frc.tup.p4.progress.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import ar.edu.utn.frc.tup.p4.TestOrganizations;

import ar.edu.utn.frc.tup.p4.progress.model.CourseAttemptFilter;
import ar.edu.utn.frc.tup.p4.progress.model.CourseChallengeAttemptFilter;
import ar.edu.utn.frc.tup.p4.progress.model.CourseAttemptOrder;
import ar.edu.utn.frc.tup.p4.progress.model.StudentLatestAttemptFilter;
import ar.edu.utn.frc.tup.p4.progress.model.StudentLatestAttemptOrder;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptReversalDetailResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.CourseAttemptResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptReversalStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

@ExtendWith(MockitoExtension.class)
@SuppressWarnings("PMD.CommentSize")
class CourseAttemptQueriesTest {

    @Mock private ChallengeRepository challengeRepository;
    @Mock private AttemptRepository attemptRepository;
    @Mock private AttemptResultRepository attemptResultRepository;
    @Mock private ProgressAccessPolicy accessPolicy;
    @Mock private AttemptOutcomeViews outcomeViews;

    private CourseAttemptQueries queries;

    private final UUID requesterId = UUID.randomUUID();
    private final List<String> roles = List.of("ROLE_PROFESSOR");
    private final UUID courseId = UUID.randomUUID();
    private final UUID challengeId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        queries = new CourseAttemptQueries(
                challengeRepository,
                attemptRepository,
                attemptResultRepository,
                accessPolicy,
                outcomeViews);
    }

    @Test
    @DisplayName("Throws ChallengeNotFoundException when challenge does not exist")
    void throwsNotFoundWhenChallengeMissing() {
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> queries.getCourseChallengeAttempts(
                requesterId, roles, TestOrganizations.TEST_ORGANIZATION, courseId, challengeId, CourseChallengeAttemptFilter.NONE, PageRequest.of(0, CourseAttemptQueries.MAX_PAGE_SIZE)))
                .isInstanceOf(ChallengeNotFoundException.class);

        verify(accessPolicy).validateCourseAccess(requesterId, roles, TestOrganizations.TEST_ORGANIZATION, courseId);
    }

    @Test
    @DisplayName("Returns empty list without querying results when no attempts found")
    void returnsEmptyListWhenNoAttempts() {
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(
                ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(challengeId).build()));
        when(challengeRepository.existsByIdAndType(challengeId, ChallengeType.PRACTICAL)).thenReturn(false);
        when(attemptRepository.findTeacherReviewAttempts(eq(TestOrganizations.TEST_ORGANIZATION),eq(courseId),eq(challengeId),any(),eq(false),any(),any()))
                .thenReturn(new PageImpl<>(List.of()));

        List<CourseAttemptResponse> result = queries.getCourseChallengeAttempts(
                requesterId, roles, TestOrganizations.TEST_ORGANIZATION, courseId, challengeId, CourseChallengeAttemptFilter.NONE, PageRequest.of(0, CourseAttemptQueries.MAX_PAGE_SIZE)).getContent();

        assertThat(result).isEmpty();
    }

    @Test
    @DisplayName("Maps completed attempt with score, verdict and duration")
    void mapsCompletedAttempt() {
        UUID attemptId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        LocalDateTime start = LocalDateTime.of(2026, 10, 10, 10, 0);
        LocalDateTime complete = LocalDateTime.of(2026, 10, 10, 10, 45);

        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .studentId(studentId)
                .courseId(courseId)
                .challengeId(challengeId)
                .attemptNumber(1)
                .status(AttemptStatus.COMPLETED)
                .startedAt(start)
                .completedAt(complete)
                .isLate(false)
                .build();

        AttemptResultEntity attemptResult = AttemptResultEntity.builder()
                .attemptId(attemptId)
                .score(new BigDecimal("95.00"))
                .status(AcademicResultStatus.PASSED)
                .build();

        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(
                ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(challengeId).build()));
        when(challengeRepository.existsByIdAndType(challengeId, ChallengeType.PRACTICAL)).thenReturn(false);
        when(attemptRepository.findTeacherReviewAttempts(eq(TestOrganizations.TEST_ORGANIZATION),eq(courseId),eq(challengeId),any(),eq(false),any(),any()))
                .thenReturn(new PageImpl<>(List.of(attempt)));
        when(attemptResultRepository.findByAttemptIdIn(List.of(attemptId)))
                .thenReturn(List.of(attemptResult));
        when(outcomeViews.reversalViews(List.of(attemptId))).thenReturn(Map.of());

        List<CourseAttemptResponse> result = queries.getCourseChallengeAttempts(
                requesterId, roles, TestOrganizations.TEST_ORGANIZATION, courseId, challengeId, CourseChallengeAttemptFilter.NONE, PageRequest.of(0, CourseAttemptQueries.MAX_PAGE_SIZE)).getContent();

        assertThat(result).hasSize(1);
        CourseAttemptResponse response = result.get(0);
        assertThat(response.attemptId()).isEqualTo(attemptId);
        assertThat(response.studentId()).isEqualTo(studentId);
        assertThat(response.courseId()).isEqualTo(courseId);
        assertThat(response.challengeId()).isEqualTo(challengeId);
        assertThat(response.attemptNumber()).isEqualTo(1);
        assertThat(response.status()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(response.durationMinutes()).isEqualTo(45L);
        assertThat(response.score()).isEqualByComparingTo("95.00");
        assertThat(response.effectiveScore()).isEqualByComparingTo("95.00");
        assertThat(response.countedScore()).isEqualByComparingTo("95.00");
        assertThat(response.verdict()).isEqualTo(AcademicResultStatus.PASSED);
        assertThat(response.closureReason()).isNull();
        assertThat(response.attemptReversal()).isNull();
    }

    @Test
    @DisplayName("Maps challenge attempts with attached reversal outcome (G09-HU40)")
    void mapsChallengeAttemptsWithReversal() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder()
                .id(attemptId)
                .studentId(UUID.randomUUID())
                .courseId(courseId)
                .challengeId(challengeId)
                .attemptNumber(1)
                .status(AttemptStatus.COMPLETED)
                .startedAt(LocalDateTime.of(2026, 10, 10, 10, 0))
                .completedAt(LocalDateTime.of(2026, 10, 10, 10, 30))
                .isLate(false)
                .build();
        AttemptReversalDetailResponse reversal = new AttemptReversalDetailResponse(
                UUID.randomUUID(), UUID.randomUUID(), "Regrade required", UUID.randomUUID(),
                "PROFESSOR", Instant.now(), AttemptReversalStatus.PENDING, null, null, null);

        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(
                ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(challengeId).build()));
        when(challengeRepository.existsByIdAndType(challengeId, ChallengeType.PRACTICAL)).thenReturn(false);
        when(attemptRepository.findTeacherReviewAttempts(eq(TestOrganizations.TEST_ORGANIZATION),eq(courseId),eq(challengeId),any(),eq(false),any(),any()))
                .thenReturn(new PageImpl<>(List.of(attempt)));
        when(attemptResultRepository.findByAttemptIdIn(List.of(attemptId))).thenReturn(List.of());
        when(outcomeViews.reversalViews(List.of(attemptId))).thenReturn(Map.of(attemptId, reversal));

        List<CourseAttemptResponse> result = queries.getCourseChallengeAttempts(
                requesterId, roles, TestOrganizations.TEST_ORGANIZATION, courseId, challengeId, CourseChallengeAttemptFilter.NONE, PageRequest.of(0, CourseAttemptQueries.MAX_PAGE_SIZE)).getContent();

        assertThat(result).hasSize(1);
        assertThat(result.get(0).attemptReversal()).isNotNull();
        assertThat(result.get(0).attemptReversal().status()).isEqualTo(AttemptReversalStatus.PENDING);
        assertThat(result.get(0).attemptReversal().reason()).isEqualTo("Regrade required");
    }

    @Test
    @DisplayName("Maps expired attempt with closure reason and null scores")
    void mapsClosedAttemptWithClosureReason() {
        UUID attemptId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        LocalDateTime start = LocalDateTime.of(2026, 10, 10, 10, 0);

        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .studentId(studentId)
                .courseId(courseId)
                .challengeId(challengeId)
                .attemptNumber(1)
                .status(AttemptStatus.FAILED)
                .startedAt(start)
                .closureReason("TIMEOUT")
                .isLate(true)
                .build();

        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(
                ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(challengeId).build()));
        when(challengeRepository.existsByIdAndType(challengeId, ChallengeType.PRACTICAL)).thenReturn(false);
        when(attemptRepository.findTeacherReviewAttempts(eq(TestOrganizations.TEST_ORGANIZATION), eq(courseId), eq(challengeId),
                eq(List.of(AttemptStatus.FAILED)), eq(false), any(), any()))
                .thenReturn(new PageImpl<>(List.of(attempt)));
        when(attemptResultRepository.findByAttemptIdIn(List.of(attemptId)))
                .thenReturn(List.of());
        when(outcomeViews.reversalViews(List.of(attemptId))).thenReturn(Map.of());

        List<CourseAttemptResponse> result = queries.getCourseChallengeAttempts(
                requesterId, roles, TestOrganizations.TEST_ORGANIZATION, courseId, challengeId, new CourseChallengeAttemptFilter(AttemptStatus.FAILED, java.util.Set.of()), PageRequest.of(0, CourseAttemptQueries.MAX_PAGE_SIZE)).getContent();

        assertThat(result).hasSize(1);
        CourseAttemptResponse response = result.get(0);
        assertThat(response.attemptId()).isEqualTo(attemptId);
        assertThat(response.status()).isEqualTo(AttemptStatus.FAILED);
        assertThat(response.score()).isNull();
        assertThat(response.effectiveScore()).isNull();
        assertThat(response.verdict()).isNull();
        assertThat(response.closureReason()).isEqualTo("TIMEOUT");
        assertThat(response.late()).isTrue();
    }

    @Test
    @DisplayName("Filters challenge attempts by status when requested")
    void filtersChallengeAttemptsByStatus() {
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(
                ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(challengeId).build()));
        when(challengeRepository.existsByIdAndType(challengeId, ChallengeType.PRACTICAL)).thenReturn(false);
        when(attemptRepository.findTeacherReviewAttempts(eq(TestOrganizations.TEST_ORGANIZATION), eq(courseId), eq(challengeId),
                eq(List.of(AttemptStatus.SUBMITTED)), eq(false), any(), any())).thenReturn(new PageImpl<>(List.of()));

        List<CourseAttemptResponse> result = queries.getCourseChallengeAttempts(
                requesterId, roles, TestOrganizations.TEST_ORGANIZATION, courseId, challengeId, new CourseChallengeAttemptFilter(AttemptStatus.SUBMITTED, java.util.Set.of()), PageRequest.of(0, CourseAttemptQueries.MAX_PAGE_SIZE)).getContent();

        assertThat(result).isEmpty();
        verify(attemptRepository).findTeacherReviewAttempts(eq(TestOrganizations.TEST_ORGANIZATION), eq(courseId), eq(challengeId),
                eq(List.of(AttemptStatus.SUBMITTED)), eq(false), any(), any());
    }

    @Test
    @DisplayName("Uses pending correction states for an empty course status filter")
    void defaultsCourseAttemptsToPendingCorrectionStates() {
        when(attemptRepository.findTeacherReviewQueue(eq(TestOrganizations.TEST_ORGANIZATION), eq(courseId),
                eq(ProgressRules.PENDING_CORRECTION_STATES), eq(CourseAttemptFilter.SCOPE_ALL), any(), any(), any()))
                .thenReturn(new PageImpl<>(List.of()));

        List<CourseAttemptResponse> result = queries.getCourseAttempts(requesterId, roles, TestOrganizations.TEST_ORGANIZATION, courseId, List.of(), CourseAttemptFilter.NONE, PageRequest.of(0, CourseAttemptQueries.MAX_PAGE_SIZE)).getContent();

        assertThat(result).isEmpty();
        verify(accessPolicy).validateCourseAccess(requesterId, roles, TestOrganizations.TEST_ORGANIZATION, courseId);
        verify(attemptRepository).findTeacherReviewQueue(eq(TestOrganizations.TEST_ORGANIZATION), eq(courseId),
                eq(ProgressRules.PENDING_CORRECTION_STATES), eq(CourseAttemptFilter.SCOPE_ALL), any(), any(), any());
    }

    @Test
    @DisplayName("Queue without filter or order sorts by start then id, newest first, as before")
    void queueDefaultOrderIsStartedAtDescThenIdDesc() {
        Pageable requested = queueRequestedPage(PageRequest.of(2, 7), null);

        assertThat(requested.getSort()).isEqualTo(Sort.by(Sort.Order.desc("startedAt"), Sort.Order.desc("id")));
        assertThat(requested.getPageNumber()).isEqualTo(2);
        assertThat(requested.getPageSize()).isEqualTo(7);
    }

    @Test
    @DisplayName("Queue sorts by delivery with the attempts without delivery last")
    void queueSortsBySubmittedAtWithNullsLast() {
        assertThat(CourseAttemptOrder.SUBMITTED_AT_ASC.sort())
                .isEqualTo(Sort.by(Sort.Order.asc("submittedAt").nullsLast(), Sort.Order.asc("id")));
        assertThat(CourseAttemptOrder.SUBMITTED_AT_DESC.sort())
                .isEqualTo(Sort.by(Sort.Order.desc("submittedAt").nullsLast(), Sort.Order.desc("id")));
        assertThat(queueRequestedPage(PageRequest.of(2, 7, CourseAttemptOrder.SUBMITTED_AT_DESC.sort()), null).getSort())
                .isEqualTo(CourseAttemptOrder.SUBMITTED_AT_DESC.sort());
    }

    @Test
    @DisplayName("Queue passes the filter flags and a placeholder id for an unused list")
    void queuePassesFlagsAndPlaceholderForUnusedLists() {
        UUID student = UUID.randomUUID();
        when(attemptRepository.findTeacherReviewQueue(any(), any(), any(), anyInt(), any(), any(), any()))
                .thenReturn(new PageImpl<>(List.of()));

        queries.getCourseAttempts(requesterId, roles, TestOrganizations.TEST_ORGANIZATION, courseId, List.of(),
                new CourseAttemptFilter(java.util.Set.of(), java.util.Set.of(student), true), PageRequest.of(0, 20));

        verify(attemptRepository).findTeacherReviewQueue(eq(TestOrganizations.TEST_ORGANIZATION), eq(courseId),
                eq(ProgressRules.PENDING_CORRECTION_STATES), eq(CourseAttemptFilter.SCOPE_STUDENTS),
                eq(List.of(new UUID(0L, 0L))), eq(java.util.Set.of(student)), any());
    }

    private Pageable queueRequestedPage(Pageable requested, CourseAttemptFilter filter) {
        when(attemptRepository.findTeacherReviewQueue(any(), any(), any(), anyInt(), any(), any(), any()))
                .thenReturn(new PageImpl<>(List.of()));

        queries.getCourseAttempts(requesterId, roles, TestOrganizations.TEST_ORGANIZATION, courseId, List.of(),
                filter, requested);

        ArgumentCaptor<Pageable> page = ArgumentCaptor.forClass(Pageable.class);
        verify(attemptRepository).findTeacherReviewQueue(any(), any(), any(), anyInt(), any(), any(), page.capture());
        return page.getValue();
    }

    private AttemptEntity trackedAttempt(UUID student, int number, AttemptStatus status, LocalDateTime startedAt) {
        return AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID()).studentId(student).courseId(courseId).challengeId(challengeId)
                .attemptNumber(number).status(status).startedAt(startedAt).isLate(false).build();
    }

    private void stubChallengeExists() {
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(ChallengeEntity.builder()
                .organizationId(TestOrganizations.TEST_ORGANIZATION).id(challengeId).build()));
    }

    private static AttemptRepository.StudentLatestAttemptRow latestRow(UUID attemptId, UUID studentId, long count) {
        return new AttemptRepository.StudentLatestAttemptRow() {
            @Override
            public UUID getAttemptId() {
                return attemptId;
            }

            @Override
            public UUID getStudentId() {
                return studentId;
            }

            @Override
            public long getAttemptCount() {
                return count;
            }
        };
    }

    private static AttemptRepository.ChallengeTrackingCounts trackingCounts(
            long students, long solving, long pending, long finished) {
        return new AttemptRepository.ChallengeTrackingCounts() {
            @Override
            public long getStudentsWithAttempts() {
                return students;
            }

            @Override
            public long getSolving() {
                return solving;
            }

            @Override
            public long getPending() {
                return pending;
            }

            @Override
            public long getFinished() {
                return finished;
            }
        };
    }

    private StudentLatestAttemptFilter latestFilter(java.util.Set<AttemptStatus> statuses,
            StudentLatestAttemptOrder order) {
        return new StudentLatestAttemptFilter(java.util.Set.of(), statuses, order);
    }

    @Test
    @DisplayName("Latest attempts: loads only the paged latest attempts and preserves database order")
    void returnsOneRowPerStudentWithAttemptCount() {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        LocalDateTime base = LocalDateTime.of(2026, 11, 4, 10, 0);
        AttemptEntity firstLatest = trackedAttempt(first, 2, AttemptStatus.STARTED, base.plusHours(2));
        AttemptEntity secondOnly = trackedAttempt(second, 1, AttemptStatus.PENDING_MANUAL, base.plusHours(1));
        stubChallengeExists();
        when(attemptRepository.findStudentLatestAttempts(eq(TestOrganizations.TEST_ORGANIZATION), eq(courseId),
                eq(challengeId), any(), eq("started_at_desc"), eq(PageRequest.of(0, 20))))
                .thenReturn(new PageImpl<>(
                        List.of(latestRow(firstLatest.getId(), first, 2), latestRow(secondOnly.getId(), second, 1)),
                        PageRequest.of(0, 20), 2));
        // Return entities in reverse order to prove DB projection order is preserved.
        when(attemptRepository.findByOrganizationIdAndIdInAndDeletedAtIsNull(
                TestOrganizations.TEST_ORGANIZATION, List.of(firstLatest.getId(), secondOnly.getId())))
                .thenReturn(List.of(secondOnly, firstLatest));
        when(attemptResultRepository.findByAttemptIdIn(List.of(firstLatest.getId(), secondOnly.getId())))
                .thenReturn(List.of());
        when(outcomeViews.reversalViews(List.of(firstLatest.getId(), secondOnly.getId()))).thenReturn(Map.of());

        var page = queries.getStudentLatestAttempts(requesterId, roles, TestOrganizations.TEST_ORGANIZATION, courseId,
                challengeId, latestFilter(java.util.Set.of(), null), PageRequest.of(0, 20));

        assertThat(page.getTotalElements()).isEqualTo(2);
        assertThat(page.getContent()).extracting(row -> row.studentId()).containsExactly(first, second);
        assertThat(page.getContent().get(0).attemptCount()).isEqualTo(2);
        assertThat(page.getContent().get(0).latestAttempt().attemptId()).isEqualTo(firstLatest.getId());
        assertThat(page.getContent().get(1).attemptCount()).isEqualTo(1);
        verify(accessPolicy).validateCourseAccess(requesterId, roles, TestOrganizations.TEST_ORGANIZATION, courseId);
    }

    @Test
    @DisplayName("Latest attempts: forwards status filter names and sort order to the database query")
    void forwardsStatusFilterAndOrderToDatabase() {
        UUID student = UUID.randomUUID();
        LocalDateTime base = LocalDateTime.of(2026, 11, 4, 10, 0);
        AttemptEntity completed = trackedAttempt(student, 1, AttemptStatus.COMPLETED, base);
        stubChallengeExists();
        when(attemptRepository.findStudentLatestAttempts(eq(TestOrganizations.TEST_ORGANIZATION), eq(courseId),
                eq(challengeId), eq(List.of("COMPLETED")), eq("score_desc"), eq(PageRequest.of(0, 20))))
                .thenReturn(new PageImpl<>(List.of(latestRow(completed.getId(), student, 1)),
                        PageRequest.of(0, 20), 1));
        when(attemptRepository.findByOrganizationIdAndIdInAndDeletedAtIsNull(
                TestOrganizations.TEST_ORGANIZATION, List.of(completed.getId()))).thenReturn(List.of(completed));
        when(attemptResultRepository.findByAttemptIdIn(List.of(completed.getId()))).thenReturn(List.of(
                AttemptResultEntity.builder().attemptId(completed.getId()).score(new BigDecimal("90.00"))
                        .status(AcademicResultStatus.PASSED).build()));
        when(outcomeViews.reversalViews(List.of(completed.getId()))).thenReturn(Map.of());

        var page = queries.getStudentLatestAttempts(requesterId, roles, TestOrganizations.TEST_ORGANIZATION, courseId,
                challengeId, latestFilter(java.util.Set.of(AttemptStatus.COMPLETED), StudentLatestAttemptOrder.SCORE_DESC),
                PageRequest.of(0, 20));

        assertThat(page.getTotalElements()).isEqualTo(1);
        assertThat(page.getContent()).singleElement().satisfies(row -> {
            assertThat(row.studentId()).isEqualTo(student);
            assertThat(row.latestAttempt().score()).isEqualByComparingTo("90.00");
        });
    }

    @Test
    @DisplayName("Latest attempts: empty page beyond total skips entity, result and reversal lookups")
    void emptyPageBeyondTotalSkipsDetailLookups() {
        stubChallengeExists();
        when(attemptRepository.findStudentLatestAttempts(eq(TestOrganizations.TEST_ORGANIZATION), eq(courseId),
                eq(challengeId), any(), eq("started_at_desc"), eq(PageRequest.of(5, 2))))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(5, 2), 3));

        var beyond = queries.getStudentLatestAttempts(requesterId, roles, TestOrganizations.TEST_ORGANIZATION,
                courseId, challengeId, latestFilter(java.util.Set.of(), null), PageRequest.of(5, 2));

        assertThat(beyond.getTotalElements()).isEqualTo(3);
        assertThat(beyond.getContent()).isEmpty();
        org.mockito.Mockito.verifyNoInteractions(attemptResultRepository, outcomeViews);
    }

    @Test
    @DisplayName("Latest attempts: student ids route to the student-scoped database query")
    void studentIdsUseScopedDatabaseQuery() {
        UUID foreign = UUID.randomUUID();
        stubChallengeExists();
        when(attemptRepository.findStudentLatestAttemptsForStudents(eq(TestOrganizations.TEST_ORGANIZATION), eq(courseId),
                eq(challengeId), eq(java.util.Set.of(foreign)), any(), eq("started_at_desc"), eq(PageRequest.of(0, 20))))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 20), 0));

        var page = queries.getStudentLatestAttempts(requesterId, roles, TestOrganizations.TEST_ORGANIZATION, courseId,
                challengeId, new StudentLatestAttemptFilter(java.util.Set.of(foreign), java.util.Set.of(), null),
                PageRequest.of(0, 20));

        assertThat(page.getContent()).isEmpty();
        assertThat(page.getTotalElements()).isZero();
        verify(attemptRepository).findStudentLatestAttemptsForStudents(eq(TestOrganizations.TEST_ORGANIZATION), eq(courseId),
                eq(challengeId), eq(java.util.Set.of(foreign)), any(), eq("started_at_desc"), eq(PageRequest.of(0, 20)));
    }

    @Test
    @DisplayName("Tracking summary: delegates aggregation to the database and maps scalar counts")
    void bucketsStudentsByLatestAttempt() {
        stubChallengeExists();
        when(attemptRepository.summarizeChallengeTracking(TestOrganizations.TEST_ORGANIZATION, courseId, challengeId))
                .thenReturn(trackingCounts(7, 3, 2, 2));

        var summary = queries.getChallengeTrackingSummary(requesterId, roles, TestOrganizations.TEST_ORGANIZATION,
                courseId, challengeId);

        assertThat(summary.studentsWithAttempts()).isEqualTo(7);
        assertThat(summary.solving()).isEqualTo(3);
        assertThat(summary.pending()).isEqualTo(2);
        assertThat(summary.finished()).isEqualTo(2);
        verify(accessPolicy).validateCourseAccess(requesterId, roles, TestOrganizations.TEST_ORGANIZATION, courseId);
    }

    @Test
    @DisplayName("Tracking summary: a challenge without attempts returns zeros")
    void emptyChallengeReturnsZeros() {
        stubChallengeExists();
        when(attemptRepository.summarizeChallengeTracking(TestOrganizations.TEST_ORGANIZATION, courseId, challengeId))
                .thenReturn(trackingCounts(0, 0, 0, 0));

        var summary = queries.getChallengeTrackingSummary(requesterId, roles, TestOrganizations.TEST_ORGANIZATION,
                courseId, challengeId);

        assertThat(summary.studentsWithAttempts()).isZero();
        assertThat(summary.solving()).isZero();
        assertThat(summary.pending()).isZero();
        assertThat(summary.finished()).isZero();
    }

    @Test
    @DisplayName("Latest attempts: an unknown challenge is not found")
    void latestAttemptsOfAnUnknownChallengeAreNotFound() {
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> queries.getStudentLatestAttempts(requesterId, roles,
                TestOrganizations.TEST_ORGANIZATION, courseId, challengeId, latestFilter(java.util.Set.of(), null),
                PageRequest.of(0, 20))).isInstanceOf(ChallengeNotFoundException.class);
    }

    @Test
    @DisplayName("Maps course attempts with results, practical durations and reversal")
    void mapsCourseAttemptsWithResultsAndPracticalDuration() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .studentId(UUID.randomUUID())
                .courseId(courseId)
                .challengeId(challengeId)
                .attemptNumber(2)
                .status(AttemptStatus.PENDING_MANUAL)
                .startedAt(LocalDateTime.of(2026, 10, 10, 10, 0))
                .completedAt(LocalDateTime.of(2026, 10, 10, 10, 35))
                .isLate(false)
                .build();
        AttemptResultEntity attemptResult = AttemptResultEntity.builder()
                .attemptId(attemptId)
                .score(new BigDecimal("80.00"))
                .status(AcademicResultStatus.PASSED)
                .build();
        AttemptReversalDetailResponse reversal = new AttemptReversalDetailResponse(
                UUID.randomUUID(), UUID.randomUUID(), "Review pending", UUID.randomUUID(),
                "ADMIN", Instant.now(), AttemptReversalStatus.APPLIED, null, null, null);

        when(attemptRepository.findTeacherReviewQueue(eq(TestOrganizations.TEST_ORGANIZATION), eq(courseId),
                eq(List.of(AttemptStatus.PENDING_MANUAL)), eq(CourseAttemptFilter.SCOPE_ALL), any(), any(), any()))
                .thenReturn(new PageImpl<>(List.of(attempt)));
        when(attemptResultRepository.findByAttemptIdIn(List.of(attemptId))).thenReturn(List.of(attemptResult));
        when(challengeRepository.findAllById(List.of(challengeId))).thenReturn(List.of(ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .type(ChallengeType.PRACTICAL)
                .build()));
        when(outcomeViews.reversalViews(List.of(attemptId))).thenReturn(Map.of(attemptId, reversal));

        List<CourseAttemptResponse> result = queries.getCourseAttempts(
                requesterId, roles, TestOrganizations.TEST_ORGANIZATION, courseId, List.of(AttemptStatus.PENDING_MANUAL), null, PageRequest.of(0, CourseAttemptQueries.MAX_PAGE_SIZE)).getContent();

        assertThat(result).hasSize(1);
        assertThat(result.get(0).durationMinutes()).isEqualTo(35L);
        assertThat(result.get(0).score()).isEqualByComparingTo("80.00");
        assertThat(result.get(0).effectiveScore()).isEqualByComparingTo("80.00");
        assertThat(result.get(0).verdict()).isEqualTo(AcademicResultStatus.PASSED);
        assertThat(result.get(0).attemptReversal()).isNotNull();
        assertThat(result.get(0).attemptReversal().status()).isEqualTo(AttemptReversalStatus.APPLIED);
    }
}
