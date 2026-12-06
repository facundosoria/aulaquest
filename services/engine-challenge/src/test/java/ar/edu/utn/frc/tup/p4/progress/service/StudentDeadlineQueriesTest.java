package ar.edu.utn.frc.tup.p4.progress.service;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.shared.api.progress.StudentDeadlineItemResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.StudentDeadlinesResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeProgressStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Collection;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParametersProvider;
import ar.edu.utn.frc.tup.p4.progress.ProgressParametersFixtures;
import static org.mockito.Mockito.lenient;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import ar.edu.utn.frc.tup.p4.shared.error.CourseAccessDeniedException;

@ExtendWith(MockitoExtension.class)
@DisplayName("StudentDeadlineQueries Unit Tests")
class StudentDeadlineQueriesTest {

    private static final ZoneId ZONE = ZoneId.of("America/Argentina/Buenos_Aires");

    @Mock
    private ChallengeRepository challengeRepository;

    @Mock
    private ChallengeVersionRepository challengeVersionRepository;

    @Mock
    private AttemptRepository attemptRepository;

    @Mock
    private AttemptResultRepository attemptResultRepository;

    @Mock
    private ProgressResultVisibility resultVisibility;

    @Mock
    private ProgressAccessPolicy accessPolicy;

    @Mock
    private CourseParametersProvider courseParameters;

    private Clock clock;
    private StudentDeadlineQueries queries;

    private UUID studentId;
    private UUID organizationId;
    private UUID courseId;

    @BeforeEach
    void setUp() {
        clock = Clock.fixed(Instant.parse("2026-11-01T20:00:00Z"), ZONE);
        queries = new StudentDeadlineQueries(
                challengeRepository,
                challengeVersionRepository,
                attemptRepository,
                attemptResultRepository,
                resultVisibility,
                accessPolicy,
                clock, courseParameters);

        studentId = UUID.randomUUID();
        organizationId = TestOrganizations.TEST_ORGANIZATION;
        courseId = UUID.randomUUID();
        lenient().when(courseParameters.forCourse(any(), any())).thenReturn(ProgressParametersFixtures.cohort(10));
    }

    @Test
    void unscopedAgendaKeepsTheSameChallengeSeparateForEachCohort() {
        UUID challengeId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID otherCourse = UUID.randomUUID();
        ChallengeEntity challenge = ChallengeEntity.builder().id(challengeId).organizationId(organizationId)
                .status(ChallengeStatus.PUBLISHED).currentVersion(1).build();
        ChallengeVersionEntity version = ChallengeVersionEntity.builder().id(versionId).challengeId(challengeId)
                .dueDate(LocalDateTime.of(2026, 11, 15, 12, 0)).retries(3).build();
        AttemptEntity first = AttemptEntity.builder().id(UUID.randomUUID()).challengeId(challengeId)
                .courseId(courseId).challengeVersionId(versionId).category(ChallengeCategory.NORMAL)
                .attemptNumber(1).effectiveRetries(1).status(AttemptStatus.COMPLETED).build();
        AttemptEntity second = AttemptEntity.builder().id(UUID.randomUUID()).challengeId(challengeId)
                .courseId(otherCourse).challengeVersionId(versionId).category(ChallengeCategory.NORMAL)
                .attemptNumber(1).effectiveRetries(3).status(AttemptStatus.STARTED).build();
        when(challengeRepository.findAllById(anyCollection())).thenReturn(List.of(challenge));
        when(attemptRepository.findByOrganizationIdAndStudentIdAndChallengeIdInAndDeletedAtIsNull(
                eq(organizationId), eq(studentId), anyCollection())).thenReturn(List.of(first, second));
        when(challengeVersionRepository.findCurrentVersionsOf(anyList())).thenReturn(List.of(version));
        when(challengeVersionRepository.findAllById(anyList())).thenReturn(List.of(version));
        when(resultVisibility.hiddenAttempts(anyList(), anyBoolean())).thenReturn(Set.of());
        var content = queries.getOwnDeadlines(studentId, organizationId, List.of(challengeId), null).content();
        assertThat(content).hasSize(2);
        assertThat(content).filteredOn(item -> courseId.equals(item.courseId()))
                .extracting(StudentDeadlineItemResponse::attemptsLeft).containsExactly(1);
        assertThat(content).filteredOn(item -> otherCourse.equals(item.courseId()))
                .extracting(StudentDeadlineItemResponse::attemptsLeft).containsExactly(3);
    }

    @Test
    @DisplayName("Empty or null challenge IDs return empty list")
    void emptyOrNullChallengeIdsReturnEmptyResponse() {
        StudentDeadlinesResponse responseNull = queries.getOwnDeadlines(studentId, organizationId, null, courseId);
        assertThat(responseNull.content()).isEmpty();
        assertThat(responseNull.generatedAt()).isEqualTo(Instant.now(clock));

        StudentDeadlinesResponse responseEmpty = queries.getOwnDeadlines(studentId, organizationId, List.of(), courseId);
        assertThat(responseEmpty.content()).isEmpty();
    }

    @Test
    @DisplayName("Challenge without deadline is excluded")
    void challengeWithoutDeadlineIsExcluded() {
        UUID challengeId = UUID.randomUUID();
        ChallengeEntity challenge = ChallengeEntity.builder()
                .id(challengeId)
                .organizationId(organizationId)
                .status(ChallengeStatus.PUBLISHED)
                .type(ChallengeType.PRACTICAL)
                .currentVersion(1)
                .build();

        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(UUID.randomUUID())
                .challengeId(challengeId)
                .versionNumber(1)
                .title("No Deadline Challenge")
                .dueDate(null)
                .retries(2)
                .build();

        when(challengeRepository.findAllById(anyCollection())).thenReturn(List.of(challenge));
        when(attemptRepository.findByOrganizationIdAndStudentIdAndCourseIdAndChallengeIdInAndDeletedAtIsNull(
                eq(organizationId), eq(studentId), eq(courseId), anyCollection())).thenReturn(List.of());
        when(challengeVersionRepository.findCurrentVersionsOf(anyList())).thenReturn(List.of(version));

        StudentDeadlinesResponse response = queries.getOwnDeadlines(studentId, organizationId, List.of(challengeId), courseId);

        assertThat(response.content()).isEmpty();
    }

    @Test
    @DisplayName("Challenge not started returns NOT_STARTED and full attempts left")
    void challengeNotStartedRespectsTheCohortRetryCeiling() {
        UUID challengeId = UUID.randomUUID();
        LocalDateTime due = LocalDateTime.of(2026, 11, 15, 23, 59, 0);
        Instant expectedDueAt = due.atZone(ZONE).toInstant();

        ChallengeEntity challenge = ChallengeEntity.builder()
                .id(challengeId)
                .organizationId(organizationId)
                .status(ChallengeStatus.PUBLISHED)
                .type(ChallengeType.THEORETICAL)
                .currentVersion(1)
                .build();

        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(UUID.randomUUID())
                .challengeId(challengeId)
                .versionNumber(1)
                .title("Theoretical Challenge")
                .dueDate(due)
                .retries(2)
                .build();

        when(challengeRepository.findAllById(anyCollection())).thenReturn(List.of(challenge));
        when(attemptRepository.findByOrganizationIdAndStudentIdAndCourseIdAndChallengeIdInAndDeletedAtIsNull(
                eq(organizationId), eq(studentId), eq(courseId), anyCollection())).thenReturn(List.of());
        when(challengeVersionRepository.findCurrentVersionsOf(anyList())).thenReturn(List.of(version));
        when(resultVisibility.hiddenAttempts(any(), anyBoolean())).thenReturn(Set.of());

        when(courseParameters.forCourse(courseId, organizationId)).thenReturn(ProgressParametersFixtures.cohort(1));
        StudentDeadlinesResponse response = queries.getOwnDeadlines(studentId, organizationId, List.of(challengeId), courseId);

        assertThat(response.content()).hasSize(1);
        StudentDeadlineItemResponse item = response.content().getFirst();
        assertThat(item.challengeId()).isEqualTo(challengeId);
        assertThat(item.courseId()).isEqualTo(courseId);
        assertThat(item.title()).isEqualTo("Theoretical Challenge");
        assertThat(item.contentType()).isEqualTo(ChallengeType.THEORETICAL);
        assertThat(item.dueAt()).isEqualTo(expectedDueAt);
        assertThat(item.status()).isEqualTo(ChallengeProgressStatus.NOT_STARTED);
        assertThat(item.attemptsLeft()).isEqualTo(2); // Initial attempt plus the cohort retry ceiling.
    }

    @Test
    @DisplayName("Challenge with active attempt returns IN_PROGRESS and decrements attempts left")
    void challengeWithActiveAttemptReturnsInProgress() {
        UUID challengeId = UUID.randomUUID();
        UUID pinnedVersionId = UUID.randomUUID();
        LocalDateTime due = LocalDateTime.of(2026, 11, 10, 23, 59, 0);

        ChallengeEntity challenge = ChallengeEntity.builder()
                .id(challengeId)
                .organizationId(organizationId)
                .status(ChallengeStatus.PUBLISHED)
                .type(ChallengeType.PRACTICAL)
                .currentVersion(2)
                .build();

        ChallengeVersionEntity pinnedVersion = ChallengeVersionEntity.builder()
                .id(pinnedVersionId)
                .challengeId(challengeId)
                .versionNumber(1)
                .title("Pinned Title")
                .dueDate(due)
                .retries(2)
                .build();

        AttemptEntity attempt = AttemptEntity.builder()
                .id(UUID.randomUUID())
                .studentId(studentId)
                .organizationId(organizationId)
                .courseId(courseId)
                .challengeId(challengeId)
                .challengeVersionId(pinnedVersionId)
                .category(ChallengeCategory.NORMAL)
                .attemptNumber(1)
                .effectiveRetries(2)
                .status(AttemptStatus.STARTED)
                .countsTowardBudget(true)
                .startedAt(LocalDateTime.of(2026, 11, 1, 10, 0))
                .build();

        when(challengeRepository.findAllById(anyCollection())).thenReturn(List.of(challenge));
        when(attemptRepository.findByOrganizationIdAndStudentIdAndCourseIdAndChallengeIdInAndDeletedAtIsNull(
                eq(organizationId), eq(studentId), eq(courseId), anyCollection())).thenReturn(List.of(attempt));
        when(challengeVersionRepository.findCurrentVersionsOf(anyList())).thenReturn(List.of());
        when(challengeVersionRepository.findAllById(anyCollection())).thenReturn(List.of(pinnedVersion));
        when(resultVisibility.hiddenAttempts(any(), anyBoolean())).thenReturn(Set.of());

        StudentDeadlinesResponse response = queries.getOwnDeadlines(studentId, organizationId, List.of(challengeId), courseId);

        assertThat(response.content()).hasSize(1);
        StudentDeadlineItemResponse item = response.content().getFirst();
        assertThat(item.title()).isEqualTo("Pinned Title");
        assertThat(item.status()).isEqualTo(ChallengeProgressStatus.IN_PROGRESS);
        assertThat(item.attemptsLeft()).isEqualTo(2); // 1 used out of 3
    }

    @Test
    @DisplayName("Challenge with passed verdict returns COMPLETED")
    void challengeWithPassedVerdictReturnsCompleted() {
        UUID challengeId = UUID.randomUUID();
        UUID pinnedVersionId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();
        LocalDateTime due = LocalDateTime.of(2026, 10, 25, 23, 59, 0);

        ChallengeEntity challenge = ChallengeEntity.builder()
                .id(challengeId)
                .organizationId(organizationId)
                .status(ChallengeStatus.PUBLISHED)
                .type(ChallengeType.PRACTICAL)
                .currentVersion(1)
                .build();

        ChallengeVersionEntity pinnedVersion = ChallengeVersionEntity.builder()
                .id(pinnedVersionId)
                .challengeId(challengeId)
                .versionNumber(1)
                .title("Passed Challenge")
                .dueDate(due)
                .retries(1)
                .build();

        AttemptEntity attempt = AttemptEntity.builder()
                .id(attemptId)
                .studentId(studentId)
                .organizationId(organizationId)
                .courseId(courseId)
                .challengeId(challengeId)
                .challengeVersionId(pinnedVersionId)
                .category(ChallengeCategory.NORMAL)
                .attemptNumber(1)
                .effectiveRetries(1)
                .status(AttemptStatus.COMPLETED)
                .countsTowardBudget(true)
                .startedAt(LocalDateTime.of(2026, 10, 20, 10, 0))
                .build();

        AttemptResultEntity result = AttemptResultEntity.builder()
                .attemptId(attemptId)
                .status(AcademicResultStatus.PASSED)
                .build();

        when(challengeRepository.findAllById(anyCollection())).thenReturn(List.of(challenge));
        when(attemptRepository.findByOrganizationIdAndStudentIdAndCourseIdAndChallengeIdInAndDeletedAtIsNull(
                eq(organizationId), eq(studentId), eq(courseId), anyCollection())).thenReturn(List.of(attempt));
        when(challengeVersionRepository.findCurrentVersionsOf(anyList())).thenReturn(List.of());
        when(challengeVersionRepository.findAllById(anyCollection())).thenReturn(List.of(pinnedVersion));
        when(attemptResultRepository.findByAttemptIdIn(anyCollection())).thenReturn(List.of(result));
        when(resultVisibility.hiddenAttempts(any(), anyBoolean())).thenReturn(Set.of());

        StudentDeadlinesResponse response = queries.getOwnDeadlines(studentId, organizationId, List.of(challengeId), courseId);

        assertThat(response.content()).hasSize(1);
        StudentDeadlineItemResponse item = response.content().getFirst();
        assertThat(item.status()).isEqualTo(ChallengeProgressStatus.COMPLETED);
    }

    @Test
    @DisplayName("An LLM attempt that passed completes a challenge with a due date")
    void llmOnlyPassedChallengeWithDueDateReturnsCompleted() {
        UUID challengeId = UUID.randomUUID();
        UUID pinnedVersionId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();
        LocalDateTime due = LocalDateTime.of(2026, 10, 25, 23, 59, 0);

        ChallengeEntity challenge = ChallengeEntity.builder()
                .id(challengeId)
                .organizationId(organizationId)
                .status(ChallengeStatus.PUBLISHED)
                .type(ChallengeType.PRACTICAL)
                .currentVersion(1)
                .build();

        ChallengeVersionEntity pinnedVersion = ChallengeVersionEntity.builder()
                .id(pinnedVersionId)
                .challengeId(challengeId)
                .versionNumber(1)
                .title("Passed By LLM Challenge")
                .dueDate(due)
                .retries(1)
                .build();

        AttemptEntity attempt = AttemptEntity.builder()
                .id(attemptId)
                .studentId(studentId)
                .organizationId(organizationId)
                .courseId(courseId)
                .challengeId(challengeId)
                .challengeVersionId(pinnedVersionId)
                .category(ChallengeCategory.LLM)
                .attemptNumber(null)
                .effectiveRetries(1)
                .status(AttemptStatus.COMPLETED)
                .countsTowardBudget(true)
                .startedAt(LocalDateTime.of(2026, 10, 20, 10, 0))
                .build();

        AttemptResultEntity result = AttemptResultEntity.builder()
                .attemptId(attemptId)
                .status(AcademicResultStatus.PASSED)
                .build();

        when(challengeRepository.findAllById(anyCollection())).thenReturn(List.of(challenge));
        when(attemptRepository.findByOrganizationIdAndStudentIdAndCourseIdAndChallengeIdInAndDeletedAtIsNull(
                eq(organizationId), eq(studentId), eq(courseId), anyCollection())).thenReturn(List.of(attempt));
        when(challengeVersionRepository.findCurrentVersionsOf(anyList())).thenReturn(List.of());
        when(challengeVersionRepository.findAllById(anyCollection())).thenReturn(List.of(pinnedVersion));
        when(attemptResultRepository.findByAttemptIdIn(anyCollection())).thenReturn(List.of(result));
        when(resultVisibility.hiddenAttempts(any(), anyBoolean())).thenReturn(Set.of());

        StudentDeadlinesResponse response = queries.getOwnDeadlines(studentId, organizationId, List.of(challengeId), courseId);

        assertThat(response.content()).hasSize(1);
        StudentDeadlineItemResponse item = response.content().getFirst();
        assertThat(item.status()).isEqualTo(ChallengeProgressStatus.COMPLETED);
    }

    @Test
    @DisplayName("Challenge with exhausted attempts and failed verdicts returns FAILED with 0 attempts left")
    void challengeWithExhaustedAttemptsReturnsFailed() {
        UUID challengeId = UUID.randomUUID();
        UUID pinnedVersionId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();
        LocalDateTime due = LocalDateTime.of(2026, 10, 25, 23, 59, 0);

        ChallengeEntity challenge = ChallengeEntity.builder()
                .id(challengeId)
                .organizationId(organizationId)
                .status(ChallengeStatus.PUBLISHED)
                .type(ChallengeType.THEORETICAL)
                .currentVersion(1)
                .build();

        ChallengeVersionEntity pinnedVersion = ChallengeVersionEntity.builder()
                .id(pinnedVersionId)
                .challengeId(challengeId)
                .versionNumber(1)
                .title("Failed Challenge")
                .dueDate(due)
                .retries(0)
                .build();

        AttemptEntity attempt = AttemptEntity.builder()
                .id(attemptId)
                .studentId(studentId)
                .organizationId(organizationId)
                .courseId(courseId)
                .challengeId(challengeId)
                .challengeVersionId(pinnedVersionId)
                .category(ChallengeCategory.NORMAL)
                .attemptNumber(1)
                .effectiveRetries(0)
                .status(AttemptStatus.COMPLETED)
                .countsTowardBudget(true)
                .startedAt(LocalDateTime.of(2026, 10, 20, 10, 0))
                .build();

        AttemptResultEntity result = AttemptResultEntity.builder()
                .attemptId(attemptId)
                .status(AcademicResultStatus.FAILED)
                .build();

        when(challengeRepository.findAllById(anyCollection())).thenReturn(List.of(challenge));
        when(attemptRepository.findByOrganizationIdAndStudentIdAndCourseIdAndChallengeIdInAndDeletedAtIsNull(
                eq(organizationId), eq(studentId), eq(courseId), anyCollection())).thenReturn(List.of(attempt));
        when(challengeVersionRepository.findCurrentVersionsOf(anyList())).thenReturn(List.of());
        when(challengeVersionRepository.findAllById(anyCollection())).thenReturn(List.of(pinnedVersion));
        when(attemptResultRepository.findByAttemptIdIn(anyCollection())).thenReturn(List.of(result));
        when(resultVisibility.hiddenAttempts(any(), anyBoolean())).thenReturn(Set.of());

        StudentDeadlinesResponse response = queries.getOwnDeadlines(studentId, organizationId, List.of(challengeId), courseId);

        assertThat(response.content()).hasSize(1);
        StudentDeadlineItemResponse item = response.content().getFirst();
        assertThat(item.status()).isEqualTo(ChallengeProgressStatus.FAILED);
        assertThat(item.attemptsLeft()).isEqualTo(0);
    }

    @Test
    @DisplayName("Pending manual attempts keep status as IN_PROGRESS")
    void pendingManualAttemptsKeepStatusAsInProgress() {
        UUID challengeId = UUID.randomUUID();
        UUID pinnedVersionId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();
        LocalDateTime due = LocalDateTime.of(2026, 11, 20, 23, 59, 0);

        ChallengeEntity challenge = ChallengeEntity.builder()
                .id(challengeId)
                .organizationId(organizationId)
                .status(ChallengeStatus.PUBLISHED)
                .type(ChallengeType.PRACTICAL)
                .currentVersion(1)
                .build();

        ChallengeVersionEntity pinnedVersion = ChallengeVersionEntity.builder()
                .id(pinnedVersionId)
                .challengeId(challengeId)
                .versionNumber(1)
                .title("Pending Manual Challenge")
                .dueDate(due)
                .retries(1)
                .build();

        AttemptEntity attempt = AttemptEntity.builder()
                .id(attemptId)
                .studentId(studentId)
                .organizationId(organizationId)
                .courseId(courseId)
                .challengeId(challengeId)
                .challengeVersionId(pinnedVersionId)
                .category(ChallengeCategory.NORMAL)
                .attemptNumber(1)
                .effectiveRetries(1)
                .status(AttemptStatus.PENDING_MANUAL)
                .countsTowardBudget(true)
                .startedAt(LocalDateTime.of(2026, 11, 1, 10, 0))
                .build();

        when(challengeRepository.findAllById(anyCollection())).thenReturn(List.of(challenge));
        when(attemptRepository.findByOrganizationIdAndStudentIdAndCourseIdAndChallengeIdInAndDeletedAtIsNull(
                eq(organizationId), eq(studentId), eq(courseId), anyCollection())).thenReturn(List.of(attempt));
        when(challengeVersionRepository.findCurrentVersionsOf(anyList())).thenReturn(List.of());
        when(challengeVersionRepository.findAllById(anyCollection())).thenReturn(List.of(pinnedVersion));
        when(resultVisibility.hiddenAttempts(any(), anyBoolean())).thenReturn(Set.of(attemptId));

        StudentDeadlinesResponse response = queries.getOwnDeadlines(studentId, organizationId, List.of(challengeId), courseId);

        assertThat(response.content()).hasSize(1);
        StudentDeadlineItemResponse item = response.content().getFirst();
        assertThat(item.status()).isEqualTo(ChallengeProgressStatus.IN_PROGRESS);
    }

    @Test
    @DisplayName("Archived challenges are visible only when the student holds historical attempts")
    void archivedChallengesVisibilityRule() {
        UUID archivedWithAttempts = UUID.randomUUID();
        UUID archivedWithoutAttempts = UUID.randomUUID();
        LocalDateTime due = LocalDateTime.of(2026, 11, 1, 12, 0);

        ChallengeEntity ch1 = ChallengeEntity.builder()
                .id(archivedWithAttempts)
                .organizationId(organizationId)
                .status(ChallengeStatus.ARCHIVED)
                .type(ChallengeType.THEORETICAL)
                .currentVersion(1)
                .build();

        ChallengeEntity ch2 = ChallengeEntity.builder()
                .id(archivedWithoutAttempts)
                .organizationId(organizationId)
                .status(ChallengeStatus.ARCHIVED)
                .type(ChallengeType.PRACTICAL)
                .currentVersion(1)
                .build();

        ChallengeVersionEntity v1 = ChallengeVersionEntity.builder()
                .id(UUID.randomUUID())
                .challengeId(archivedWithAttempts)
                .title("Archived With Attempts")
                .dueDate(due)
                .retries(1)
                .build();

        ChallengeVersionEntity v2 = ChallengeVersionEntity.builder()
                .id(UUID.randomUUID())
                .challengeId(archivedWithoutAttempts)
                .title("Archived Without Attempts")
                .dueDate(due)
                .retries(1)
                .build();

        AttemptEntity attempt = AttemptEntity.builder()
                .id(UUID.randomUUID())
                .studentId(studentId)
                .organizationId(organizationId)
                .courseId(courseId)
                .challengeId(archivedWithAttempts)
                .category(ChallengeCategory.NORMAL)
                .effectiveRetries(1)
                .attemptNumber(1)
                .status(AttemptStatus.COMPLETED)
                .countsTowardBudget(true)
                .build();

        when(challengeRepository.findAllById(anyCollection())).thenReturn(List.of(ch1, ch2));
        when(attemptRepository.findByOrganizationIdAndStudentIdAndCourseIdAndChallengeIdInAndDeletedAtIsNull(
                eq(organizationId), eq(studentId), eq(courseId), anyCollection())).thenReturn(List.of(attempt));
        when(challengeVersionRepository.findCurrentVersionsOf(anyList())).thenReturn(List.of(v1, v2));

        StudentDeadlinesResponse response = queries.getOwnDeadlines(
                studentId, organizationId, List.of(archivedWithAttempts, archivedWithoutAttempts), courseId);

        assertThat(response.content()).hasSize(1);
        assertThat(response.content().getFirst().challengeId()).isEqualTo(archivedWithAttempts);
    }

    @Test
    @DisplayName("Results are sorted by due_at ascending and title")
    void resultsAreSortedByDueAtAscending() {
        UUID chEarly = UUID.randomUUID();
        UUID chLate = UUID.randomUUID();

        LocalDateTime dueEarly = LocalDateTime.of(2026, 11, 5, 12, 0);
        LocalDateTime dueLate = LocalDateTime.of(2026, 11, 20, 12, 0);

        ChallengeEntity c1 = ChallengeEntity.builder()
                .id(chLate)
                .organizationId(organizationId)
                .status(ChallengeStatus.PUBLISHED)
                .type(ChallengeType.THEORETICAL)
                .currentVersion(1)
                .build();

        ChallengeEntity c2 = ChallengeEntity.builder()
                .id(chEarly)
                .organizationId(organizationId)
                .status(ChallengeStatus.PUBLISHED)
                .type(ChallengeType.PRACTICAL)
                .currentVersion(1)
                .build();

        ChallengeVersionEntity v1 = ChallengeVersionEntity.builder()
                .id(UUID.randomUUID())
                .challengeId(chLate)
                .title("Late Challenge")
                .dueDate(dueLate)
                .retries(1)
                .build();

        ChallengeVersionEntity v2 = ChallengeVersionEntity.builder()
                .id(UUID.randomUUID())
                .challengeId(chEarly)
                .title("Early Challenge")
                .dueDate(dueEarly)
                .retries(1)
                .build();

        when(challengeRepository.findAllById(anyCollection())).thenReturn(List.of(c1, c2));
        when(attemptRepository.findByOrganizationIdAndStudentIdAndCourseIdAndChallengeIdInAndDeletedAtIsNull(
                eq(organizationId), eq(studentId), eq(courseId), anyCollection())).thenReturn(List.of());
        when(challengeVersionRepository.findCurrentVersionsOf(anyList())).thenReturn(List.of(v1, v2));

        StudentDeadlinesResponse response = queries.getOwnDeadlines(
                studentId, organizationId, List.of(chLate, chEarly), courseId);

        assertThat(response.content()).hasSize(2);
        assertThat(response.content().get(0).challengeId()).isEqualTo(chEarly);
        assertThat(response.content().get(1).challengeId()).isEqualTo(chLate);
    }

    @Test
    @DisplayName("Course check failure throws CourseAccessDeniedException")
    void courseCheckDeniedThrowsException() {
        UUID requestedCourse = UUID.randomUUID();
        doThrow(new CourseAccessDeniedException("Student is not enrolled in the requested course"))
                .when(accessPolicy).resolveStudent(eq(studentId), any(), eq(organizationId), eq(requestedCourse), eq(null));

        assertThrows(CourseAccessDeniedException.class, () -> queries.getOwnDeadlines(
                studentId, List.of("ROLE_STUDENT"), organizationId, List.of(UUID.randomUUID()), requestedCourse));
    }

    @Test
    @DisplayName("Pinned version due date is preferred over current version due date")
    void pinnedVersionDueDateUsedOverCurrentVersionDueDate() {
        UUID challengeId = UUID.randomUUID();
        UUID pinnedVersionId = UUID.randomUUID();
        UUID currentVersionId = UUID.randomUUID();

        LocalDateTime pinnedDue = LocalDateTime.of(2026, 11, 10, 23, 59);
        LocalDateTime currentDue = LocalDateTime.of(2026, 11, 20, 23, 59);

        ChallengeEntity challenge = ChallengeEntity.builder()
                .id(challengeId)
                .organizationId(organizationId)
                .status(ChallengeStatus.PUBLISHED)
                .type(ChallengeType.THEORETICAL)
                .currentVersion(2)
                .build();

        ChallengeVersionEntity currentVersion = ChallengeVersionEntity.builder()
                .id(currentVersionId)
                .challengeId(challengeId)
                .versionNumber(2)
                .title("Current Version")
                .dueDate(currentDue)
                .retries(1)
                .build();

        ChallengeVersionEntity pinnedVersion = ChallengeVersionEntity.builder()
                .id(pinnedVersionId)
                .challengeId(challengeId)
                .versionNumber(1)
                .title("Pinned Version")
                .dueDate(pinnedDue)
                .retries(1)
                .build();

        AttemptEntity attempt = AttemptEntity.builder()
                .id(UUID.randomUUID())
                .organizationId(organizationId)
                .studentId(studentId)
                .challengeId(challengeId)
                .challengeVersionId(pinnedVersionId)
                .attemptNumber(1)
                .status(AttemptStatus.STARTED)
                .category(ChallengeCategory.NORMAL)
                .effectiveRetries(1)
                .courseId(courseId)
                .startedAt(LocalDateTime.now().minusHours(1))
                .build();

        when(challengeRepository.findAllById(anyCollection())).thenReturn(List.of(challenge));
        when(attemptRepository.findByOrganizationIdAndStudentIdAndCourseIdAndChallengeIdInAndDeletedAtIsNull(
                eq(organizationId), eq(studentId), eq(courseId), anyCollection())).thenReturn(List.of(attempt));
        when(challengeVersionRepository.findCurrentVersionsOf(anyList())).thenReturn(List.of(currentVersion));
        when(challengeVersionRepository.findAllById(anyList())).thenReturn(List.of(pinnedVersion));
        when(resultVisibility.hiddenAttempts(anyList(), anyBoolean())).thenReturn(Set.of());

        StudentDeadlinesResponse response = queries.getOwnDeadlines(
                studentId, organizationId, List.of(challengeId), courseId);

        assertThat(response.content()).hasSize(1);
        StudentDeadlineItemResponse item = response.content().get(0);
        assertThat(item.title()).isEqualTo("Pinned Version");
        assertThat(item.dueAt()).isEqualTo(pinnedDue.atZone(ZONE).toInstant());
    }

    @Test
    @DisplayName("Challenge of another organization is excluded from response")
    void challengeOfAnotherOrganizationExcludedFromResponse() {
        UUID foreignChallengeId = UUID.randomUUID();
        ChallengeEntity foreignChallenge = ChallengeEntity.builder()
                .id(foreignChallengeId)
                .organizationId(UUID.randomUUID())
                .status(ChallengeStatus.PUBLISHED)
                .type(ChallengeType.THEORETICAL)
                .currentVersion(1)
                .build();

        when(challengeRepository.findAllById(anyCollection())).thenReturn(List.of(foreignChallenge));

        StudentDeadlinesResponse response = queries.getOwnDeadlines(
                studentId, organizationId, List.of(foreignChallengeId), null);

        assertThat(response.content()).isEmpty();
    }

    @Test
    @DisplayName("Unstarted challenge resolves null course when no course requested")
    void unstartedChallengeResolvesNullCourseWhenNoCourseRequested() {
        UUID challengeId = UUID.randomUUID();
        ChallengeEntity challenge = ChallengeEntity.builder()
                .id(challengeId)
                .organizationId(organizationId)
                .status(ChallengeStatus.PUBLISHED)
                .type(ChallengeType.THEORETICAL)
                .currentVersion(1)
                .build();

        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(UUID.randomUUID())
                .challengeId(challengeId)
                .title("No Attempts Challenge")
                .dueDate(LocalDateTime.of(2026, 11, 15, 12, 0))
                .retries(2)
                .build();

        when(challengeRepository.findAllById(anyCollection())).thenReturn(List.of(challenge));
        when(attemptRepository.findByOrganizationIdAndStudentIdAndChallengeIdInAndDeletedAtIsNull(
                eq(organizationId), eq(studentId), anyCollection())).thenReturn(List.of());
        when(challengeVersionRepository.findCurrentVersionsOf(anyList())).thenReturn(List.of(version));
        when(resultVisibility.hiddenAttempts(anyList(), anyBoolean())).thenReturn(Set.of());

        StudentDeadlinesResponse response = queries.getOwnDeadlines(
                studentId, organizationId, List.of(challengeId), null);

        assertThat(response.content()).hasSize(1);
        assertThat(response.content().get(0).courseId()).isNull();
        assertThat(response.content().get(0).attemptsLeft()).isZero();
    }

    @Test
    @DisplayName("Tie-breaking uses case-insensitive title then challenge id")
    void tieBreakingByCaseInsensitiveTitleThenChallengeId() {
        UUID ch1 = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID ch2 = UUID.fromString("00000000-0000-0000-0000-000000000002");
        UUID ch3 = UUID.fromString("00000000-0000-0000-0000-000000000003");
        LocalDateTime sameDue = LocalDateTime.of(2026, 11, 15, 12, 0);

        ChallengeEntity c1 = ChallengeEntity.builder().id(ch1).organizationId(organizationId).status(ChallengeStatus.PUBLISHED).type(ChallengeType.THEORETICAL).currentVersion(1).build();
        ChallengeEntity c2 = ChallengeEntity.builder().id(ch2).organizationId(organizationId).status(ChallengeStatus.PUBLISHED).type(ChallengeType.THEORETICAL).currentVersion(1).build();
        ChallengeEntity c3 = ChallengeEntity.builder().id(ch3).organizationId(organizationId).status(ChallengeStatus.PUBLISHED).type(ChallengeType.THEORETICAL).currentVersion(1).build();

        ChallengeVersionEntity v1 = ChallengeVersionEntity.builder().id(UUID.randomUUID()).challengeId(ch1).title("beta").dueDate(sameDue).build();
        ChallengeVersionEntity v2 = ChallengeVersionEntity.builder().id(UUID.randomUUID()).challengeId(ch2).title("Alpha").dueDate(sameDue).build();
        ChallengeVersionEntity v3 = ChallengeVersionEntity.builder().id(UUID.randomUUID()).challengeId(ch3).title("alpha").dueDate(sameDue).build();

        when(challengeRepository.findAllById(anyCollection())).thenReturn(List.of(c1, c2, c3));
        when(attemptRepository.findByOrganizationIdAndStudentIdAndChallengeIdInAndDeletedAtIsNull(any(), any(), any())).thenReturn(List.of());
        when(challengeVersionRepository.findCurrentVersionsOf(anyList())).thenReturn(List.of(v1, v2, v3));

        StudentDeadlinesResponse response = queries.getOwnDeadlines(studentId, organizationId, List.of(ch1, ch2, ch3), null);

        assertThat(response.content()).extracting(StudentDeadlineItemResponse::challengeId)
                .containsExactly(ch2, ch3, ch1);
    }

    @Test
    @DisplayName("Published challenge with archivedAt is excluded and archived with attempts is included")
    void publishedWithArchivedAtExcludedAndArchivedWithAttemptsIncluded() {
        UUID publishedArchivedId = UUID.randomUUID();
        UUID archivedWithAttemptsId = UUID.randomUUID();
        LocalDateTime due = LocalDateTime.of(2026, 11, 15, 12, 0);

        ChallengeEntity c1 = ChallengeEntity.builder()
                .id(publishedArchivedId)
                .organizationId(organizationId)
                .status(ChallengeStatus.PUBLISHED)
                .archivedAt(LocalDateTime.now())
                .type(ChallengeType.THEORETICAL)
                .currentVersion(1)
                .build();

        ChallengeEntity c2 = ChallengeEntity.builder()
                .id(archivedWithAttemptsId)
                .organizationId(organizationId)
                .status(ChallengeStatus.ARCHIVED)
                .type(ChallengeType.THEORETICAL)
                .currentVersion(1)
                .build();

        ChallengeVersionEntity v2 = ChallengeVersionEntity.builder()
                .id(UUID.randomUUID())
                .challengeId(archivedWithAttemptsId)
                .title("Archived Challenge")
                .dueDate(due)
                .retries(1)
                .build();

        AttemptEntity attempt = AttemptEntity.builder()
                .id(UUID.randomUUID())
                .organizationId(organizationId)
                .studentId(studentId)
                .challengeId(archivedWithAttemptsId)
                .attemptNumber(1)
                .status(AttemptStatus.STARTED)
                .startedAt(LocalDateTime.now())
                .category(ChallengeCategory.NORMAL)
                .effectiveRetries(1)
                .build();

        when(challengeRepository.findAllById(anyCollection())).thenReturn(List.of(c1, c2));
        when(attemptRepository.findByOrganizationIdAndStudentIdAndChallengeIdInAndDeletedAtIsNull(any(), any(), any()))
                .thenReturn(List.of(attempt));
        when(challengeVersionRepository.findCurrentVersionsOf(anyList())).thenReturn(List.of(v2));

        StudentDeadlinesResponse response = queries.getOwnDeadlines(
                studentId, organizationId, List.of(publishedArchivedId, archivedWithAttemptsId), null);

        assertThat(response.content()).hasSize(1);
        assertThat(response.content().get(0).challengeId()).isEqualTo(archivedWithAttemptsId);
    }
}
