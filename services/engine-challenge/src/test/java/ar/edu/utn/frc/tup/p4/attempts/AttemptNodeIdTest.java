package ar.edu.utn.frc.tup.p4.attempts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptAcademicFrameQuery;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptExpirationProperties;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptQueryService;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptFeedbackSummaryResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptResultResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptReviewResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.FeedbackState;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ResultsVisibility;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.RewardSuppressionReason;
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
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** The roadmap node of a single attempt, so the review can resolve the counted attempt (#316). */
@ExtendWith(MockitoExtension.class)
class AttemptNodeIdTest {
    private static final UUID ATTEMPT_ID = UUID.randomUUID();
    private static final UUID CHALLENGE_ID = UUID.randomUUID();
    private static final UUID VERSION_ID = UUID.randomUUID();
    private static final UUID NODE_ID = UUID.randomUUID();
    private static final UUID STUDENT_ID = UUID.randomUUID();
    private static final UUID PROFESSOR_ID = UUID.randomUUID();
    private static final UUID ADMIN_ID = UUID.randomUUID();
    private static final UUID COURSE_ID = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2026-10-20T12:00:00Z");
    private static final LocalDateTime AT = LocalDateTime.parse("2026-10-20T09:00:00");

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

    private final ObjectMapper mapper = new ObjectMapper();
    private AttemptQueryService service;

    @BeforeEach
    void setUp() {
        service = new AttemptQueryService(attempts, results, criterionScores, courseAccess,
                Clock.fixed(NOW, ZoneOffset.UTC), challenges, new AttemptExpirationProperties(24, 72), versions,
                academicFrame, null);
        lenient().when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.of(
                ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(CHALLENGE_ID).type(ChallengeType.PRACTICAL).build()));
        lenient().when(courseAccess.belongsToProfessor(PROFESSOR_ID, COURSE_ID, TestOrganizations.TEST_ORGANIZATION)).thenReturn(true);
        lenient().when(versions.findById(VERSION_ID)).thenReturn(Optional.of(
                ChallengeVersionEntity.builder().id(VERSION_ID).build()));
    }

    private static AttemptEntity attempt(UUID nodeId, AttemptStatus status) {
        return AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(ATTEMPT_ID)
                .challengeId(CHALLENGE_ID)
                .challengeVersionId(VERSION_ID)
                .studentId(STUDENT_ID)
                .courseId(COURSE_ID)
                .nodeId(nodeId)
                .attemptNumber(1)
                .category(ChallengeCategory.NORMAL)
                .status(status)
                .startedAt(AT)
                .build();
    }

    private static AttemptResultEntity graded() {
        return AttemptResultEntity.builder()
                .id(UUID.randomUUID())
                .attemptId(ATTEMPT_ID)
                .score(new BigDecimal("70"))
                .status(AcademicResultStatus.PASSED)
                .idempotencyKey(ATTEMPT_ID.toString())
                .createdBy(STUDENT_ID)
                .build();
    }

    private void given(AttemptEntity attempt, AttemptResultEntity result) {
        when(attempts.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(results.findByAttemptId(ATTEMPT_ID)).thenReturn(Optional.ofNullable(result));
    }

    private AttemptResultResponse asStudent() {
        return service.getResult(CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);
    }

    private static AttemptResultResponse response(UUID nodeId) {
        return new AttemptResultResponse(ATTEMPT_ID, CHALLENGE_ID, STUDENT_ID, COURSE_ID, 1,
                ChallengeCategory.NORMAL, AttemptStatus.COMPLETED, AT, AT, AT, 600L, new BigDecimal("70.00"),
                AcademicResultStatus.PASSED, null, null, null, null, null, null, null,
                null, null, null, new BigDecimal("70.00"), nodeId, null, List.of(), null, null, List.of(), List.of(),
                null, null, false, null, null, null, null, null);
    }

    private JsonNode json(Object value) {
        return mapper.readTree(mapper.writeValueAsString(value));
    }

    // --- Attempt result query ----------------------------------------------------------------------

    @Test
    void aCompletedAttemptExposesItsNode() {
        given(attempt(NODE_ID, AttemptStatus.COMPLETED), graded());

        assertThat(asStudent().nodeId()).isEqualTo(NODE_ID);
    }

    @Test
    void anAttemptWithSuppressedRewardsExplainsWhy() {
        AttemptEntity repeat = attempt(NODE_ID, AttemptStatus.COMPLETED);
        repeat.setRewardsSuppressed(true);
        given(repeat, graded());

        assertThat(asStudent().rewardsSuppressionReason()).isEqualTo(RewardSuppressionReason.ALREADY_APPROVED);
    }

    @Test
    void anAttemptWithRewardsHasNoSuppressionReason() {
        given(attempt(NODE_ID, AttemptStatus.COMPLETED), graded());

        assertThat(asStudent().rewardsSuppressionReason()).isNull();
    }

    @Test
    void aHiddenResultDoesNotRevealTheSuppressionReason() {
        when(versions.findById(VERSION_ID)).thenReturn(Optional.of(ChallengeVersionEntity.builder()
                .id(VERSION_ID)
                .resultsVisibility(ResultsVisibility.AFTER_CLOSE)
                .dueDate(LocalDateTime.ofInstant(NOW.plus(Duration.ofDays(1)), ZoneOffset.UTC))
                .build()));
        AttemptEntity repeat = attempt(NODE_ID, AttemptStatus.COMPLETED);
        repeat.setRewardsSuppressed(true);
        given(repeat, graded());

        assertThat(asStudent().rewardsSuppressionReason()).isNull();
    }

    @Test
    void anAttemptStillInProgressAlreadyExposesItsNode() {
        given(attempt(NODE_ID, AttemptStatus.STARTED), null);

        AttemptResultResponse response = asStudent();

        assertThat(response.nodeId()).isEqualTo(NODE_ID);
        assertThat(response.score()).isNull();
    }

    @Test
    void anAttemptOpenedWithoutANodeHasNoNode() {
        given(attempt(null, AttemptStatus.COMPLETED), graded());

        assertThat(asStudent().nodeId()).isNull();
    }

    @Test
    void aRecoveryAttemptKeepsTheNodeItWasOpenedFrom() {
        AttemptEntity recovery = attempt(NODE_ID, AttemptStatus.COMPLETED);
        recovery.setCategory(ChallengeCategory.RECOVERY);
        recovery.setAttemptNumber(null);
        given(recovery, graded());

        assertThat(asStudent().nodeId()).isEqualTo(NODE_ID);
    }

    @Test
    void theNodeIsNotHiddenWhileTheManualGradeIsPending() {
        given(attempt(NODE_ID, AttemptStatus.PENDING_MANUAL), graded());

        AttemptResultResponse response = asStudent();

        assertThat(response.score()).isNull();
        assertThat(response.nodeId()).isEqualTo(NODE_ID);
    }

    @Test
    void theNodeIsNotHiddenBeforeTheChallengeCloses() {
        when(versions.findById(VERSION_ID)).thenReturn(Optional.of(ChallengeVersionEntity.builder()
                .id(VERSION_ID)
                .resultsVisibility(ResultsVisibility.AFTER_CLOSE)
                .dueDate(LocalDateTime.ofInstant(NOW.plus(Duration.ofDays(1)), ZoneOffset.UTC))
                .build()));
        given(attempt(NODE_ID, AttemptStatus.COMPLETED), graded());

        AttemptResultResponse response = asStudent();

        assertThat(response.countedScore()).isNull();
        assertThat(response.nodeId()).isEqualTo(NODE_ID);
    }

    @Test
    void aProfessorSeesTheNodeOfTheAttempt() {
        given(attempt(NODE_ID, AttemptStatus.COMPLETED), graded());

        AttemptResultResponse response = service.getResult(CHALLENGE_ID, ATTEMPT_ID, PROFESSOR_ID, TestOrganizations.TEST_ORGANIZATION, false, true);

        assertThat(response.nodeId()).isEqualTo(NODE_ID);
    }

    @Test
    void anAdminSeesTheNodeOfTheAttempt() {
        given(attempt(NODE_ID, AttemptStatus.COMPLETED), graded());

        AttemptResultResponse response = service.getResult(CHALLENGE_ID, ATTEMPT_ID, ADMIN_ID, TestOrganizations.TEST_ORGANIZATION, false, false);

        assertThat(response.nodeId()).isEqualTo(NODE_ID);
    }

    @Test
    void theNodeTravelsWithTheCourseAndChallengeItBelongsTo() {
        given(attempt(NODE_ID, AttemptStatus.COMPLETED), graded());

        AttemptResultResponse response = asStudent();

        assertThat(response.courseId()).isEqualTo(COURSE_ID);
        assertThat(response.challengeId()).isEqualTo(CHALLENGE_ID);
        assertThat(response.nodeId()).isEqualTo(NODE_ID);
    }

    // --- Wire name ---------------------------------------------------------------------------------

    @Test
    void theResultWritesTheNodeInSnakeCase() {
        JsonNode tree = json(response(NODE_ID));

        assertThat(tree.get("node_id").asText()).isEqualTo(NODE_ID.toString());
        assertThat(tree.has("nodeId")).isFalse();
    }

    @Test
    void theResultWritesANullNodeForAttemptsWithoutOne() {
        JsonNode tree = json(response(null));

        assertThat(tree.has("node_id")).isTrue();
        assertThat(tree.get("node_id").isNull()).isTrue();
    }

    @Test
    void theSummaryCarriesTheNodeInsideItsResult() {
        AttemptFeedbackSummaryResponse summary = new AttemptFeedbackSummaryResponse(ATTEMPT_ID, CHALLENGE_ID,
                null, FeedbackState.NOT_CORRECTED, response(NODE_ID), List.of());

        assertThat(json(summary).get("result").get("node_id").asText()).isEqualTo(NODE_ID.toString());
    }

    @Test
    void theReviewCarriesTheNodeInsideItsResult() {
        AttemptReviewResponse review = new AttemptReviewResponse(ATTEMPT_ID, CHALLENGE_ID, null,
                FeedbackState.TEMPORARILY_UNAVAILABLE, response(NODE_ID), null);

        JsonNode tree = json(review);

        assertThat(tree.get("result").get("node_id").asText()).isEqualTo(NODE_ID.toString());
        assertThat(tree.get("result").get("course_id").asText()).isEqualTo(COURSE_ID.toString());
        assertThat(tree.get("result").get("challenge_id").asText()).isEqualTo(CHALLENGE_ID.toString());
    }
}
