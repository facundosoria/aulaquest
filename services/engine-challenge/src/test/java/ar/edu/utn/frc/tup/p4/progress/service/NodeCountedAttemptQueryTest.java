package ar.edu.utn.frc.tup.p4.progress.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import ar.edu.utn.frc.tup.p4.TestOrganizations;

import ar.edu.utn.frc.tup.p4.progress.builder.AttemptEntityTestDataBuilder;
import ar.edu.utn.frc.tup.p4.progress.builder.AttemptResultEntityTestDataBuilder;
import ar.edu.utn.frc.tup.p4.shared.api.progress.NodeCountedAttemptResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CountedAttempt;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.NodeAttemptState;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ResultsVisibility;
import ar.edu.utn.frc.tup.p4.progress.ProgressParametersFixtures;
import ar.edu.utn.frc.tup.p4.shared.error.CourseAccessDeniedException;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParametersProvider;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.mockito.junit.jupiter.MockitoExtension;

/** Verifies the attempt that represents a roadmap node (#316). */
@ExtendWith(MockitoExtension.class)
class NodeCountedAttemptQueryTest {
    private static final UUID STUDENT_ID = UUID.randomUUID();
    private static final UUID PROFESSOR_ID = UUID.randomUUID();
    private static final UUID COURSE_ID = UUID.randomUUID();
    private static final UUID NODE_ID = UUID.randomUUID();
    private static final UUID OTHER_NODE_ID = UUID.randomUUID();
    private static final UUID CHALLENGE_ID = UUID.randomUUID();
    private static final UUID VERSION_ID = UUID.randomUUID();
    private static final List<String> STUDENT = List.of("ROLE_STUDENT");
    private static final List<String> PROFESSOR = List.of("ROLE_PROFESSOR");

    @Mock
    private AttemptRepository attempts;
    @Mock
    private AttemptResultRepository results;
    @Mock
    private ChallengeVersionRepository versions;
    @Mock
    private ChallengeRepository challenges;
    @Mock
    private ProgressAccessPolicy accessPolicy;
    @Mock
    private CourseParametersProvider courseParameters;
    @Mock
    private PlatformTransactionManager transactionManager;

    private NodeCountedAttemptQuery query;
    private Integer currentRetries = 2;
    private final List<AttemptEntity> stored = new ArrayList<>();
    private final List<AttemptResultEntity> storedResults = new ArrayList<>();

    @BeforeEach
    void setUp() {
        lenient().when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        query = queryWith(Clock.systemUTC());
        // Only a challenge without a NORMAL attempt reads the prospective cohort ceiling.
        lenient().when(courseParameters.forCourse(COURSE_ID, TestOrganizations.TEST_ORGANIZATION))
                .thenReturn(ProgressParametersFixtures.cohort(10));
        lenient().when(accessPolicy.resolveStudent(STUDENT_ID, STUDENT, TestOrganizations.TEST_ORGANIZATION, COURSE_ID, null)).thenReturn(STUDENT_ID);
        lenient().when(attempts.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdOrderByAttemptNumberAsc(TestOrganizations.TEST_ORGANIZATION,
                STUDENT_ID, CHALLENGE_ID, COURSE_ID)).thenReturn(stored);
        lenient().when(results.findByAttemptIdIn(any())).thenReturn(storedResults);
        lenient().when(versions.findAllById(any())).thenReturn(List.of(pinned()));
        currentVersion(CountedAttempt.BEST, 2);
    }

    private NodeCountedAttemptQuery queryWith(Clock clock) {
        return new NodeCountedAttemptQuery(attempts, results, versions, challenges, accessPolicy,
                new ChallengeScoreResolver(new ProgressResultVisibility(versions, clock)),
                courseParameters, new ProgressTransactions(transactionManager), clock);
    }

    // --- Fixtures ----------------------------------------------------------------------------

    private void currentVersion(CountedAttempt rule, Integer retries) {
        currentRetries = retries;
        lenient().when(versions.findCurrentVersionsOf(List.of(CHALLENGE_ID))).thenReturn(List.of(
                ChallengeVersionEntity.builder().id(VERSION_ID).challengeId(CHALLENGE_ID)
                        .countedAttempt(rule).retries(retries).build()));
    }

    private static ChallengeVersionEntity pinned() {
        return ChallengeVersionEntity.builder().id(VERSION_ID).build();
    }

    private AttemptEntity attempt(int number, AttemptStatus status, UUID nodeId) {
        AttemptEntity attempt = AttemptEntityTestDataBuilder.anAttempt()
                .withChallengeId(CHALLENGE_ID)
                .withChallengeVersionId(VERSION_ID)
                .withStudentId(STUDENT_ID)
                .withAttemptNumber(number)
                .withEffectiveRetries(currentRetries)
                .withStatus(status)
                .withCompletedAt(LocalDateTime.of(2026, 10, 10, 10, 0).plusDays(number))
                .build();
        attempt.setNodeId(nodeId);
        stored.add(attempt);
        return attempt;
    }

    private void passed(AttemptEntity attempt, String score) {
        storedResults.add(AttemptResultEntityTestDataBuilder.anAttemptResult()
                .withAttemptId(attempt.getId()).asPassed(score).build());
    }

    private void failed(AttemptEntity attempt, String score) {
        storedResults.add(AttemptResultEntityTestDataBuilder.anAttemptResult()
                .withAttemptId(attempt.getId()).asFailed(score).build());
    }

    private NodeCountedAttemptResponse readAsStudent() {
        return query.read(STUDENT_ID, STUDENT, TestOrganizations.TEST_ORGANIZATION, COURSE_ID, NODE_ID, CHALLENGE_ID, null);
    }

    // --- Counted attempt by rule -------------------------------------------------------------

    @Test
    void provisioningDoesNotSpendBudgetUntilActivated() {
        AttemptEntity pending = attempt(1, AttemptStatus.PROVISIONING, NODE_ID);
        pending.setCountsTowardBudget(false);
        assertThat(readAsStudent().attemptsUsed()).isZero();
        assertThat(readAsStudent().attemptsLeft()).isEqualTo(3);
        pending.setStatus(AttemptStatus.STARTED);
        pending.setCountsTowardBudget(true);
        assertThat(readAsStudent().attemptsUsed()).isEqualTo(1);
        assertThat(readAsStudent().attemptsLeft()).isEqualTo(2);
    }

    @Test
    void bestCountsTheHighestResultOfTheNode() {
        AttemptEntity low = attempt(1, AttemptStatus.COMPLETED, NODE_ID);
        AttemptEntity high = attempt(2, AttemptStatus.COMPLETED, NODE_ID);
        failed(low, "40.00");
        passed(high, "90.00");

        NodeCountedAttemptResponse node = readAsStudent();

        assertThat(node.state()).isEqualTo(NodeAttemptState.COUNTED);
        assertThat(node.countedAttemptId()).isEqualTo(high.getId());
        assertThat(node.countedScore()).isEqualByComparingTo("90.00");
        assertThat(node.verdict()).isEqualTo(AcademicResultStatus.PASSED);
        assertThat(node.countedAttemptRule()).isEqualTo(CountedAttempt.BEST);
    }

    @Test
    void lastCountsTheLatestClosedAttemptOfTheNode() {
        currentVersion(CountedAttempt.LAST, 2);
        AttemptEntity first = attempt(1, AttemptStatus.COMPLETED, NODE_ID);
        AttemptEntity second = attempt(2, AttemptStatus.COMPLETED, NODE_ID);
        passed(first, "95.00");
        failed(second, "50.00");

        NodeCountedAttemptResponse node = readAsStudent();

        assertThat(node.countedAttemptId()).isEqualTo(second.getId());
        assertThat(node.verdict()).isEqualTo(AcademicResultStatus.FAILED);
        assertThat(node.countedAttemptRule()).isEqualTo(CountedAttempt.LAST);
    }

    @Test
    void firstPassedCountsTheFirstApprovedAttemptOfTheNode() {
        currentVersion(CountedAttempt.FIRST_PASSED, 3);
        AttemptEntity failedFirst = attempt(1, AttemptStatus.COMPLETED, NODE_ID);
        AttemptEntity firstPass = attempt(2, AttemptStatus.COMPLETED, NODE_ID);
        AttemptEntity laterPass = attempt(3, AttemptStatus.COMPLETED, NODE_ID);
        failed(failedFirst, "30.00");
        passed(firstPass, "70.00");
        passed(laterPass, "99.00");

        NodeCountedAttemptResponse node = readAsStudent();

        assertThat(node.countedAttemptId()).isEqualTo(firstPass.getId());
        assertThat(node.countedAttemptRule()).isEqualTo(CountedAttempt.FIRST_PASSED);
    }

    @Test
    void aVersionWithoutRuleCountsTheBestAttempt() {
        currentVersion(null, 2);
        AttemptEntity first = attempt(1, AttemptStatus.COMPLETED, NODE_ID);
        AttemptEntity second = attempt(2, AttemptStatus.COMPLETED, NODE_ID);
        passed(first, "88.00");
        passed(second, "61.00");

        NodeCountedAttemptResponse node = readAsStudent();

        assertThat(node.countedAttemptId()).isEqualTo(first.getId());
        assertThat(node.countedAttemptRule()).isEqualTo(CountedAttempt.BEST);
    }

    @Test
    void theAnswerNamesTheNodeItWasAskedFor() {
        passed(attempt(1, AttemptStatus.COMPLETED, NODE_ID), "80.00");

        NodeCountedAttemptResponse node = readAsStudent();

        assertThat(node.studentId()).isEqualTo(STUDENT_ID);
        assertThat(node.courseId()).isEqualTo(COURSE_ID);
        assertThat(node.nodeId()).isEqualTo(NODE_ID);
        assertThat(node.challengeId()).isEqualTo(CHALLENGE_ID);
    }

    // --- Node scoping ------------------------------------------------------------------------

    @Test
    void aChallengeInTwoNodesIsResolvedPerNode() {
        AttemptEntity here = attempt(1, AttemptStatus.COMPLETED, NODE_ID);
        AttemptEntity elsewhere = attempt(2, AttemptStatus.COMPLETED, OTHER_NODE_ID);
        passed(here, "60.00");
        passed(elsewhere, "100.00");

        NodeCountedAttemptResponse node = readAsStudent();

        assertThat(node.countedAttemptId()).isEqualTo(here.getId());
        assertThat(node.countedScore()).isEqualByComparingTo("60.00");
    }

    @Test
    void attemptsOfAnotherNodeOnlyLeaveNoAttemptsHere() {
        passed(attempt(1, AttemptStatus.COMPLETED, OTHER_NODE_ID), "100.00");

        NodeCountedAttemptResponse node = readAsStudent();

        assertThat(node.state()).isEqualTo(NodeAttemptState.NO_ATTEMPTS);
        assertThat(node.countedAttemptId()).isNull();
    }

    @Test
    void theRetryBudgetCountsTheAttemptsOfEveryNode() {
        attempt(1, AttemptStatus.COMPLETED, NODE_ID);
        attempt(2, AttemptStatus.COMPLETED, OTHER_NODE_ID);

        NodeCountedAttemptResponse node = readAsStudent();

        assertThat(node.attemptsUsed()).isEqualTo(2);
        assertThat(node.attemptsLeft()).isEqualTo(1);
    }

    @Test
    void anActivatedLlmAttemptAppearsInTheUsedCounterWithoutSpendingTheNormalRetryBudget() {
        currentVersion(CountedAttempt.BEST, 0);
        AttemptEntity noLifeAttempt = attempt(1, AttemptStatus.COMPLETED, NODE_ID);
        noLifeAttempt.setCategory(ChallengeCategory.LLM);

        NodeCountedAttemptResponse node = readAsStudent();

        assertThat(node.attemptsUsed()).isEqualTo(1);
        assertThat(node.attemptsLeft()).isEqualTo(1);
        assertThat(node.state()).isEqualTo(NodeAttemptState.NO_RESULT);
    }

    @Test
    void aPassedLlmAttemptIsTheCountedAttemptWithoutSpendingTheBudget() {
        currentVersion(CountedAttempt.BEST, 0);
        AttemptEntity llm = attempt(1, AttemptStatus.COMPLETED, NODE_ID);
        llm.setCategory(ChallengeCategory.LLM);
        llm.setAttemptNumber(null);
        passed(llm, "85.00");

        NodeCountedAttemptResponse node = readAsStudent();

        assertThat(node.state()).isEqualTo(NodeAttemptState.COUNTED);
        assertThat(node.countedAttemptId()).isEqualTo(llm.getId());
        assertThat(node.attemptsUsed()).isEqualTo(1);
        assertThat(node.attemptsLeft()).isEqualTo(1);
    }

    @Test
    void theBestRuleComparesAnLlmAttemptWithANormalOne() {
        currentVersion(CountedAttempt.BEST, 2);
        AttemptEntity normal = attempt(1, AttemptStatus.COMPLETED, NODE_ID);
        passed(normal, "60.00");
        AttemptEntity llm = attempt(2, AttemptStatus.COMPLETED, NODE_ID);
        llm.setCategory(ChallengeCategory.LLM);
        llm.setAttemptNumber(null);
        passed(llm, "85.00");

        NodeCountedAttemptResponse node = readAsStudent();

        assertThat(node.countedAttemptId()).isEqualTo(llm.getId());
        assertThat(node.attemptsUsed()).isEqualTo(2);
    }

    @Test
    void theLastRulePlacesAnUnnumberedLlmAttemptByWhenItEnded() {
        currentVersion(CountedAttempt.LAST, 2);
        AttemptEntity llm = attempt(1, AttemptStatus.COMPLETED, NODE_ID);
        llm.setCategory(ChallengeCategory.LLM);
        llm.setAttemptNumber(null);
        passed(llm, "90.00");
        AttemptEntity normal = attempt(2, AttemptStatus.COMPLETED, NODE_ID);
        passed(normal, "60.00");

        NodeCountedAttemptResponse node = readAsStudent();

        assertThat(node.countedAttemptId()).isEqualTo(normal.getId());
    }

    @Test
    void aPassedRecoveryAttemptNeverBecomesTheCountedAttempt() {
        currentVersion(CountedAttempt.BEST, 0);
        AttemptEntity recovery = attempt(1, AttemptStatus.COMPLETED, NODE_ID);
        recovery.setCategory(ChallengeCategory.RECOVERY);
        passed(recovery, "100.00");

        NodeCountedAttemptResponse node = readAsStudent();

        assertThat(node.countedAttemptId()).isNull();
        assertThat(node.state()).isNotEqualTo(NodeAttemptState.COUNTED);
    }

    @Test
    void aLifePaidAttemptPastTheRetryBudgetStillCountsAndKeepsAttemptsLeftAtZero() {
        passed(attempt(1, AttemptStatus.COMPLETED, NODE_ID), "40.00");
        passed(attempt(2, AttemptStatus.COMPLETED, NODE_ID), "50.00");
        passed(attempt(3, AttemptStatus.COMPLETED, NODE_ID), "60.00");
        AttemptEntity paid = attempt(4, AttemptStatus.COMPLETED, NODE_ID);
        passed(paid, "90.00");

        NodeCountedAttemptResponse node = readAsStudent();

        assertThat(node.state()).isEqualTo(NodeAttemptState.COUNTED);
        assertThat(node.countedAttemptId()).isEqualTo(paid.getId());
        assertThat(node.attemptsUsed()).isEqualTo(4);
        assertThat(node.attemptsLeft()).isZero();
    }

    @Test
    void deletedAttemptsAreIgnored() {
        AttemptEntity deleted = attempt(1, AttemptStatus.COMPLETED, NODE_ID);
        deleted.setDeletedAt(LocalDateTime.of(2026, 10, 12, 9, 0));
        passed(deleted, "100.00");

        NodeCountedAttemptResponse node = readAsStudent();

        assertThat(node.state()).isEqualTo(NodeAttemptState.NO_ATTEMPTS);
        assertThat(node.attemptsUsed()).isZero();
    }

    // --- States without a counted attempt ----------------------------------------------------

    @Test
    void noAttemptsAtAllAnswersNoAttempts() {
        NodeCountedAttemptResponse node = readAsStudent();

        assertThat(node.state()).isEqualTo(NodeAttemptState.NO_ATTEMPTS);
        assertThat(node.countedAttemptId()).isNull();
        assertThat(node.countedScore()).isNull();
        assertThat(node.verdict()).isNull();
        verify(results, never()).findByAttemptIdIn(any());
    }

    @Test
    void historicalAttemptsWithoutNodeAnswerNoHistoricalReference() {
        passed(attempt(1, AttemptStatus.COMPLETED, null), "85.00");

        NodeCountedAttemptResponse node = readAsStudent();

        assertThat(node.state()).isEqualTo(NodeAttemptState.NO_HISTORICAL_REFERENCE);
        assertThat(node.countedAttemptId()).isNull();
    }

    @Test
    void anAttemptOfTheNodeWinsOverAHistoricalOne() {
        attempt(1, AttemptStatus.COMPLETED, null);
        AttemptEntity current = attempt(2, AttemptStatus.COMPLETED, NODE_ID);
        passed(current, "75.00");

        NodeCountedAttemptResponse node = readAsStudent();

        assertThat(node.state()).isEqualTo(NodeAttemptState.COUNTED);
        assertThat(node.countedAttemptId()).isEqualTo(current.getId());
    }

    @Test
    void anOpenAttemptAnswersInProgress() {
        attempt(1, AttemptStatus.STARTED, NODE_ID);

        assertThat(readAsStudent().state()).isEqualTo(NodeAttemptState.IN_PROGRESS);
    }

    @Test
    void aProvisioningAttemptAnswersInProgress() {
        attempt(1, AttemptStatus.PROVISIONING, NODE_ID);

        assertThat(readAsStudent().state()).isEqualTo(NodeAttemptState.IN_PROGRESS);
    }

    @Test
    void aSubmittedAttemptAnswersPendingCorrection() {
        attempt(1, AttemptStatus.SUBMITTED, NODE_ID);

        assertThat(readAsStudent().state()).isEqualTo(NodeAttemptState.PENDING_CORRECTION);
    }

    @Test
    void aManualGradeInProgressHidesThePreliminaryResultFromTheStudent() {
        AttemptEntity pending = attempt(1, AttemptStatus.PENDING_MANUAL, NODE_ID);
        passed(pending, "100.00");

        NodeCountedAttemptResponse node = readAsStudent();

        assertThat(node.state()).isEqualTo(NodeAttemptState.PENDING_CORRECTION);
        assertThat(node.countedScore()).isNull();
    }

    @Test
    void anExpiredAttemptWithoutResultAnswersNoResult() {
        AttemptEntity expired = attempt(1, AttemptStatus.FAILED, NODE_ID);
        expired.setClosureReason("EXPIRED");

        assertThat(readAsStudent().state()).isEqualTo(NodeAttemptState.NO_RESULT);
    }

    @Test
    void aCountedAttemptStaysCountedWhileANewOneIsOpen() {
        AttemptEntity graded = attempt(1, AttemptStatus.COMPLETED, NODE_ID);
        attempt(2, AttemptStatus.STARTED, NODE_ID);
        passed(graded, "72.00");

        NodeCountedAttemptResponse node = readAsStudent();

        assertThat(node.state()).isEqualTo(NodeAttemptState.COUNTED);
        assertThat(node.countedAttemptId()).isEqualTo(graded.getId());
    }

    // --- Attempts left -----------------------------------------------------------------------

    @Test
    void attemptsLeftFollowTheRetriesOfTheCurrentVersion() {
        currentVersion(CountedAttempt.BEST, 3);
        attempt(1, AttemptStatus.COMPLETED, NODE_ID);

        NodeCountedAttemptResponse node = readAsStudent();

        assertThat(node.attemptsUsed()).isEqualTo(1);
        assertThat(node.attemptsLeft()).isEqualTo(3);
    }

    @Test
    void anExhaustedBudgetAnswersZeroAttemptsLeft() {
        currentVersion(CountedAttempt.BEST, 0);
        passed(attempt(1, AttemptStatus.COMPLETED, NODE_ID), "40.00");

        assertThat(readAsStudent().attemptsLeft()).isZero();
    }

    @Test
    void recoveryAttemptsDoNotSpendTheBudget() {
        currentVersion(CountedAttempt.BEST, 1);
        attempt(1, AttemptStatus.COMPLETED, NODE_ID);
        attempt(2, AttemptStatus.COMPLETED, NODE_ID).setCategory(ChallengeCategory.RECOVERY);

        NodeCountedAttemptResponse node = readAsStudent();

        assertThat(node.attemptsUsed()).isEqualTo(1);
        assertThat(node.attemptsLeft()).isEqualTo(1);
    }

    @Test
    void aChallengeWithoutCurrentVersionStillAnswers() {
        when(versions.findCurrentVersionsOf(List.of(CHALLENGE_ID))).thenReturn(List.of());

        NodeCountedAttemptResponse node = readAsStudent();

        assertThat(node.countedAttemptRule()).isEqualTo(CountedAttempt.BEST);
        assertThat(node.attemptsLeft()).isEqualTo(1);
    }

    // --- Access --------------------------------------------------------------------------------

    @Test
    void aProfessorReadsTheStudentTheyAskFor() {
        when(accessPolicy.resolveStudent(PROFESSOR_ID, PROFESSOR, TestOrganizations.TEST_ORGANIZATION, COURSE_ID, STUDENT_ID)).thenReturn(STUDENT_ID);
        passed(attempt(1, AttemptStatus.COMPLETED, NODE_ID), "77.00");

        NodeCountedAttemptResponse node = query.read(PROFESSOR_ID, PROFESSOR, TestOrganizations.TEST_ORGANIZATION, COURSE_ID, NODE_ID, CHALLENGE_ID,
                STUDENT_ID);

        assertThat(node.studentId()).isEqualTo(STUDENT_ID);
        assertThat(node.state()).isEqualTo(NodeAttemptState.COUNTED);
        assertThat(node.countedScore()).isEqualByComparingTo("77.00");
    }

    @Test
    void aPreliminaryManualResultCountsForNobodyNotEvenTheProfessor() {
        when(accessPolicy.resolveStudent(PROFESSOR_ID, PROFESSOR, TestOrganizations.TEST_ORGANIZATION, COURSE_ID, STUDENT_ID)).thenReturn(STUDENT_ID);
        passed(attempt(1, AttemptStatus.PENDING_MANUAL, NODE_ID), "77.00");

        NodeCountedAttemptResponse node = query.read(PROFESSOR_ID, PROFESSOR, TestOrganizations.TEST_ORGANIZATION, COURSE_ID, NODE_ID, CHALLENGE_ID,
                STUDENT_ID);

        assertThat(node.state()).isEqualTo(NodeAttemptState.PENDING_CORRECTION);
        assertThat(node.countedAttemptId()).isNull();
    }

    @Test
    void aDeniedRequesterReadsNothing() {
        UUID stranger = UUID.randomUUID();
        when(accessPolicy.resolveStudent(stranger, PROFESSOR, TestOrganizations.TEST_ORGANIZATION, COURSE_ID, STUDENT_ID))
                .thenThrow(new CourseAccessDeniedException("not assigned"));

        assertThatThrownBy(() -> query.read(stranger, PROFESSOR, TestOrganizations.TEST_ORGANIZATION, COURSE_ID, NODE_ID, CHALLENGE_ID, STUDENT_ID))
                .isInstanceOf(CourseAccessDeniedException.class);
        verify(attempts, never()).findByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdOrderByAttemptNumberAsc(any(), any(), any(), any());
    }

    // --- Top of the score scale (front issue #2374: the card showed «80/10») ------------------

    private static final UUID OLD_VERSION_ID = UUID.randomUUID();

    private void currentMaxScore(Integer maxScore) {
        lenient().when(versions.findCurrentVersionsOf(List.of(CHALLENGE_ID))).thenReturn(List.of(
                ChallengeVersionEntity.builder().id(VERSION_ID).challengeId(CHALLENGE_ID)
                        .countedAttempt(CountedAttempt.BEST).retries(currentRetries).maxScore(maxScore).build()));
    }

    private void pinnedMaxScores(ChallengeVersionEntity... graded) {
        lenient().when(versions.findAllById(any())).thenReturn(List.of(graded));
    }

    private static ChallengeVersionEntity graded(UUID versionId, Integer maxScore) {
        return ChallengeVersionEntity.builder().id(versionId).maxScore(maxScore).build();
    }

    @Test
    void aCountedScoreIsOutOf100WhenNoVersionSetsTheScale() {
        passed(attempt(1, AttemptStatus.COMPLETED, NODE_ID), "80.00");

        NodeCountedAttemptResponse node = readAsStudent();

        assertThat(node.countedScore()).isEqualByComparingTo("80.00");
        assertThat(node.maxScore()).isEqualTo(100);
    }

    @Test
    void aCountedScoreIsOutOfTheScaleOfTheVersionItWasGradedWith() {
        pinnedMaxScores(graded(VERSION_ID, 50));
        passed(attempt(1, AttemptStatus.COMPLETED, NODE_ID), "45.00");

        NodeCountedAttemptResponse node = readAsStudent();

        assertThat(node.state()).isEqualTo(NodeAttemptState.COUNTED);
        assertThat(node.maxScore()).isEqualTo(50);
    }

    @Test
    void anAcademicEditOfTheScaleDoesNotChangeTheScaleOfAnOldCountedScore() {
        currentMaxScore(200);
        AttemptEntity old = attempt(1, AttemptStatus.COMPLETED, NODE_ID);
        old.setChallengeVersionId(OLD_VERSION_ID);
        pinnedMaxScores(graded(OLD_VERSION_ID, 10), graded(VERSION_ID, 200));
        passed(old, "8.00");

        NodeCountedAttemptResponse node = readAsStudent();

        assertThat(node.countedAttemptId()).isEqualTo(old.getId());
        assertThat(node.maxScore()).isEqualTo(10);
    }

    @Test
    void theScaleFollowsTheAttemptThatCountsUnderTheRule() {
        AttemptEntity first = attempt(1, AttemptStatus.COMPLETED, NODE_ID);
        first.setChallengeVersionId(OLD_VERSION_ID);
        AttemptEntity second = attempt(2, AttemptStatus.COMPLETED, NODE_ID);
        pinnedMaxScores(graded(OLD_VERSION_ID, 10), graded(VERSION_ID, 100));
        failed(first, "4.00");
        passed(second, "90.00");

        NodeCountedAttemptResponse node = readAsStudent();

        assertThat(node.countedAttemptId()).isEqualTo(second.getId());
        assertThat(node.maxScore()).isEqualTo(100);
    }

    @Test
    void anAttemptGradedBeforeTheScaleExistedIsOutOf100WhateverTheCurrentScale() {
        currentMaxScore(40);
        AttemptEntity legacy = attempt(1, AttemptStatus.COMPLETED, NODE_ID);
        legacy.setChallengeVersionId(OLD_VERSION_ID);
        pinnedMaxScores(graded(OLD_VERSION_ID, null), graded(VERSION_ID, 40));
        passed(legacy, "80.00");

        NodeCountedAttemptResponse node = readAsStudent();

        assertThat(node.countedAttemptId()).isEqualTo(legacy.getId());
        assertThat(node.maxScore()).isEqualTo(100);
    }

    @Test
    void aLegacyCountedAttemptIsOutOf100EvenWhenTheCurrentScaleIsLarger() {
        currentMaxScore(500);
        AttemptEntity legacy = attempt(1, AttemptStatus.COMPLETED, NODE_ID);
        legacy.setChallengeVersionId(OLD_VERSION_ID);
        pinnedMaxScores(graded(OLD_VERSION_ID, null), graded(VERSION_ID, 500));
        passed(legacy, "95.00");

        assertThat(readAsStudent().maxScore()).isEqualTo(100);
    }

    @Test
    void theCurrentScaleOnlyAppliesWhenNoAttemptCounts() {
        currentMaxScore(40);
        AttemptEntity legacy = attempt(1, AttemptStatus.SUBMITTED, NODE_ID);
        legacy.setChallengeVersionId(OLD_VERSION_ID);
        pinnedMaxScores(graded(OLD_VERSION_ID, null), graded(VERSION_ID, 40));

        NodeCountedAttemptResponse node = readAsStudent();

        assertThat(node.countedAttemptId()).isNull();
        assertThat(node.maxScore()).isEqualTo(40);
    }

    @Test
    void aNodeWithoutAttemptsCarriesTheCurrentScale() {
        currentMaxScore(60);

        NodeCountedAttemptResponse node = readAsStudent();

        assertThat(node.state()).isEqualTo(NodeAttemptState.NO_ATTEMPTS);
        assertThat(node.countedScore()).isNull();
        assertThat(node.maxScore()).isEqualTo(60);
    }

    @Test
    void aNodeWithoutAttemptsOfAChallengeWithoutVersionIsOutOf100() {
        lenient().when(versions.findCurrentVersionsOf(List.of(CHALLENGE_ID))).thenReturn(List.of());

        assertThat(readAsStudent().maxScore()).isEqualTo(100);
    }

    @Test
    void aPendingCorrectionStillCarriesTheScale() {
        currentMaxScore(70);
        attempt(1, AttemptStatus.SUBMITTED, NODE_ID);

        NodeCountedAttemptResponse node = readAsStudent();

        assertThat(node.state()).isEqualTo(NodeAttemptState.PENDING_CORRECTION);
        assertThat(node.maxScore()).isEqualTo(70);
    }

    @Test
    void theGradedVersionsAreReadOnceForTheScale() {
        passed(attempt(1, AttemptStatus.COMPLETED, NODE_ID), "50.00");
        passed(attempt(2, AttemptStatus.COMPLETED, NODE_ID), "70.00");

        readAsStudent();

        verify(versions, times(1)).findAllById(any());
    }

    @Test
    void aRetriedNodeCountsTheRawScoreWithoutARetryPenalty() {
        pinnedMaxScores(graded(VERSION_ID, 100));
        failed(attempt(1, AttemptStatus.COMPLETED, NODE_ID), "40.00");
        passed(attempt(2, AttemptStatus.COMPLETED, NODE_ID), "90.00");

        NodeCountedAttemptResponse node = readAsStudent();

        assertThat(node.countedScore()).isEqualByComparingTo("90.00");
        assertThat(node.maxScore()).isEqualTo(100);
    }

    @Test
    void aNodeWithoutNormalAttemptsDoesNotReadPinnedVersions() {
        readAsStudent();

        verify(versions, never()).findAllById(any());
    }

    // --- Hidden exam results (RESULTS_HIDDEN and results_visible_at) -------------------------

    @Test
    void anOpenTheoreticalExamAnswersResultsHiddenWithItsEffectiveEnd() {
        LocalDateTime now = LocalDateTime.of(2026, 11, 20, 14, 0);
        LocalDateTime examEnd = now.plusMinutes(45);
        Clock fixedClock = Clock.fixed(now.toInstant(ZoneOffset.UTC), ZoneOffset.UTC);
        query = queryWith(fixedClock);

        AttemptEntity exam = attempt(1, AttemptStatus.COMPLETED, NODE_ID);
        exam.setExam(true);
        exam.setExpiresAt(examEnd);
        passed(exam, "85.00");

        NodeCountedAttemptResponse node = readAsStudent();

        assertThat(node.state()).isEqualTo(NodeAttemptState.RESULTS_HIDDEN);
        assertThat(node.countedAttemptId()).isNull();
        assertThat(node.countedScore()).isNull();
        assertThat(node.verdict()).isNull();
        assertThat(node.resultsVisibleAt()).isEqualTo(examEnd.toInstant(ZoneOffset.UTC));
    }

    @Test
    void theSameExamBecomesCountedOnceTheClockPassesItsClose() {
        LocalDateTime examEnd = LocalDateTime.of(2026, 11, 20, 14, 45);
        Clock afterClose = Clock.fixed(examEnd.plusMinutes(1).toInstant(ZoneOffset.UTC), ZoneOffset.UTC);
        query = queryWith(afterClose);

        AttemptEntity exam = attempt(1, AttemptStatus.COMPLETED, NODE_ID);
        exam.setExam(true);
        exam.setExpiresAt(examEnd);
        passed(exam, "85.00");

        NodeCountedAttemptResponse node = readAsStudent();

        assertThat(node.state()).isEqualTo(NodeAttemptState.COUNTED);
        assertThat(node.countedAttemptId()).isEqualTo(exam.getId());
        assertThat(node.countedScore()).isEqualByComparingTo("85.00");
        assertThat(node.verdict()).isEqualTo(AcademicResultStatus.PASSED);
        assertThat(node.resultsVisibleAt()).isNull();
    }

    @Test
    void pendingManualAnswersPendingCorrectionEvenWhenHidden() {
        LocalDateTime now = LocalDateTime.of(2026, 11, 20, 14, 0);
        Clock fixedClock = Clock.fixed(now.toInstant(ZoneOffset.UTC), ZoneOffset.UTC);
        query = queryWith(fixedClock);

        AttemptEntity manual = attempt(1, AttemptStatus.PENDING_MANUAL, NODE_ID);
        manual.setExam(true);
        manual.setExpiresAt(now.plusMinutes(45));
        passed(manual, "90.00");

        NodeCountedAttemptResponse node = readAsStudent();

        assertThat(node.state()).isEqualTo(NodeAttemptState.PENDING_CORRECTION);
        assertThat(node.countedAttemptId()).isNull();
        assertThat(node.resultsVisibleAt()).isNull();
    }

    @Test
    void aProfessorSeesCountedOnAnOpenExamWithoutResultsVisibleAt() {
        LocalDateTime now = LocalDateTime.of(2026, 11, 20, 14, 0);
        Clock fixedClock = Clock.fixed(now.toInstant(ZoneOffset.UTC), ZoneOffset.UTC);
        query = queryWith(fixedClock);
        when(accessPolicy.resolveStudent(PROFESSOR_ID, PROFESSOR, TestOrganizations.TEST_ORGANIZATION, COURSE_ID,
                STUDENT_ID)).thenReturn(STUDENT_ID);

        AttemptEntity exam = attempt(1, AttemptStatus.COMPLETED, NODE_ID);
        exam.setExam(true);
        exam.setExpiresAt(now.plusMinutes(45));
        passed(exam, "85.00");

        NodeCountedAttemptResponse node = query.read(PROFESSOR_ID, PROFESSOR, TestOrganizations.TEST_ORGANIZATION,
                COURSE_ID, NODE_ID, CHALLENGE_ID, STUDENT_ID);

        assertThat(node.state()).isEqualTo(NodeAttemptState.COUNTED);
        assertThat(node.countedAttemptId()).isEqualTo(exam.getId());
        assertThat(node.countedScore()).isEqualByComparingTo("85.00");
        assertThat(node.resultsVisibleAt()).isNull();
    }

    @Test
    void multipleHiddenAttemptsReportTheEarliestVisibilityInstant() {
        LocalDateTime now = LocalDateTime.of(2026, 11, 20, 14, 0);
        LocalDateTime earlierEnd = now.plusMinutes(20);
        LocalDateTime laterEnd = now.plusMinutes(50);
        Clock fixedClock = Clock.fixed(now.toInstant(ZoneOffset.UTC), ZoneOffset.UTC);
        query = queryWith(fixedClock);

        AttemptEntity first = attempt(1, AttemptStatus.COMPLETED, NODE_ID);
        first.setExam(true);
        first.setExpiresAt(laterEnd);
        passed(first, "70.00");

        AttemptEntity second = attempt(2, AttemptStatus.COMPLETED, NODE_ID);
        second.setExam(true);
        second.setExpiresAt(earlierEnd);
        passed(second, "90.00");

        NodeCountedAttemptResponse node = readAsStudent();

        assertThat(node.state()).isEqualTo(NodeAttemptState.RESULTS_HIDDEN);
        assertThat(node.resultsVisibleAt()).isEqualTo(Instant.from(earlierEnd.toInstant(ZoneOffset.UTC)));
    }

    @Test
    void aManuallyPublishedOpenExamAnswersCountedWithScore() {
        LocalDateTime now = LocalDateTime.of(2026, 11, 20, 14, 0);
        Clock fixedClock = Clock.fixed(now.toInstant(ZoneOffset.UTC), ZoneOffset.UTC);
        query = queryWith(fixedClock);

        AttemptEntity exam = attempt(1, AttemptStatus.COMPLETED, NODE_ID);
        exam.setExam(true);
        exam.setExpiresAt(now.plusMinutes(45));
        exam.setResultsPublishedAt(now.toInstant(ZoneOffset.UTC));
        passed(exam, "88.00");

        NodeCountedAttemptResponse node = readAsStudent();

        assertThat(node.state()).isEqualTo(NodeAttemptState.COUNTED);
        assertThat(node.countedAttemptId()).isEqualTo(exam.getId());
        assertThat(node.countedScore()).isEqualByComparingTo("88.00");
        assertThat(node.verdict()).isEqualTo(AcademicResultStatus.PASSED);
        assertThat(node.resultsVisibleAt()).isNull();
    }

    @Test
    void anOpenExamWithImmediateResultsVisibilityAnswersCountedWithScore() {
        LocalDateTime now = LocalDateTime.of(2026, 11, 20, 14, 0);
        Clock fixedClock = Clock.fixed(now.toInstant(ZoneOffset.UTC), ZoneOffset.UTC);
        query = queryWith(fixedClock);
        pinnedMaxScores(ChallengeVersionEntity.builder()
                .id(VERSION_ID)
                .resultsVisibility(ResultsVisibility.IMMEDIATE)
                .build());

        AttemptEntity exam = attempt(1, AttemptStatus.COMPLETED, NODE_ID);
        exam.setExam(true);
        exam.setExpiresAt(now.plusMinutes(45));
        passed(exam, "91.00");

        NodeCountedAttemptResponse node = readAsStudent();

        assertThat(node.state()).isEqualTo(NodeAttemptState.COUNTED);
        assertThat(node.countedAttemptId()).isEqualTo(exam.getId());
        assertThat(node.countedScore()).isEqualByComparingTo("91.00");
        assertThat(node.verdict()).isEqualTo(AcademicResultStatus.PASSED);
        assertThat(node.resultsVisibleAt()).isNull();
    }
}
