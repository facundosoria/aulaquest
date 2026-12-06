package ar.edu.utn.frc.tup.p4.attempts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptAcademicFrameQuery;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptExpirationProperties;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptQueryService;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptResultResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ResultsVisibility;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptCriterionScoreRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** The counted score of a single attempt, under the name progress uses (#316). */
@ExtendWith(MockitoExtension.class)
class AttemptCountedScoreTest {
    private static final UUID ATTEMPT_ID = UUID.randomUUID();
    private static final UUID CHALLENGE_ID = UUID.randomUUID();
    private static final UUID VERSION_ID = UUID.randomUUID();
    private static final UUID STUDENT_ID = UUID.randomUUID();
    private static final UUID PROFESSOR_ID = UUID.randomUUID();
    private static final UUID ADMIN_ID = UUID.randomUUID();
    private static final UUID COURSE_ID = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2026-10-09T12:00:00Z");

    @Mock
    private AttemptRepository attempts;
    @Mock
    private AttemptResultRepository results;
    @Mock
    private AttemptCriterionScoreRepository criterionScores;
    @Mock
    private CourseAccessClient courseAccess;
    @Mock
    private ChallengeRepository challenges;
    @Mock
    private ChallengeVersionRepository versions;

    @Mock
    private AttemptAcademicFrameQuery academicFrame;

    private AttemptQueryService service;

    @BeforeEach
    void setUp() {
        service = new AttemptQueryService(attempts, results, criterionScores, courseAccess,
                Clock.fixed(NOW, ZoneOffset.UTC), challenges, new AttemptExpirationProperties(24, 72), versions,
                academicFrame, null);
        lenient().when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.of(
                ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(CHALLENGE_ID).type(ChallengeType.PRACTICAL).build()));
        lenient().when(courseAccess.belongsToProfessor(PROFESSOR_ID, COURSE_ID, TestOrganizations.TEST_ORGANIZATION)).thenReturn(true);
    }

    private static AttemptEntity attempt(Integer number) {
        return AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(ATTEMPT_ID)
                .challengeId(CHALLENGE_ID)
                .challengeVersionId(VERSION_ID)
                .studentId(STUDENT_ID)
                .courseId(COURSE_ID)
                .attemptNumber(number)
                .category(ChallengeCategory.NORMAL)
                .status(AttemptStatus.COMPLETED)
                .startedAt(LocalDateTime.now().minusMinutes(30))
                .submittedAt(LocalDateTime.now().minusMinutes(5))
                .completedAt(LocalDateTime.now().minusMinutes(2))
                .build();
    }

    private static AttemptResultEntity result(String score) {
        return AttemptResultEntity.builder()
                .id(UUID.randomUUID())
                .attemptId(ATTEMPT_ID)
                .score(score == null ? null : new BigDecimal(score))
                .status(AcademicResultStatus.PASSED)
                .idempotencyKey(ATTEMPT_ID.toString())
                .createdBy(STUDENT_ID)
                .build();
    }

    private void given(AttemptEntity attempt, AttemptResultEntity result) {
        given(attempt, result, null);
    }

    private void given(AttemptEntity attempt, AttemptResultEntity result, ChallengeVersionEntity version) {
        when(attempts.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(results.findByAttemptId(ATTEMPT_ID)).thenReturn(Optional.ofNullable(result));
        lenient().when(versions.findById(VERSION_ID)).thenReturn(Optional.ofNullable(version));
    }

    private AttemptResultResponse asStudent() {
        return service.getResult(CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);
    }

    // --- Counted score -----------------------------------------------------------------------------

    @Test
    void theCountedScoreIsTheRawScore() {
        given(attempt(1), result("85"));

        assertThat(asStudent().countedScore()).isEqualByComparingTo("85.00");
    }

    @Test
    void aRetryKeepsItsWholeScore() {
        given(attempt(3), result("85"));

        assertThat(asStudent().countedScore()).isEqualByComparingTo("85.00");
    }

    @Test
    void aZeroScoreCountsAsZero() {
        given(attempt(2), result("0"));

        assertThat(asStudent().countedScore()).isEqualByComparingTo("0.00");
    }

    // --- No counted score --------------------------------------------------------------------------

    @Test
    void aPendingAttemptHasNoCountedScore() {
        AttemptEntity pending = attempt(2);
        pending.setStatus(AttemptStatus.SUBMITTED);
        given(pending, null);

        assertThat(asStudent().countedScore()).isNull();
    }

    @Test
    void aResultWithoutScoreHasNoCountedScore() {
        given(attempt(2), result(null));

        assertThat(asStudent().countedScore()).isNull();
    }

    @Test
    void anExceptionalClosureHasNoCountedScore() {
        AttemptEntity expired = attempt(2);
        expired.setClosureReason("TIMEOUT");
        given(expired, result("40"));

        assertThat(asStudent().countedScore()).isNull();
    }

    // --- Visibility --------------------------------------------------------------------------------

    @Test
    void aStudentDoesNotSeeTheCountedScoreWhileTheManualGradeIsPending() {
        AttemptEntity manual = attempt(2);
        manual.setStatus(AttemptStatus.PENDING_MANUAL);
        given(manual, result("90"));

        AttemptResultResponse response = asStudent();

        assertThat(response.score()).isNull();
        assertThat(response.countedScore()).isNull();
    }

    @Test
    void aStudentDoesNotSeeTheCountedScoreBeforeTheChallengeCloses() {
        ChallengeVersionEntity hidden = ChallengeVersionEntity.builder().id(VERSION_ID)
                .resultsVisibility(ResultsVisibility.AFTER_CLOSE)
                .dueDate(LocalDateTime.ofInstant(NOW.plus(Duration.ofHours(2)), ZoneOffset.UTC))
                .build();
        given(attempt(2), result("90"), hidden);

        AttemptResultResponse response = asStudent();

        assertThat(response.score()).isNull();
        assertThat(response.countedScore()).isNull();
    }

    @Test
    void aStudentSeesTheCountedScoreOnceTheChallengeClosed() {
        ChallengeVersionEntity closed = ChallengeVersionEntity.builder().id(VERSION_ID)
                .resultsVisibility(ResultsVisibility.AFTER_CLOSE)
                .dueDate(LocalDateTime.ofInstant(NOW.minus(Duration.ofHours(6)), ZoneOffset.UTC))
                .build();
        given(attempt(2), result("90"), closed);

        assertThat(asStudent().countedScore()).isEqualByComparingTo("90.00");
    }

    @Test
    void aProfessorSeesTheCountedScoreThatIsStillHiddenFromTheStudent() {
        AttemptEntity manual = attempt(2);
        manual.setStatus(AttemptStatus.PENDING_MANUAL);
        given(manual, result("90"));

        AttemptResultResponse response = service.getResult(CHALLENGE_ID, ATTEMPT_ID, PROFESSOR_ID, TestOrganizations.TEST_ORGANIZATION, false, true);

        assertThat(response.countedScore()).isEqualByComparingTo("90.00");
    }

    @Test
    void anAdminSeesTheCountedScore() {
        given(attempt(3), result("90"));

        AttemptResultResponse response = service.getResult(CHALLENGE_ID, ATTEMPT_ID, ADMIN_ID, TestOrganizations.TEST_ORGANIZATION, false, false);

        assertThat(response.countedScore()).isEqualByComparingTo("90.00");
    }
}
