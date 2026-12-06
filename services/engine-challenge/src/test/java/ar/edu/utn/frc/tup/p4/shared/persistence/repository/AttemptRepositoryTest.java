package ar.edu.utn.frc.tup.p4.shared.persistence.repository;

import static org.assertj.core.api.Assertions.assertThat;
import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.challenges.ChallengeWebFixture;
import ar.edu.utn.frc.tup.p4.progress.model.CourseAttemptFilter;

import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository.CourseChallengeFlag;
import org.springframework.data.domain.Sort;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.boot.test.context.SpringBootTest;

/** Integration tests for AttemptRepository query methods. */
@SpringBootTest(classes = ChallengeWebFixture.class,
        properties = "spring.datasource.url=jdbc:h2:mem:attempt-read-audit;DB_CLOSE_ON_EXIT=FALSE")
class AttemptRepositoryTest {

    private static final UUID STUDENT_ID = UUID.randomUUID();
    private static final UUID OTHER_STUDENT_ID = UUID.randomUUID();
    private static final UUID CHALLENGE_ID = UUID.randomUUID();
    private static final UUID OTHER_CHALLENGE_ID = UUID.randomUUID();
    private static final UUID COURSE_A = UUID.randomUUID();
    private static final UUID COURSE_B = UUID.randomUUID();
    private static final UUID VERSION_ID = UUID.randomUUID();

    @Autowired
    private AttemptRepository attemptRepository;
    @Autowired
    private ChallengeRepository challengeRepository;
    @Autowired
    private ChallengeVersionRepository versions;
    @Autowired
    private AttemptResultRepository results;

    @BeforeEach
    void setUp() {
        attemptRepository.deleteAll();
    }

    @Test
    void teacherQueriesApplyTheScopeAndRowLimitInTheDatabase() {
        UUID course = UUID.randomUUID();
        UUID challenge = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now();
        AttemptEntity first = courseAttempt(UUID.randomUUID(), STUDENT_ID, course, AttemptStatus.COMPLETED, now, false);
        first.setChallengeId(challenge);
        AttemptEntity second = courseAttempt(UUID.randomUUID(), OTHER_STUDENT_ID, course, AttemptStatus.COMPLETED, now, false);
        second.setChallengeId(challenge);
        attemptRepository.saveAllAndFlush(List.of(first, second));
        assertThat(attemptRepository.findTeacherReviewAttempts(TestOrganizations.TEST_ORGANIZATION,
                course, challenge, List.of(AttemptStatus.COMPLETED), false, List.of(new UUID(0L, 0L)),
                PageRequest.of(0, 1))).hasSize(1);
        assertThat(attemptRepository.findGradeAttempts(TestOrganizations.TEST_ORGANIZATION,
                course, List.of(STUDENT_ID), List.of(UUID.randomUUID()), true, PageRequest.of(0, 1))).isEmpty();
        assertThat(attemptRepository.findGradeStudents(TestOrganizations.TEST_ORGANIZATION,
                course, PageRequest.of(0, 1))).hasSize(1);
        assertThat(attemptRepository.findGradeChallengeFlags(TestOrganizations.TEST_ORGANIZATION,
                course, List.of(challenge), true, PageRequest.of(0, 1)))
                .extracting(AttemptRepository.CourseChallengeFlag::getChallengeId).containsExactly(challenge);
    }

    @Test
    void challengeAttemptsFilterByStudentIds() {
        UUID course = UUID.randomUUID();
        UUID challenge = UUID.randomUUID();
        UUID otherChallenge = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now();
        AttemptEntity mine = courseAttempt(UUID.randomUUID(), STUDENT_ID, course, AttemptStatus.COMPLETED, now, false);
        mine.setChallengeId(challenge);
        AttemptEntity theirs = courseAttempt(UUID.randomUUID(), OTHER_STUDENT_ID, course, AttemptStatus.COMPLETED, now, false);
        theirs.setChallengeId(challenge);
        AttemptEntity elsewhere = courseAttempt(UUID.randomUUID(), STUDENT_ID, course, AttemptStatus.COMPLETED, now, false);
        elsewhere.setChallengeId(otherChallenge);
        attemptRepository.saveAllAndFlush(List.of(mine, theirs, elsewhere));

        assertThat(attemptRepository.findTeacherReviewAttempts(TestOrganizations.TEST_ORGANIZATION,
                course, challenge, List.of(AttemptStatus.COMPLETED), true,
                List.of(STUDENT_ID, UUID.randomUUID()), PageRequest.of(0, 10)).getContent())
                .extracting(AttemptEntity::getId).containsExactly(mine.getId());
    }

    private AttemptEntity queueAttempt(UUID course, UUID student, UUID challenge, LocalDateTime startedAt,
            LocalDateTime submittedAt) {
        return attemptRepository.saveAndFlush(AttemptEntity.builder()
                .organizationId(TestOrganizations.TEST_ORGANIZATION).id(UUID.randomUUID())
                .studentId(student).challengeId(challenge).challengeVersionId(VERSION_ID).courseId(course)
                .category(ChallengeCategory.NORMAL).attemptNumber(1).status(AttemptStatus.PENDING_MANUAL)
                .startedAt(startedAt).submittedAt(submittedAt).build());
    }

    private List<UUID> queue(UUID course, List<UUID> challenges, List<UUID> students, boolean matchAny, Sort sort) {
        UUID none = new UUID(0L, 0L);
        CourseAttemptFilter filter = new CourseAttemptFilter(new java.util.HashSet<>(challenges),
                new java.util.HashSet<>(students), matchAny);
        return attemptRepository.findTeacherReviewQueue(TestOrganizations.TEST_ORGANIZATION, course,
                List.of(AttemptStatus.PENDING_MANUAL), filter.scope(),
                challenges.isEmpty() ? List.of(none) : challenges, students.isEmpty() ? List.of(none) : students,
                PageRequest.of(0, 50, sort)).stream().map(AttemptEntity::getId).toList();
    }

    @Test
    void queueFiltersByChallengeIds() {
        UUID course = UUID.randomUUID();
        UUID wanted = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.of(2026, 11, 4, 10, 0);
        AttemptEntity hit = queueAttempt(course, UUID.randomUUID(), wanted, now, now);
        queueAttempt(course, UUID.randomUUID(), UUID.randomUUID(), now, now);

        assertThat(queue(course, List.of(wanted), List.of(), false, Sort.by("id"))).containsExactly(hit.getId());
    }

    @Test
    void queueFiltersByStudentIds() {
        UUID course = UUID.randomUUID();
        UUID wanted = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.of(2026, 11, 4, 10, 0);
        AttemptEntity hit = queueAttempt(course, wanted, UUID.randomUUID(), now, now);
        queueAttempt(course, UUID.randomUUID(), UUID.randomUUID(), now, now);

        assertThat(queue(course, List.of(), List.of(wanted), false, Sort.by("id"))).containsExactly(hit.getId());
    }

    @Test
    void queueMatchAnyIsAnOr() {
        UUID course = UUID.randomUUID();
        UUID student = UUID.randomUUID();
        UUID challenge = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.of(2026, 11, 4, 10, 0);
        AttemptEntity both = queueAttempt(course, student, challenge, now, now);
        AttemptEntity onlyStudent = queueAttempt(course, student, UUID.randomUUID(), now, now);
        AttemptEntity onlyChallenge = queueAttempt(course, UUID.randomUUID(), challenge, now, now);
        queueAttempt(course, UUID.randomUUID(), UUID.randomUUID(), now, now);

        assertThat(queue(course, List.of(challenge), List.of(student), false, Sort.by("id")))
                .containsExactly(both.getId());
        assertThat(queue(course, List.of(challenge), List.of(student), true, Sort.by("id")))
                .containsExactlyInAnyOrder(both.getId(), onlyStudent.getId(), onlyChallenge.getId());
    }

    @Test
    void matchAnyWithOnlyStudentIdsFiltersByStudents() {
        UUID course = UUID.randomUUID();
        UUID student = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.of(2026, 11, 4, 10, 0);
        AttemptEntity hit = queueAttempt(course, student, UUID.randomUUID(), now, now);
        queueAttempt(course, UUID.randomUUID(), UUID.randomUUID(), now, now);

        assertThat(queue(course, List.of(), List.of(student), true, Sort.by("id"))).containsExactly(hit.getId());
    }

    @Test
    void matchAnyWithNoListsReturnsTheWholeQueue() {
        UUID course = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.of(2026, 11, 4, 10, 0);
        queueAttempt(course, UUID.randomUUID(), UUID.randomUUID(), now, now);
        queueAttempt(course, UUID.randomUUID(), UUID.randomUUID(), now, now);

        assertThat(queue(course, List.of(), List.of(), true, Sort.by("id"))).hasSize(2);
    }

    @Test
    void queueOrdersBySubmittedAtDescNullsLast() {
        UUID course = UUID.randomUUID();
        LocalDateTime base = LocalDateTime.of(2026, 11, 4, 10, 0);
        AttemptEntity older = queueAttempt(course, UUID.randomUUID(), UUID.randomUUID(), base, base.plusHours(1));
        AttemptEntity newer = queueAttempt(course, UUID.randomUUID(), UUID.randomUUID(), base, base.plusHours(3));
        AttemptEntity unsubmitted = queueAttempt(course, UUID.randomUUID(), UUID.randomUUID(), base, null);

        assertThat(queue(course, List.of(), List.of(), false,
                Sort.by(Sort.Order.desc("submittedAt").nullsLast(), Sort.Order.desc("id"))))
                .containsExactly(newer.getId(), older.getId(), unsubmitted.getId());
        assertThat(queue(course, List.of(), List.of(), false,
                Sort.by(Sort.Order.asc("submittedAt").nullsLast(), Sort.Order.asc("id"))))
                .containsExactly(older.getId(), newer.getId(), unsubmitted.getId());
    }

    @Test
    void ignoresIdsOutsideTheCourse() {
        UUID course = UUID.randomUUID();
        UUID otherCourse = UUID.randomUUID();
        UUID student = UUID.randomUUID();
        UUID challenge = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.of(2026, 11, 4, 10, 0);
        queueAttempt(otherCourse, student, challenge, now, now);

        assertThat(queue(course, List.of(challenge), List.of(student), true, Sort.by("id"))).isEmpty();
        assertThat(queue(course, List.of(challenge), List.of(), false, Sort.by("id"))).isEmpty();
    }

    private static final List<String> ALL_STATUS_NAMES = java.util.Arrays.stream(AttemptStatus.values())
            .map(AttemptStatus::name).toList();

    private AttemptEntity trackingAttempt(UUID id, UUID course, UUID challenge, UUID student, Integer number,
            AttemptStatus status, LocalDateTime startedAt, LocalDateTime submittedAt, LocalDateTime completedAt) {
        return attemptRepository.saveAndFlush(AttemptEntity.builder()
                .organizationId(TestOrganizations.TEST_ORGANIZATION).id(id)
                .studentId(student).challengeId(challenge).challengeVersionId(VERSION_ID).courseId(course)
                .category(number == null ? ChallengeCategory.RECOVERY : ChallengeCategory.NORMAL)
                .attemptNumber(number).status(status)
                .startedAt(startedAt).submittedAt(submittedAt).completedAt(completedAt).build());
    }

    @Test
    void studentLatestAttemptsAreScopedToOrgCourseChallengeAndIgnoreForeignStudentIds() {
        UUID course = UUID.randomUUID();
        UUID challenge = UUID.randomUUID();
        UUID student = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.of(2026, 11, 4, 10, 0);
        AttemptEntity own = queueAttempt(course, student, challenge, now, now);
        queueAttempt(UUID.randomUUID(), student, challenge, now, now);
        queueAttempt(course, student, UUID.randomUUID(), now, now);

        assertThat(attemptRepository.findStudentLatestAttempts(TestOrganizations.TEST_ORGANIZATION, course,
                challenge, ALL_STATUS_NAMES, "started_at_desc", PageRequest.of(0, 10)).getContent())
                .extracting(AttemptRepository.StudentLatestAttemptRow::getAttemptId)
                .containsExactly(own.getId());
        assertThat(attemptRepository.findStudentLatestAttemptsForStudents(TestOrganizations.TEST_ORGANIZATION, course,
                challenge, List.of(UUID.randomUUID()), ALL_STATUS_NAMES, "started_at_desc", PageRequest.of(0, 10)))
                .isEmpty();
        assertThat(attemptRepository.findStudentLatestAttempts(TestOrganizations.OTHER, course,
                challenge, ALL_STATUS_NAMES, "started_at_desc", PageRequest.of(0, 10))).isEmpty();
    }

    @Test
    void softDeletedAttemptsDoNotCountInLatestAttemptsOrTrackingSummary() {
        UUID course = UUID.randomUUID();
        UUID challenge = UUID.randomUUID();
        UUID student = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.of(2026, 11, 4, 10, 0);
        AttemptEntity alive = trackingAttempt(UUID.randomUUID(), course, challenge, student, 1,
                AttemptStatus.COMPLETED, now, now, now);
        AttemptEntity deleted = trackingAttempt(UUID.randomUUID(), course, challenge, student, 2,
                AttemptStatus.STARTED, now.plusHours(1), null, null);
        deleted.setDeletedAt(now.plusHours(2));
        attemptRepository.saveAndFlush(deleted);

        var page = attemptRepository.findStudentLatestAttempts(TestOrganizations.TEST_ORGANIZATION, course,
                challenge, ALL_STATUS_NAMES, "started_at_desc", PageRequest.of(0, 10));
        var summary = attemptRepository.summarizeChallengeTracking(TestOrganizations.TEST_ORGANIZATION, course,
                challenge);

        assertThat(page.getContent()).singleElement().satisfies(row -> {
            assertThat(row.getAttemptId()).isEqualTo(alive.getId());
            assertThat(row.getAttemptCount()).isEqualTo(1);
        });
        assertThat(summary.getStudentsWithAttempts()).isEqualTo(1);
        assertThat(summary.getFinished()).isEqualTo(1);
        assertThat(summary.getSolving()).isZero();
    }

    @Test
    void latestAttemptSelectionFollowsNumberPreparingTimestampAndIdRules() {
        UUID course = UUID.randomUUID();
        UUID challenge = UUID.randomUUID();
        LocalDateTime base = LocalDateTime.of(2026, 11, 4, 10, 0);

        // 1. Higher attempt number wins even with an earlier startedAt.
        UUID sNumber = UUID.randomUUID();
        trackingAttempt(UUID.fromString("00000000-0000-0000-0000-000000000009"), course, challenge, sNumber, 1,
                AttemptStatus.STARTED, base.plusHours(5), null, null);
        AttemptEntity higherNum = trackingAttempt(UUID.fromString("00000000-0000-0000-0000-000000000001"), course,
                challenge, sNumber, 2, AttemptStatus.COMPLETED, base, null, base.plusHours(1));

        // 2. Preparing (PROVISIONING with null startedAt) beats unnumbered finished attempt.
        UUID sPreparing = UUID.randomUUID();
        trackingAttempt(UUID.fromString("00000000-0000-0000-0000-000000000019"), course, challenge, sPreparing, null,
                AttemptStatus.COMPLETED, base.plusHours(2), null, base.plusHours(3));
        AttemptEntity preparing = trackingAttempt(UUID.fromString("00000000-0000-0000-0000-000000000011"), course,
                challenge, sPreparing, 1, AttemptStatus.PROVISIONING, null, null, null);

        // 3. PROVISIONING that already started is NOT preparing.
        UUID sStartedProv = UUID.randomUUID();
        trackingAttempt(UUID.fromString("00000000-0000-0000-0000-000000000021"), course, challenge, sStartedProv, null,
                AttemptStatus.PROVISIONING, base, null, null);
        AttemptEntity laterCompleted = trackingAttempt(UUID.fromString("00000000-0000-0000-0000-000000000022"), course,
                challenge, sStartedProv, null, AttemptStatus.COMPLETED, base.plusHours(1), null, null);

        // 4. Unnumbered RECOVERY attempt with newer timestamp beats older NORMAL attempt.
        UUID sRecovery = UUID.randomUUID();
        trackingAttempt(UUID.randomUUID(), course, challenge, sRecovery, 1,
                AttemptStatus.FAILED, base, null, base.plusMinutes(30));
        AttemptEntity recovery = trackingAttempt(UUID.randomUUID(), course, challenge, sRecovery, null,
                AttemptStatus.STARTED, base.plusHours(2), null, null);

        // 5. Latest timestamp fallback (started -> submitted -> completed, nulls oldest).
        UUID sTimes = UUID.randomUUID();
        trackingAttempt(UUID.randomUUID(), course, challenge, sTimes, null, AttemptStatus.FAILED, null, null, null);
        trackingAttempt(UUID.randomUUID(), course, challenge, sTimes, null, AttemptStatus.FAILED, null, null,
                base.plusHours(2));
        AttemptEntity onlySubmitted = trackingAttempt(UUID.randomUUID(), course, challenge, sTimes, null,
                AttemptStatus.SUBMITTED, null, base.plusHours(4), null);

        // 6. Full tie broken by largest canonical UUID string (unsigned/signed boundary).
        UUID sTie = UUID.randomUUID();
        trackingAttempt(UUID.fromString("7fffffff-ffff-ffff-ffff-ffffffffffff"), course, challenge, sTie, 1,
                AttemptStatus.COMPLETED, base, null, null);
        AttemptEntity highestId = trackingAttempt(UUID.fromString("80000000-0000-0000-0000-000000000000"), course,
                challenge, sTie, 1, AttemptStatus.COMPLETED, base, null, null);

        var rowsByStudent = attemptRepository.findStudentLatestAttempts(TestOrganizations.TEST_ORGANIZATION, course,
                challenge, ALL_STATUS_NAMES, "started_at_desc", PageRequest.of(0, 20)).getContent().stream()
                .collect(java.util.stream.Collectors.toMap(
                        AttemptRepository.StudentLatestAttemptRow::getStudentId, row -> row));

        assertThat(rowsByStudent.get(sNumber).getAttemptId()).isEqualTo(higherNum.getId());
        assertThat(rowsByStudent.get(sNumber).getAttemptCount()).isEqualTo(2);
        assertThat(rowsByStudent.get(sPreparing).getAttemptId()).isEqualTo(preparing.getId());
        assertThat(rowsByStudent.get(sStartedProv).getAttemptId()).isEqualTo(laterCompleted.getId());
        assertThat(rowsByStudent.get(sRecovery).getAttemptId()).isEqualTo(recovery.getId());
        assertThat(rowsByStudent.get(sTimes).getAttemptId()).isEqualTo(onlySubmitted.getId());
        assertThat(rowsByStudent.get(sTimes).getAttemptCount()).isEqualTo(3);
        assertThat(rowsByStudent.get(sTie).getAttemptId()).isEqualTo(highestId.getId());
    }

    @Test
    void studentLatestAttemptsFiltersByLatestStatusSortsAndPagesInDatabase() {
        UUID course = UUID.randomUUID();
        UUID challenge = UUID.randomUUID();
        LocalDateTime base = LocalDateTime.of(2026, 11, 4, 10, 0);
        UUID sLow = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
        UUID sHigh = UUID.fromString("00000000-0000-0000-0000-0000000000a2");
        UUID sClosed = UUID.fromString("00000000-0000-0000-0000-0000000000a3");
        UUID sSolving = UUID.fromString("00000000-0000-0000-0000-0000000000a4");

        AttemptEntity low = trackingAttempt(UUID.randomUUID(), course, challenge, sLow, 1,
                AttemptStatus.COMPLETED, base, null, base.plusMinutes(20));
        AttemptEntity high = trackingAttempt(UUID.randomUUID(), course, challenge, sHigh, 1,
                AttemptStatus.COMPLETED, base.plusHours(1), null, base.plusHours(2));
        AttemptEntity closedWithScore = trackingAttempt(UUID.randomUUID(), course, challenge, sClosed, 1,
                AttemptStatus.FAILED, base.plusHours(2), null, base.plusHours(3));
        closedWithScore.setClosureReason("TIMEOUT");
        attemptRepository.saveAndFlush(closedWithScore);
        // Student with an older COMPLETED attempt and newer STARTED attempt -> latest is STARTED.
        trackingAttempt(UUID.randomUUID(), course, challenge, sSolving, 1,
                AttemptStatus.COMPLETED, base, null, base.plusMinutes(10));
        trackingAttempt(UUID.randomUUID(), course, challenge, sSolving, 2,
                AttemptStatus.STARTED, base.plusHours(3), null, null);

        results.saveAllAndFlush(List.of(
                AttemptResultEntity.builder().id(UUID.randomUUID()).attemptId(low.getId())
                        .status(AcademicResultStatus.FAILED).score(new java.math.BigDecimal("40.00"))
                        .idempotencyKey(UUID.randomUUID().toString()).createdBy(sLow).build(),
                AttemptResultEntity.builder().id(UUID.randomUUID()).attemptId(high.getId())
                        .status(AcademicResultStatus.PASSED).score(new java.math.BigDecimal("90.00"))
                        .idempotencyKey(UUID.randomUUID().toString()).createdBy(sHigh).build(),
                AttemptResultEntity.builder().id(UUID.randomUUID()).attemptId(closedWithScore.getId())
                        .status(AcademicResultStatus.PASSED).score(new java.math.BigDecimal("100.00"))
                        .idempotencyKey(UUID.randomUUID().toString()).createdBy(sClosed).build()));

        // Status filter matches only latest attempt (excludes sSolving whose #1 was COMPLETED).
        var completedOnly = attemptRepository.findStudentLatestAttempts(TestOrganizations.TEST_ORGANIZATION, course,
                challenge, List.of("COMPLETED"), "started_at_desc", PageRequest.of(0, 10));
        assertThat(completedOnly.getTotalElements()).isEqualTo(2);
        assertThat(completedOnly.getContent()).extracting(AttemptRepository.StudentLatestAttemptRow::getStudentId)
                .containsExactly(sHigh, sLow);

        // Score DESC and ASC both put closed-with-reason and ungraded last, ties broken by student id ASC.
        var scoreDesc = attemptRepository.findStudentLatestAttempts(TestOrganizations.TEST_ORGANIZATION, course,
                challenge, ALL_STATUS_NAMES, "score_desc", PageRequest.of(0, 10));
        var scoreAsc = attemptRepository.findStudentLatestAttempts(TestOrganizations.TEST_ORGANIZATION, course,
                challenge, ALL_STATUS_NAMES, "score_asc", PageRequest.of(0, 10));
        var byStatus = attemptRepository.findStudentLatestAttempts(TestOrganizations.TEST_ORGANIZATION, course,
                challenge, ALL_STATUS_NAMES, "status", PageRequest.of(0, 10));
        assertThat(scoreDesc.getContent()).extracting(AttemptRepository.StudentLatestAttemptRow::getStudentId)
                .containsExactly(sHigh, sLow, sClosed, sSolving);
        assertThat(scoreAsc.getContent()).extracting(AttemptRepository.StudentLatestAttemptRow::getStudentId)
                .containsExactly(sLow, sHigh, sClosed, sSolving);
        assertThat(byStatus.getContent()).extracting(AttemptRepository.StudentLatestAttemptRow::getStudentId)
                .containsExactly(sSolving, sLow, sHigh, sClosed);

        // Pagination returns slices with accurate total, including beyond the last page.
        var page1 = attemptRepository.findStudentLatestAttempts(TestOrganizations.TEST_ORGANIZATION, course,
                challenge, ALL_STATUS_NAMES, "started_at_desc", PageRequest.of(1, 2));
        var beyond = attemptRepository.findStudentLatestAttempts(TestOrganizations.TEST_ORGANIZATION, course,
                challenge, ALL_STATUS_NAMES, "started_at_desc", PageRequest.of(5, 2));
        assertThat(page1.getTotalElements()).isEqualTo(4);
        assertThat(page1.getContent()).extracting(AttemptRepository.StudentLatestAttemptRow::getStudentId)
                .containsExactly(sHigh, sLow);
        assertThat(beyond.getTotalElements()).isEqualTo(4);
        assertThat(beyond.getContent()).isEmpty();

        // Tracking summary buckets each student once by latest attempt.
        var summary = attemptRepository.summarizeChallengeTracking(TestOrganizations.TEST_ORGANIZATION, course,
                challenge);
        assertThat(summary.getStudentsWithAttempts()).isEqualTo(4);
        assertThat(summary.getSolving()).isEqualTo(1);
        assertThat(summary.getPending()).isZero();
        assertThat(summary.getFinished()).isEqualTo(3);

        // Empty challenge returns all zeros.
        var emptySummary = attemptRepository.summarizeChallengeTracking(TestOrganizations.TEST_ORGANIZATION, course,
                UUID.randomUUID());
        assertThat(emptySummary.getStudentsWithAttempts()).isZero();
        assertThat(emptySummary.getSolving()).isZero();
        assertThat(emptySummary.getPending()).isZero();
        assertThat(emptySummary.getFinished()).isZero();
    }

    @Test
    void streakHistoryIncludesOnlyCompletedNonDeletedResults() {
        UUID course = UUID.randomUUID();
        UUID student = UUID.randomUUID();
        UUID completedId = null;
        for (AttemptStatus status : List.of(AttemptStatus.COMPLETED, AttemptStatus.PENDING_MANUAL,
                AttemptStatus.SUBMITTED, AttemptStatus.FAILED)) {
            UUID id = UUID.randomUUID();
            attemptRepository.saveAndFlush(AttemptEntity.builder().id(id)
                    .organizationId(TestOrganizations.TEST_ORGANIZATION).studentId(student)
                    .challengeId(UUID.randomUUID()).courseId(course).category(ChallengeCategory.NORMAL)
                    .status(status).submittedAt(LocalDateTime.now()).build());
            results.saveAndFlush(AttemptResultEntity.builder().id(UUID.randomUUID()).attemptId(id)
                    .status(AcademicResultStatus.PASSED).idempotencyKey(UUID.randomUUID().toString())
                    .createdBy(student).build());
            if (status == AttemptStatus.COMPLETED) {
                completedId = id;
            }
        }
        assertThat(attemptRepository.findGradedHistoryForStreaks(course, student))
                .extracting(AttemptRepository.GradedAttemptHistoryItem::getAttemptId).containsExactly(completedId);
    }

    @Test
    void academicHistoryAndReviewExcludeSoftDeletedAttemptsAndResults() {
        UUID course = UUID.randomUUID();
        UUID challenge = UUID.randomUUID();
        UUID id = UUID.randomUUID();
        attemptRepository.saveAndFlush(AttemptEntity.builder().id(id)
                .organizationId(TestOrganizations.TEST_ORGANIZATION).studentId(STUDENT_ID)
                .challengeId(challenge).courseId(course).category(ChallengeCategory.NORMAL)
                .status(AttemptStatus.COMPLETED).deletedAt(LocalDateTime.now()).build());
        results.saveAndFlush(AttemptResultEntity.builder().id(UUID.randomUUID()).attemptId(id)
                .status(AcademicResultStatus.PASSED).idempotencyKey(UUID.randomUUID().toString())
                .createdBy(STUDENT_ID).deletedAt(LocalDateTime.now()).build());
        assertThat(attemptRepository
                .findByOrganizationIdAndStudentIdAndChallengeIdAndCourseCohortIdOrderByAttemptNumberAsc(
                        TestOrganizations.TEST_ORGANIZATION, STUDENT_ID, challenge, course)).isEmpty();
        assertThat(attemptRepository.findByOrganizationIdAndChallengeIdAndCourseIdOrderByStartedAtDesc(
                TestOrganizations.TEST_ORGANIZATION, challenge, course)).isEmpty();
        assertThat(results.findByAttemptIdIn(List.of(id))).isEmpty();
    }

    @Test
    void ownHistoryPagesAcrossCoursesAndExcludesOtherStudentsAndDeletedAttempts() {
        UUID challengeId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now();
        challengeRepository.saveAndFlush(ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(challengeId)
                .type(ChallengeType.THEORETICAL).status(ChallengeStatus.ARCHIVED).createdAt(now).build());
        versions.saveAndFlush(ChallengeVersionEntity.builder().id(versionId).challengeId(challengeId)
                .versionNumber(1).title("Arrays_100%").createdAt(now).build());
        for (int index = 0; index < 4; index++) {
            attemptRepository.saveAndFlush(AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(UUID.randomUUID())
                    .studentId(index == 2 ? OTHER_STUDENT_ID : STUDENT_ID)
                    .challengeId(challengeId).challengeVersionId(versionId)
                    .courseId(index == 0 ? COURSE_A : COURSE_B)
                    .attemptNumber(index + 1).status(AttemptStatus.COMPLETED)
                    .deletedAt(index == 3 ? now : null).build());
        }
        PageRequest page = PageRequest.of(0, 1, Sort.by(Sort.Direction.DESC, "createdAt", "id"));

        var all = attemptRepository.findOwnHistory(STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, null, null, "", page);
        assertThat(all.getTotalElements()).isEqualTo(2);
        assertThat(all.getContent()).hasSize(1);
        assertThat(attemptRepository.findOwnHistory(STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, AttemptStatus.COMPLETED,
                ChallengeType.THEORETICAL, "arrays!_100!%", page).getTotalElements()).isEqualTo(2);
        assertThat(attemptRepository.findOwnHistory(STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, AttemptStatus.STARTED,
                null, "", page)).isEmpty();
        assertThat(attemptRepository.findOwnHistory(STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, null,
                ChallengeType.PRACTICAL, "", page)).isEmpty();
    }

    @Test
    void practicalAttemptQueriesUseTheReferencedChallengeType() {
        UUID practicalChallengeId = UUID.randomUUID();
        UUID theoreticalChallengeId = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now().withNano(0);
        challengeRepository.saveAndFlush(ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(practicalChallengeId).type(ChallengeType.PRACTICAL).status(ChallengeStatus.DRAFT)
                .createdAt(now).build());
        challengeRepository.saveAndFlush(ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(theoreticalChallengeId).type(ChallengeType.THEORETICAL).status(ChallengeStatus.DRAFT)
                .createdAt(now).build());

        AttemptEntity practicalAttempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID()).studentId(STUDENT_ID).challengeId(practicalChallengeId)
                .courseId(COURSE_A).status(AttemptStatus.SUBMITTED).submittedAt(now.minusHours(25)).build();
        AttemptEntity theoreticalAttempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID()).studentId(STUDENT_ID).challengeId(theoreticalChallengeId)
                .courseId(COURSE_A).status(AttemptStatus.SUBMITTED).submittedAt(now.minusHours(25)).build();
        attemptRepository.saveAndFlush(practicalAttempt);
        attemptRepository.saveAndFlush(theoreticalAttempt);

        assertThat(attemptRepository.existsPendingAttemptForChallengeType(TestOrganizations.TEST_ORGANIZATION,
                STUDENT_ID, practicalChallengeId, COURSE_A, ChallengeType.PRACTICAL,
                List.of(AttemptStatus.SUBMITTED))).isTrue();
        assertThat(attemptRepository.existsPendingAttemptForChallengeType(TestOrganizations.TEST_ORGANIZATION,
                STUDENT_ID, theoreticalChallengeId, COURSE_A, ChallengeType.PRACTICAL,
                List.of(AttemptStatus.SUBMITTED))).isFalse();
        assertThat(attemptRepository.findByChallengeTypeAndDeletedAtIsNullAndStatusIn(
                ChallengeType.PRACTICAL, List.of(AttemptStatus.SUBMITTED), PageRequest.of(0, 10))
                .getContent()).contains(practicalAttempt).doesNotContain(theoreticalAttempt);
        assertThat(attemptRepository.findOverdueByChallengeType(AttemptStatus.SUBMITTED,
                now.minusHours(24), ChallengeType.PRACTICAL))
                .contains(practicalAttempt).doesNotContain(theoreticalAttempt);
        assertThat(attemptRepository.findOverdueByChallengeType(AttemptStatus.SUBMITTED,
                now.minusHours(24), ChallengeType.THEORETICAL))
                .contains(theoreticalAttempt).doesNotContain(practicalAttempt);
    }

    @Test
    void shouldCountOnlyNormalAttemptsForSameStudentChallengeAndCourse() {
        LocalDateTime now = LocalDateTime.now();

        // 1. Normal attempt in Course A
        attemptRepository.save(AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .studentId(STUDENT_ID)
                .challengeId(CHALLENGE_ID)
                .challengeVersionId(VERSION_ID)
                .courseId(COURSE_A)
                .category(ChallengeCategory.NORMAL)
                .attemptNumber(1)
                .status(AttemptStatus.COMPLETED)
                .startedAt(now.minusHours(3))
                .build());

        // 2. Recovery attempt in Course A (should not count as NORMAL)
        attemptRepository.save(AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .studentId(STUDENT_ID)
                .challengeId(CHALLENGE_ID)
                .challengeVersionId(VERSION_ID)
                .courseId(COURSE_A)
                .category(ChallengeCategory.RECOVERY)
                .status(AttemptStatus.COMPLETED)
                .startedAt(now.minusHours(2))
                .build());

        // 3. LLM attempt in Course A (should not count as NORMAL)
        attemptRepository.save(AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .studentId(STUDENT_ID)
                .challengeId(CHALLENGE_ID)
                .challengeVersionId(VERSION_ID)
                .courseId(COURSE_A)
                .category(ChallengeCategory.LLM)
                .status(AttemptStatus.COMPLETED)
                .startedAt(now.minusHours(1))
                .build());

        // 4. Normal attempt in Course B (should be isolated from Course A)
        attemptRepository.save(AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .studentId(STUDENT_ID)
                .challengeId(CHALLENGE_ID)
                .challengeVersionId(VERSION_ID)
                .courseId(COURSE_B)
                .category(ChallengeCategory.NORMAL)
                .attemptNumber(1)
                .status(AttemptStatus.COMPLETED)
                .startedAt(now.minusHours(1))
                .build());

        // 5. Normal attempt by different student in Course A
        attemptRepository.save(AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .studentId(OTHER_STUDENT_ID)
                .challengeId(CHALLENGE_ID)
                .challengeVersionId(VERSION_ID)
                .courseId(COURSE_A)
                .category(ChallengeCategory.NORMAL)
                .attemptNumber(1)
                .status(AttemptStatus.COMPLETED)
                .startedAt(now.minusHours(1))
                .build());

        // 6. Normal attempt for different challenge in Course A
        attemptRepository.save(AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .studentId(STUDENT_ID)
                .challengeId(OTHER_CHALLENGE_ID)
                .challengeVersionId(VERSION_ID)
                .courseId(COURSE_A)
                .category(ChallengeCategory.NORMAL)
                .attemptNumber(1)
                .status(AttemptStatus.COMPLETED)
                .startedAt(now.minusHours(1))
                .build());

        // Acceptance Criteria: RECOVERY and LLM excluded from count
        long normalCountCourseA = attemptRepository.countByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdAndCategory(TestOrganizations.TEST_ORGANIZATION,
                STUDENT_ID, CHALLENGE_ID, COURSE_A, ChallengeCategory.NORMAL);
        assertThat(normalCountCourseA).isEqualTo(1L);

        // All attempts in Course A for this student/challenge is 3 (1 NORMAL + 1 RECOVERY + 1 LLM)
        long totalAttemptsCourseA = attemptRepository.countByOrganizationIdAndStudentIdAndChallengeIdAndCourseId(TestOrganizations.TEST_ORGANIZATION,
                STUDENT_ID, CHALLENGE_ID, COURSE_A);
        assertThat(totalAttemptsCourseA).isEqualTo(3L);

        // Acceptance Criteria: Isolated by courseId
        long normalCountCourseB = attemptRepository.countByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdAndCategory(TestOrganizations.TEST_ORGANIZATION,
                STUDENT_ID, CHALLENGE_ID, COURSE_B, ChallengeCategory.NORMAL);
        assertThat(normalCountCourseB).isEqualTo(1L);
    }

    @Test
    void shouldFindAndVerifyActiveAttemptByCourseId() {
        LocalDateTime now = LocalDateTime.now();
        UUID activeAttemptId = UUID.randomUUID();

        attemptRepository.save(AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(activeAttemptId)
                .studentId(STUDENT_ID)
                .challengeId(CHALLENGE_ID)
                .challengeVersionId(VERSION_ID)
                .courseId(COURSE_A)
                .category(ChallengeCategory.NORMAL)
                .attemptNumber(1)
                .status(AttemptStatus.STARTED)
                .startedAt(now)
                .build());

        Optional<AttemptEntity> active = attemptRepository
                .findFirstByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdAndStatus(
                        TestOrganizations.TEST_ORGANIZATION,
                        STUDENT_ID, CHALLENGE_ID, COURSE_A, AttemptStatus.STARTED);

        assertThat(active).isPresent();
        assertThat(active.get().getId()).isEqualTo(activeAttemptId);
    }

    @Test
    void findActiveExpiredAttemptsIncludesOnlyUnflaggedStartedAttemptsPastExpiration() {
        LocalDateTime now = LocalDateTime.now().withNano(0);

        UUID unflaggedId = UUID.randomUUID();
        attemptRepository.save(AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(unflaggedId)
                .studentId(UUID.randomUUID())
                .challengeId(CHALLENGE_ID)
                .challengeVersionId(VERSION_ID)
                .courseId(COURSE_A)
                .category(ChallengeCategory.NORMAL)
                .attemptNumber(1)
                .status(AttemptStatus.STARTED)
                .startedAt(now.minusHours(2))
                .expiresAt(now.minusMinutes(10))
                .isLate(null)
                .build());

        UUID explicitlyFalseId = UUID.randomUUID();
        attemptRepository.save(AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(explicitlyFalseId)
                .studentId(UUID.randomUUID())
                .challengeId(CHALLENGE_ID)
                .challengeVersionId(VERSION_ID)
                .courseId(COURSE_A)
                .category(ChallengeCategory.NORMAL)
                .attemptNumber(1)
                .status(AttemptStatus.STARTED)
                .startedAt(now.minusHours(2))
                .expiresAt(now.minusMinutes(5))
                .isLate(false)
                .build());

        UUID alreadyLateId = UUID.randomUUID();
        attemptRepository.save(AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(alreadyLateId)
                .studentId(UUID.randomUUID())
                .challengeId(CHALLENGE_ID)
                .challengeVersionId(VERSION_ID)
                .courseId(COURSE_A)
                .category(ChallengeCategory.NORMAL)
                .attemptNumber(1)
                .status(AttemptStatus.STARTED)
                .startedAt(now.minusHours(2))
                .expiresAt(now.minusMinutes(15))
                .isLate(true)
                .build());

        UUID notExpiredId = UUID.randomUUID();
        attemptRepository.save(AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(notExpiredId)
                .studentId(UUID.randomUUID())
                .challengeId(CHALLENGE_ID)
                .challengeVersionId(VERSION_ID)
                .courseId(COURSE_A)
                .category(ChallengeCategory.NORMAL)
                .attemptNumber(1)
                .status(AttemptStatus.STARTED)
                .startedAt(now.minusMinutes(10))
                .expiresAt(now.plusMinutes(20))
                .isLate(false)
                .build());

        UUID submittedId = UUID.randomUUID();
        attemptRepository.save(AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(submittedId)
                .studentId(UUID.randomUUID())
                .challengeId(CHALLENGE_ID)
                .challengeVersionId(VERSION_ID)
                .courseId(COURSE_A)
                .category(ChallengeCategory.NORMAL)
                .attemptNumber(1)
                .status(AttemptStatus.SUBMITTED)
                .startedAt(now.minusHours(2))
                .expiresAt(now.minusMinutes(30))
                .isLate(false)
                .build());

        List<AttemptEntity> result = attemptRepository.findActiveExpiredAttempts(AttemptStatus.STARTED, now);

        assertThat(result)
                .extracting(AttemptEntity::getId)
                .containsExactlyInAnyOrder(unflaggedId, explicitlyFalseId);
    }

    @Test
    void findStaleSyncProvisioningAttemptsUsesTheCutoffAndExcludesAsyncActiveAndDeletedRows() {
        LocalDateTime now = LocalDateTime.now().withNano(0);
        LocalDateTime cutoff = now.minusHours(1);
        UUID staleId = UUID.randomUUID();

        attemptRepository.save(AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(staleId)
                .studentId(UUID.randomUUID())
                .challengeId(CHALLENGE_ID)
                .challengeVersionId(VERSION_ID)
                .courseId(COURSE_A)
                .category(ChallengeCategory.NORMAL)
                .status(AttemptStatus.PROVISIONING)
                .createdAt(now.minusHours(2))
                .build());
        attemptRepository.save(AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .studentId(UUID.randomUUID())
                .challengeId(CHALLENGE_ID)
                .challengeVersionId(VERSION_ID)
                .courseId(COURSE_A)
                .category(ChallengeCategory.NORMAL)
                .status(AttemptStatus.PROVISIONING)
                .createdAt(now.minusMinutes(10))
                .build());
        attemptRepository.save(AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .studentId(UUID.randomUUID())
                .challengeId(CHALLENGE_ID)
                .challengeVersionId(VERSION_ID)
                .courseId(COURSE_A)
                .category(ChallengeCategory.NORMAL)
                .status(AttemptStatus.PROVISIONING)
                .countsTowardBudget(false)
                .createdAt(now.minusHours(2))
                .build());
        attemptRepository.save(AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .studentId(UUID.randomUUID())
                .challengeId(CHALLENGE_ID)
                .challengeVersionId(VERSION_ID)
                .courseId(COURSE_A)
                .category(ChallengeCategory.NORMAL)
                .status(AttemptStatus.STARTED)
                .createdAt(now.minusHours(2))
                .build());
        attemptRepository.save(AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .studentId(UUID.randomUUID())
                .challengeId(CHALLENGE_ID)
                .challengeVersionId(VERSION_ID)
                .courseId(COURSE_A)
                .category(ChallengeCategory.NORMAL)
                .status(AttemptStatus.PROVISIONING)
                .createdAt(now.minusHours(2))
                .deletedAt(now)
                .build());

        List<UUID> stale = attemptRepository.findStaleSyncProvisioningAttempts(
                AttemptStatus.PROVISIONING, cutoff, null, PageRequest.of(0, 10));

        assertThat(stale).containsExactly(staleId);
    }

    @Test
    void findOverdueAiPendingReturnsOnlySubmittedAiPendingAttemptsSubmittedBeforeTheCutoffOldestFirst() {
        LocalDateTime now = LocalDateTime.now().withNano(0);
        LocalDateTime cutoff = now.minusMinutes(60);
        UUID older = UUID.randomUUID();
        UUID old = UUID.randomUUID();
        attemptRepository.save(aiWait(old, AttemptStatus.SUBMITTED, true, now.minusHours(2)));
        attemptRepository.save(aiWait(older, AttemptStatus.SUBMITTED, true, now.minusHours(3)));
        attemptRepository.save(aiWait(UUID.randomUUID(), AttemptStatus.SUBMITTED, true, now.minusMinutes(10)));
        attemptRepository.save(aiWait(UUID.randomUUID(), AttemptStatus.SUBMITTED, false, now.minusHours(2)));
        attemptRepository.save(aiWait(UUID.randomUUID(), AttemptStatus.COMPLETED, true, now.minusHours(2)));

        List<AttemptEntity> overdue = attemptRepository.findOverdueAiPending(AttemptStatus.SUBMITTED, cutoff);

        assertThat(overdue).extracting(AttemptEntity::getId).containsExactly(older, old);
    }

    @Test
    void courseWideReadsFilterByCourseStudentsAndStatuses() {
        LocalDateTime now = LocalDateTime.now().withNano(0);
        UUID firstStudentAttempt = UUID.randomUUID();
        UUID secondStudentAttempt = UUID.randomUUID();
        UUID submittedAttempt = UUID.randomUUID();
        UUID otherCourseAttempt = UUID.randomUUID();
        UUID deletedAttempt = UUID.randomUUID();
        attemptRepository.saveAllAndFlush(List.of(
                courseAttempt(firstStudentAttempt, STUDENT_ID, COURSE_A, AttemptStatus.COMPLETED, now.minusMinutes(3), false),
                courseAttempt(secondStudentAttempt, OTHER_STUDENT_ID, COURSE_A, AttemptStatus.COMPLETED, now.minusMinutes(2), false),
                courseAttempt(submittedAttempt, OTHER_STUDENT_ID, COURSE_A, AttemptStatus.SUBMITTED, now.minusMinutes(1), false),
                courseAttempt(otherCourseAttempt, STUDENT_ID, COURSE_B, AttemptStatus.COMPLETED, now, false),
                courseAttempt(deletedAttempt, STUDENT_ID, COURSE_A, AttemptStatus.COMPLETED, now, true)));

        assertThat(attemptRepository.findByOrganizationIdAndCourseIdAndStudentIdInAndDeletedAtIsNull(
                TestOrganizations.TEST_ORGANIZATION, COURSE_A, List.of(STUDENT_ID, OTHER_STUDENT_ID)))
                .extracting(AttemptEntity::getId)
                .containsExactlyInAnyOrder(firstStudentAttempt, secondStudentAttempt, submittedAttempt);
        assertThat(attemptRepository.findByOrganizationIdAndCourseIdAndStudentIdInAndDeletedAtIsNull(TestOrganizations.TEST_ORGANIZATION, COURSE_A, List.of(STUDENT_ID)))
                .extracting(AttemptEntity::getId)
                .containsExactly(firstStudentAttempt);
        assertThat(attemptRepository.findByOrganizationIdAndCourseIdAndStatusInAndDeletedAtIsNullOrderByStartedAtDesc(
                TestOrganizations.TEST_ORGANIZATION, COURSE_A, List.of(AttemptStatus.SUBMITTED)))
                .extracting(AttemptEntity::getId)
                .containsExactly(submittedAttempt);
        // The query orders by identity, but the database compares UUIDs its own way, so the
        // assertion does not pin an order the Java view derives again with UUID.compareTo.
        assertThat(attemptRepository.findDistinctStudentIdsByCourseId(TestOrganizations.TEST_ORGANIZATION, COURSE_A))
                .containsExactlyInAnyOrder(STUDENT_ID, OTHER_STUDENT_ID);
        assertThat(attemptRepository.findCourseChallengeFlags(TestOrganizations.TEST_ORGANIZATION, COURSE_A))
                .extracting(CourseChallengeFlag::getChallengeId).containsExactly(CHALLENGE_ID);
        assertThat(attemptRepository.findCourseChallengeFlags(TestOrganizations.TEST_ORGANIZATION, COURSE_B))
                .extracting(CourseChallengeFlag::getChallengeId).containsExactly(CHALLENGE_ID);
    }

    @Test
    void courseChallengeFlagsIncludeAllStudentsButExcludeDeletedAttemptsAndOtherCourses() {
        LocalDateTime now = LocalDateTime.now().withNano(0);
        AttemptEntity optional = courseAttempt(UUID.randomUUID(), STUDENT_ID,
                COURSE_A, AttemptStatus.COMPLETED, now, false);
        AttemptEntity mandatory = courseAttempt(UUID.randomUUID(), OTHER_STUDENT_ID,
                COURSE_A, AttemptStatus.COMPLETED, now, false);
        mandatory.setIsMandatory(true);
        AttemptEntity otherCourse = courseAttempt(UUID.randomUUID(), STUDENT_ID,
                COURSE_B, AttemptStatus.COMPLETED, now, false);
        otherCourse.setChallengeId(OTHER_CHALLENGE_ID);
        otherCourse.setIsMandatory(true);
        AttemptEntity deleted = courseAttempt(UUID.randomUUID(), STUDENT_ID,
                COURSE_A, AttemptStatus.COMPLETED, now, true);
        deleted.setChallengeId(OTHER_CHALLENGE_ID);
        deleted.setIsMandatory(true);
        attemptRepository.saveAllAndFlush(List.of(optional, mandatory, otherCourse, deleted));

        List<CourseChallengeFlag> flags = attemptRepository.findCourseChallengeFlags(TestOrganizations.TEST_ORGANIZATION, COURSE_A);

        assertThat(flags).extracting(CourseChallengeFlag::getChallengeId).containsOnly(CHALLENGE_ID);
        assertThat(flags).extracting(CourseChallengeFlag::getMandatory).containsExactlyInAnyOrder(false, true);
    }

    private static AttemptEntity aiWait(UUID id, AttemptStatus status, boolean pending, LocalDateTime submittedAt) {
        return AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(id)
                .studentId(UUID.randomUUID())
                .challengeId(CHALLENGE_ID)
                .challengeVersionId(VERSION_ID)
                .courseId(COURSE_A)
                .category(ChallengeCategory.NORMAL)
                .attemptNumber(1)
                .status(status)
                .aiEvaluationPending(pending)
                .submittedAt(submittedAt)
                .build();
    }

    private AttemptEntity reviewAttempt(UUID id, UUID organization, AttemptStatus status, LocalDateTime startedAt,
            int number) {
        return attemptRepository.saveAndFlush(AttemptEntity.builder()
                .organizationId(organization).id(id)
                .studentId(UUID.randomUUID()).challengeId(CHALLENGE_ID).challengeVersionId(VERSION_ID)
                .attemptNumber(number).status(status).startedAt(startedAt).build());
    }

    @Test
    void professorReviewPagesTheChallengeAttemptsNewestFirstWithTotals() {
        LocalDateTime base = LocalDateTime.of(2026, 11, 4, 10, 0);
        AttemptEntity oldest = reviewAttempt(UUID.randomUUID(), TestOrganizations.TEST_ORGANIZATION,
                AttemptStatus.COMPLETED, base, 1);
        AttemptEntity middle = reviewAttempt(UUID.randomUUID(), TestOrganizations.TEST_ORGANIZATION,
                AttemptStatus.STARTED, base.plusHours(1), 1);
        AttemptEntity newest = reviewAttempt(UUID.randomUUID(), TestOrganizations.TEST_ORGANIZATION,
                AttemptStatus.COMPLETED, base.plusHours(2), 1);

        var first = attemptRepository.findByChallengeIdAndOrganizationIdOrderByStartedAtDescIdDesc(
                CHALLENGE_ID, TestOrganizations.TEST_ORGANIZATION, PageRequest.of(0, 2));
        var second = attemptRepository.findByChallengeIdAndOrganizationIdOrderByStartedAtDescIdDesc(
                CHALLENGE_ID, TestOrganizations.TEST_ORGANIZATION, PageRequest.of(1, 2));

        assertThat(first.getContent()).extracting(AttemptEntity::getId).containsExactly(newest.getId(), middle.getId());
        assertThat(second.getContent()).extracting(AttemptEntity::getId).containsExactly(oldest.getId());
        assertThat(first.getTotalElements()).isEqualTo(3);
        assertThat(first.getTotalPages()).isEqualTo(2);
    }

    @Test
    void professorReviewBreaksStartTimeTiesByIdSoPagesNeverOverlap() {
        LocalDateTime same = LocalDateTime.of(2026, 11, 4, 12, 0);
        UUID low = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID mid = UUID.fromString("00000000-0000-0000-0000-000000000002");
        UUID high = UUID.fromString("00000000-0000-0000-0000-000000000003");
        reviewAttempt(mid, TestOrganizations.TEST_ORGANIZATION, AttemptStatus.COMPLETED, same, 1);
        reviewAttempt(high, TestOrganizations.TEST_ORGANIZATION, AttemptStatus.COMPLETED, same, 1);
        reviewAttempt(low, TestOrganizations.TEST_ORGANIZATION, AttemptStatus.COMPLETED, same, 1);

        List<UUID> seen = new ArrayList<>();
        for (int index = 0; index < 3; index++) {
            seen.addAll(attemptRepository.findByChallengeIdAndOrganizationIdOrderByStartedAtDescIdDesc(
                    CHALLENGE_ID, TestOrganizations.TEST_ORGANIZATION, PageRequest.of(index, 1))
                    .getContent().stream().map(AttemptEntity::getId).toList());
        }

        assertThat(seen).containsExactly(high, mid, low);
    }

    @Test
    void professorReviewPagesOnlyTheStatusItWasAskedFor() {
        LocalDateTime base = LocalDateTime.of(2026, 11, 4, 14, 0);
        AttemptEntity completed = reviewAttempt(UUID.randomUUID(), TestOrganizations.TEST_ORGANIZATION,
                AttemptStatus.COMPLETED, base, 1);
        reviewAttempt(UUID.randomUUID(), TestOrganizations.TEST_ORGANIZATION, AttemptStatus.STARTED,
                base.plusMinutes(5), 1);

        var page = attemptRepository.findByChallengeIdAndOrganizationIdAndStatusOrderByStartedAtDescIdDesc(
                CHALLENGE_ID, TestOrganizations.TEST_ORGANIZATION, AttemptStatus.COMPLETED, PageRequest.of(0, 20));

        assertThat(page.getContent()).extracting(AttemptEntity::getId).containsExactly(completed.getId());
        assertThat(page.getTotalElements()).isEqualTo(1);
    }

    @Test
    void professorReviewNeverCountsAnotherOrganizationsAttempts() {
        LocalDateTime base = LocalDateTime.of(2026, 11, 4, 16, 0);
        AttemptEntity own = reviewAttempt(UUID.randomUUID(), TestOrganizations.TEST_ORGANIZATION,
                AttemptStatus.COMPLETED, base, 1);
        reviewAttempt(UUID.randomUUID(), TestOrganizations.OTHER, AttemptStatus.COMPLETED, base.plusHours(1), 1);

        var page = attemptRepository.findByChallengeIdAndOrganizationIdOrderByStartedAtDescIdDesc(
                CHALLENGE_ID, TestOrganizations.TEST_ORGANIZATION, PageRequest.of(0, 20));

        assertThat(page.getContent()).extracting(AttemptEntity::getId).containsExactly(own.getId());
        assertThat(page.getTotalElements()).isEqualTo(1);
    }

    @Test
    void findBatchAttemptsFiltersByOrganizationStudentChallengesAndExcludesDeleted() {
        LocalDateTime now = LocalDateTime.now();
        AttemptEntity target1 = attemptRepository.saveAndFlush(AttemptEntity.builder()
                .organizationId(TestOrganizations.TEST_ORGANIZATION).id(UUID.randomUUID())
                .studentId(STUDENT_ID).challengeId(CHALLENGE_ID).challengeVersionId(VERSION_ID)
                .attemptNumber(1).status(AttemptStatus.COMPLETED).startedAt(now).build());
        AttemptEntity target2 = attemptRepository.saveAndFlush(AttemptEntity.builder()
                .organizationId(TestOrganizations.TEST_ORGANIZATION).id(UUID.randomUUID())
                .studentId(STUDENT_ID).challengeId(OTHER_CHALLENGE_ID).challengeVersionId(VERSION_ID)
                .attemptNumber(1).status(AttemptStatus.COMPLETED).startedAt(now).build());
        // Deleted attempt (excluded)
        attemptRepository.saveAndFlush(AttemptEntity.builder()
                .organizationId(TestOrganizations.TEST_ORGANIZATION).id(UUID.randomUUID())
                .studentId(STUDENT_ID).challengeId(CHALLENGE_ID).challengeVersionId(VERSION_ID)
                .attemptNumber(2).status(AttemptStatus.COMPLETED).startedAt(now).deletedAt(now).build());
        // Other student (excluded)
        attemptRepository.saveAndFlush(AttemptEntity.builder()
                .organizationId(TestOrganizations.TEST_ORGANIZATION).id(UUID.randomUUID())
                .studentId(OTHER_STUDENT_ID).challengeId(CHALLENGE_ID).challengeVersionId(VERSION_ID)
                .attemptNumber(1).status(AttemptStatus.COMPLETED).startedAt(now).build());
        // Other organization (excluded)
        attemptRepository.saveAndFlush(AttemptEntity.builder()
                .organizationId(TestOrganizations.OTHER).id(UUID.randomUUID())
                .studentId(STUDENT_ID).challengeId(CHALLENGE_ID).challengeVersionId(VERSION_ID)
                .attemptNumber(1).status(AttemptStatus.COMPLETED).startedAt(now).build());
        // Different challenge not in query list (excluded)
        UUID unrequestedChallenge = UUID.randomUUID();
        attemptRepository.saveAndFlush(AttemptEntity.builder()
                .organizationId(TestOrganizations.TEST_ORGANIZATION).id(UUID.randomUUID())
                .studentId(STUDENT_ID).challengeId(unrequestedChallenge).challengeVersionId(VERSION_ID)
                .attemptNumber(1).status(AttemptStatus.COMPLETED).startedAt(now).build());

        List<AttemptEntity> found = attemptRepository
                .findByOrganizationIdAndStudentIdAndChallengeIdInAndDeletedAtIsNull(
                        TestOrganizations.TEST_ORGANIZATION, STUDENT_ID, List.of(CHALLENGE_ID, OTHER_CHALLENGE_ID));

        assertThat(found).extracting(AttemptEntity::getId)
                .containsExactlyInAnyOrder(target1.getId(), target2.getId());
    }

    @Test
    void findBatchAttemptsWithCourseFiltersByCourseAndExcludesOtherCourses() {
        LocalDateTime now = LocalDateTime.now();
        AttemptEntity target = attemptRepository.saveAndFlush(AttemptEntity.builder()
                .organizationId(TestOrganizations.TEST_ORGANIZATION).id(UUID.randomUUID())
                .studentId(STUDENT_ID).challengeId(CHALLENGE_ID).challengeVersionId(VERSION_ID)
                .courseId(COURSE_A).attemptNumber(1).status(AttemptStatus.COMPLETED).startedAt(now).build());
        // Different course (excluded)
        attemptRepository.saveAndFlush(AttemptEntity.builder()
                .organizationId(TestOrganizations.TEST_ORGANIZATION).id(UUID.randomUUID())
                .studentId(STUDENT_ID).challengeId(CHALLENGE_ID).challengeVersionId(VERSION_ID)
                .courseId(COURSE_B).attemptNumber(2).status(AttemptStatus.COMPLETED).startedAt(now).build());
        // Deleted in target course (excluded)
        attemptRepository.saveAndFlush(AttemptEntity.builder()
                .organizationId(TestOrganizations.TEST_ORGANIZATION).id(UUID.randomUUID())
                .studentId(STUDENT_ID).challengeId(CHALLENGE_ID).challengeVersionId(VERSION_ID)
                .courseId(COURSE_A).attemptNumber(3).status(AttemptStatus.COMPLETED).startedAt(now).deletedAt(now).build());

        List<AttemptEntity> found = attemptRepository
                .findByOrganizationIdAndStudentIdAndCourseIdAndChallengeIdInAndDeletedAtIsNull(
                        TestOrganizations.TEST_ORGANIZATION, STUDENT_ID, COURSE_A, List.of(CHALLENGE_ID));

        assertThat(found).extracting(AttemptEntity::getId).containsExactly(target.getId());
    }

    private static AttemptEntity courseAttempt(
            UUID id,
            UUID studentId,
            UUID courseId,
            AttemptStatus status,
            LocalDateTime startedAt,
            boolean deleted) {
        return AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(id)
                .studentId(studentId)
                .challengeId(CHALLENGE_ID)
                .challengeVersionId(VERSION_ID)
                .courseId(courseId)
                .category(ChallengeCategory.NORMAL)
                .attemptNumber(1)
                .status(status)
                .startedAt(startedAt)
                .deletedAt(deleted ? startedAt : null)
                .build();
    }
}
