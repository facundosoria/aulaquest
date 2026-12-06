package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import ar.edu.utn.frc.tup.p4.attempts.model.AttemptTarget;
import ar.edu.utn.frc.tup.p4.attempts.model.AttemptOpeningKind;
import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.outbox.AttemptClosureOutbox;

import ar.edu.utn.frc.tup.p4.attempts.model.OpeningOverrides;
import ar.edu.utn.frc.tup.p4.challenges.persistence.AcademicVersions;
import ar.edu.utn.frc.tup.p4.challenges.service.ContentConfirmation;
import ar.edu.utn.frc.tup.p4.challenges.service.PublicationRevisionGate;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeVersionNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.PracticalAttemptProvisioningException;
import ar.edu.utn.frc.tup.p4.shared.error.ValidationException;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAiClient;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;

/**
 * Isolated unit test suite for opening rules, admission checks, and boundary
 * conditions in {@link AttemptOpeningTransactions}.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@SuppressWarnings({"PMD.CommentSize", "PMD.ExcessivePublicCount"})
class AttemptOpeningTransactionsEdgeCasesTest {

    private static final UUID STUDENT_ID = UUID.randomUUID();
    private static final UUID CHALLENGE_ID = UUID.randomUUID();
    private static final UUID COURSE_ID = UUID.randomUUID();
    private static final UUID VERSION_ID = UUID.randomUUID();

    @Mock
    private ChallengeRepository challenges;

    @Mock
    private AcademicVersions versions;

    @Mock
    private AttemptRepository attempts;

    @Mock
    private ContentConfirmation content;

    @Mock
    private AttemptExpirationScheduler expiration;

    @Mock
    private AttemptOpeningRules openingRules;

    @Mock
    private PlatformTransactionManager txManager;

    @Mock
    private AttemptExceptionalClosure closures;

    @Mock
    private CourseAiClient courseAiClient;

    private AttemptOpeningTransactions transactions;

    @BeforeEach
    void setUp() {
        when(txManager.getTransaction(any())).thenReturn(mock(TransactionStatus.class));
        transactions = new AttemptOpeningTransactions(
                challenges,
                versions,
                attempts,
                content,
                expiration,
                openingRules,
                txManager);
        transactions.setExceptionalClosure(closures);
        transactions.setStatusEvents(mock(AttemptClosureOutbox.class));
        transactions.setCourseAiClient(courseAiClient);
        PublicationRevisionGate gate = mock(PublicationRevisionGate.class);
        when(gate.isPublicationUsable(any())).thenReturn(true);
        transactions.setPublicationRevisionGate(gate);
        transactions.setPenaltySources(mock(XpPenaltySourceRecorder.class));
        transactions.setClock(Clock.fixed(Instant.parse("2026-10-15T10:00:00Z"), ZoneOffset.UTC));
    }

    @Test
    @DisplayName("saveProvisioning throws ValidationException when nodeId is null")
    void saveProvisioningThrowsWhenNodeIdIsNull() {
        RewardSnapshotCapture.CapturedParameters captured = mock(RewardSnapshotCapture.CapturedParameters.class);

        assertThatThrownBy(() -> provision(
                STUDENT_ID, CHALLENGE_ID, COURSE_ID, null, ChallengeCategory.NORMAL, captured, OpeningOverrides.NONE))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("Roadmap node is required");
    }

    @Test
    @DisplayName("saveProvisioning throws NullPointerException when captured is null")
    void saveProvisioningThrowsWhenCapturedIsNull() {
        UUID nodeId = UUID.randomUUID();

        assertThatThrownBy(() -> provision(
                STUDENT_ID, CHALLENGE_ID, COURSE_ID, nodeId, ChallengeCategory.NORMAL, null, OpeningOverrides.NONE))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("captured");
    }

    @Test
    @DisplayName("findCurrent throws ChallengeNotFoundException when challenge does not exist")
    void findCurrentThrowsWhenChallengeNotFound() {
        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> transactions.findCurrent(STUDENT_ID, CHALLENGE_ID, COURSE_ID))
                .isInstanceOf(ChallengeNotFoundException.class);
    }

    @Test
    @DisplayName("findCurrent throws ChallengeUnavailableException when challenge is in DRAFT status")
    void findCurrentThrowsWhenChallengeIsDraft() {
        ChallengeEntity challenge = ChallengeEntity.builder()
                .organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(CHALLENGE_ID)
                .status(ChallengeStatus.DRAFT)
                .build();
        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.of(challenge));

        assertThatThrownBy(() -> transactions.findCurrent(STUDENT_ID, CHALLENGE_ID, COURSE_ID))
                .isInstanceOf(ChallengeUnavailableException.class)
                .hasMessageContaining("Challenge is not published or is archived");
    }

    @Test
    @DisplayName("findCurrent throws ChallengeUnavailableException when challenge is ARCHIVED")
    void findCurrentThrowsWhenChallengeIsArchived() {
        ChallengeEntity challenge = ChallengeEntity.builder()
                .id(CHALLENGE_ID)
                .status(ChallengeStatus.ARCHIVED)
                .build();
        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.of(challenge));

        assertThatThrownBy(() -> transactions.findCurrent(STUDENT_ID, CHALLENGE_ID, COURSE_ID))
                .isInstanceOf(ChallengeUnavailableException.class)
                .hasMessageContaining("Challenge is not published or is archived");
    }

    @Test
    @DisplayName("findCurrent returns active attempt without checking cooldown when active attempt exists")
    void findCurrentReturnsActiveAttempt() {
        ChallengeEntity challenge = ChallengeEntity.builder()
                .organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(CHALLENGE_ID)
                .status(ChallengeStatus.PUBLISHED)
                .currentVersion(1)
                .type(ChallengeType.THEORETICAL)
                .build();

        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(VERSION_ID)
                .challengeId(CHALLENGE_ID)
                .versionNumber(1)
                .build();

        AttemptEntity activeAttempt = AttemptEntity.builder()
                .organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .studentId(STUDENT_ID)
                .challengeId(CHALLENGE_ID)
                .courseId(COURSE_ID)
                .status(AttemptStatus.STARTED)
                .build();

        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.of(challenge));
        when(versions.current(challenge)).thenReturn(version);
        when(attempts.findFirstByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdAndStatus(
                TestOrganizations.TEST_ORGANIZATION,
                STUDENT_ID, CHALLENGE_ID, COURSE_ID, AttemptStatus.STARTED))
                .thenReturn(Optional.of(activeAttempt));

        Optional<AttemptEntity> result = transactions.findCurrent(STUDENT_ID, CHALLENGE_ID, COURSE_ID);

        assertThat(result).contains(activeAttempt);
    }

    @Test
    @DisplayName("findCurrent invokes requireCooldown when no active attempt exists")
    void findCurrentInvokesCooldownWhenNoActiveAttempt() {
        ChallengeEntity challenge = ChallengeEntity.builder()
                .organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(CHALLENGE_ID)
                .status(ChallengeStatus.PUBLISHED)
                .currentVersion(1)
                .type(ChallengeType.THEORETICAL)
                .build();

        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(VERSION_ID)
                .challengeId(CHALLENGE_ID)
                .versionNumber(1)
                .cooldownMinutes(15)
                .build();

        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.of(challenge));
        when(versions.current(challenge)).thenReturn(version);
        when(attempts.findFirstByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdAndStatus(
                TestOrganizations.TEST_ORGANIZATION,
                STUDENT_ID, CHALLENGE_ID, COURSE_ID, AttemptStatus.STARTED))
                .thenReturn(Optional.empty());
        when(attempts.findFirstByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdAndStatus(
                TestOrganizations.TEST_ORGANIZATION,
                STUDENT_ID, CHALLENGE_ID, COURSE_ID, AttemptStatus.PROVISIONING))
                .thenReturn(Optional.empty());

        Optional<AttemptEntity> result = transactions.findCurrent(STUDENT_ID, CHALLENGE_ID, COURSE_ID);

        assertThat(result).isEmpty();
        verify(openingRules).requireCooldown(eq(TestOrganizations.TEST_ORGANIZATION), eq(STUDENT_ID),
                eq(CHALLENGE_ID), eq(COURSE_ID), any());
    }

    @Test
    @DisplayName("requireOpeningRules resolves LLM category when allowed by version and gate reports NORMAL")
    void requireOpeningRulesResolvesLlmWhenAllowed() {
        ChallengeEntity challenge = ChallengeEntity.builder()
                .id(CHALLENGE_ID)
                .status(ChallengeStatus.PUBLISHED)
                .currentVersion(1)
                .type(ChallengeType.PRACTICAL)
                .build();

        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(VERSION_ID)
                .challengeId(CHALLENGE_ID)
                .llmAllowed(true)
                .retries(3)
                .build();

        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.of(challenge));
        when(versions.current(challenge)).thenReturn(version);
        when(attempts.countBudgetAttempts(TestOrganizations.TEST_ORGANIZATION, STUDENT_ID, CHALLENGE_ID, COURSE_ID, ChallengeCategory.NORMAL))
                .thenReturn(0L);

        ChallengeCategory category = transactions.requireOpeningRules(
                STUDENT_ID, CHALLENGE_ID, COURSE_ID, AttemptType.NORMAL, AttemptType.LLM, OpeningOverrides.NONE, new OpeningRuleContext(null, false));

        assertThat(category).isEqualTo(ChallengeCategory.LLM);
    }

    @Test
    @DisplayName("requireOpeningRules falls back to NORMAL when LLM not allowed by version")
    void requireOpeningRulesFallsBackWhenLlmNotAllowed() {
        ChallengeEntity challenge = ChallengeEntity.builder()
                .id(CHALLENGE_ID)
                .status(ChallengeStatus.PUBLISHED)
                .currentVersion(1)
                .type(ChallengeType.PRACTICAL)
                .build();

        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(VERSION_ID)
                .challengeId(CHALLENGE_ID)
                .llmAllowed(false)
                .retries(3)
                .build();

        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.of(challenge));
        when(versions.current(challenge)).thenReturn(version);
        when(attempts.countBudgetAttempts(TestOrganizations.TEST_ORGANIZATION, STUDENT_ID, CHALLENGE_ID, COURSE_ID, ChallengeCategory.NORMAL))
                .thenReturn(0L);

        ChallengeCategory category = transactions.requireOpeningRules(
                STUDENT_ID, CHALLENGE_ID, COURSE_ID, AttemptType.NORMAL, AttemptType.LLM, OpeningOverrides.NONE, new OpeningRuleContext(null, false));

        assertThat(category).isEqualTo(ChallengeCategory.NORMAL);
    }

    @Test
    @DisplayName("requireOpeningRules gives LIVES priority over requested LLM")
    void requireOpeningRulesGivesLivesPriorityOverLlm() {
        ChallengeEntity challenge = ChallengeEntity.builder()
                .id(CHALLENGE_ID)
                .status(ChallengeStatus.PUBLISHED)
                .currentVersion(1)
                .type(ChallengeType.PRACTICAL)
                .build();

        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(VERSION_ID)
                .challengeId(CHALLENGE_ID)
                .llmAllowed(true)
                .retries(3)
                .build();

        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.of(challenge));
        when(versions.current(challenge)).thenReturn(version);

        ChallengeCategory category = transactions.requireOpeningRules(
                STUDENT_ID, CHALLENGE_ID, COURSE_ID, AttemptType.LIVES, AttemptType.LLM, OpeningOverrides.NONE, new OpeningRuleContext(null, false));

        assertThat(category).isEqualTo(ChallengeCategory.RECOVERY);
    }

    @Test
    @DisplayName("activationExpiresAt computes deadline from timeLimit or returns null when inputs are missing")
    void activationExpiresAtComputesDeadlineAndHandlesMissingInputs() {
        LocalDateTime startedAt = LocalDateTime.of(2026, 10, 15, 10, 0);
        AttemptEntity attempt = AttemptEntity.builder().id(UUID.randomUUID()).build();

        when(versions.pinned(attempt)).thenReturn(null);
        assertThat(transactions.activationExpiresAt(attempt, startedAt)).isNull();

        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(VERSION_ID)
                .timeLimitMinutes(45)
                .build();
        when(versions.pinned(attempt)).thenReturn(version);
        assertThat(transactions.activationExpiresAt(attempt, null)).isNull();
        assertThat(transactions.activationExpiresAt(attempt, startedAt)).isEqualTo(startedAt.plusMinutes(45));

        version.setTimeLimitMinutes(null);
        assertThat(transactions.activationExpiresAt(attempt, startedAt)).isNull();
    }

    @Test
    @DisplayName("confirmAsyncActivation handles idempotent states, conflicts, and successful start")
    void confirmAsyncActivationHandlesStatesAndConflicts() {
        UUID attemptId = UUID.randomUUID();
        UUID activationKey = UUID.randomUUID();

        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> transactions.confirmAsyncActivation(attemptId, activationKey))
                .isInstanceOf(AttemptNotFoundException.class);

        AttemptEntity started = AttemptEntity.builder().id(attemptId).status(AttemptStatus.STARTED).build();
        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(started));
        assertThat(transactions.confirmAsyncActivation(attemptId, activationKey)).isSameAs(started);

        AttemptEntity failed = AttemptEntity.builder()
                .id(attemptId)
                .status(AttemptStatus.FAILED)
                .countsTowardBudget(false)
                .build();
        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(failed));
        assertThat(transactions.confirmAsyncActivation(attemptId, activationKey)).isSameAs(failed);

        AttemptEntity wrongKey = AttemptEntity.builder()
                .id(attemptId)
                .status(AttemptStatus.PROVISIONING)
                .countsTowardBudget(false)
                .activationKey(UUID.randomUUID())
                .build();
        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(wrongKey));
        assertThatThrownBy(() -> transactions.confirmAsyncActivation(attemptId, activationKey))
                .isInstanceOf(PracticalAttemptProvisioningException.class)
                .hasMessageContaining("does not belong");

        LocalDateTime now = LocalDateTime.of(2026, 10, 15, 10, 0);
        AttemptEntity missingCheckpoints = AttemptEntity.builder()
                .id(attemptId)
                .status(AttemptStatus.PROVISIONING)
                .countsTowardBudget(false)
                .activationKey(activationKey)
                .activationStartedAt(now)
                .build();
        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(missingCheckpoints));
        assertThatThrownBy(() -> transactions.confirmAsyncActivation(attemptId, activationKey))
                .isInstanceOf(PracticalAttemptProvisioningException.class)
                .hasMessageContaining("checkpoints are incomplete");

        AttemptEntity ready = AttemptEntity.builder()
                .id(attemptId)
                .organizationId(TestOrganizations.TEST_ORGANIZATION)
                .studentId(STUDENT_ID)
                .challengeId(CHALLENGE_ID)
                .courseId(COURSE_ID)
                .category(ChallengeCategory.NORMAL)
                .status(AttemptStatus.PROVISIONING)
                .countsTowardBudget(false)
                .activationKey(activationKey)
                .activationStartedAt(now)
                .activationDeadline(now.plusMinutes(30))
                .reservationConfirmedAt(now.minusSeconds(10))
                .provisioningRequestedAt(now.minusSeconds(20))
                .build();
        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(ready));
        when(versions.pinned(ready)).thenReturn(null);
        assertThatThrownBy(() -> transactions.confirmAsyncActivation(attemptId, activationKey))
                .isInstanceOf(PracticalAttemptProvisioningException.class)
                .hasMessageContaining("no pinned version");

        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(VERSION_ID)
                .challengeId(CHALLENGE_ID)
                .build();
        when(versions.pinned(ready)).thenReturn(version);
        when(attempts.saveAndFlush(any(AttemptEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        AttemptEntity confirmed = transactions.confirmAsyncActivation(attemptId, activationKey);
        assertThat(confirmed.getStatus()).isEqualTo(AttemptStatus.STARTED);
        assertThat(confirmed.getStartedAt()).isEqualTo(now);
        assertThat(confirmed.getExpiresAt()).isEqualTo(now.plusMinutes(30));
    }

    @Test
    @DisplayName("nextNormalAttemptStake covers missing challenge, missing version, active attempt, legacy series, and life at stake")
    void nextNormalAttemptStakeCoversAllBranches() {
        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.empty());
        assertThat(transactions.nextNormalAttemptStake(
                TestOrganizations.TEST_ORGANIZATION, STUDENT_ID, COURSE_ID, CHALLENGE_ID, null, 5)).isEmpty();

        ChallengeEntity challenge = ChallengeEntity.builder()
                .id(CHALLENGE_ID)
                .organizationId(TestOrganizations.TEST_ORGANIZATION)
                .status(ChallengeStatus.PUBLISHED)
                .currentVersion(1)
                .build();
        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.of(challenge));
        when(versions.current(challenge)).thenThrow(new ChallengeVersionNotFoundException("missing version"));
        assertThat(transactions.nextNormalAttemptStake(
                TestOrganizations.TEST_ORGANIZATION, STUDENT_ID, COURSE_ID, CHALLENGE_ID, null, 5)).isEmpty();

        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(VERSION_ID)
                .challengeId(CHALLENGE_ID)
                .retries(1)
                .build();
        doReturn(version).when(versions).current(challenge);

        AttemptEntity active = AttemptEntity.builder()
                .id(UUID.randomUUID())
                .attemptNumber(2)
                .effectiveRetries(1)
                .status(AttemptStatus.STARTED)
                .build();
        when(attempts.findFirstByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdAndStatus(
                TestOrganizations.TEST_ORGANIZATION, STUDENT_ID, CHALLENGE_ID, COURSE_ID, AttemptStatus.STARTED))
                .thenReturn(Optional.of(active));
        assertThat(transactions.nextNormalAttemptStake(
                TestOrganizations.TEST_ORGANIZATION, STUDENT_ID, COURSE_ID, CHALLENGE_ID, null, 5))
                .contains(new AttemptOpeningTransactions.NextAttemptStake(false, 2, 1));

        when(attempts.findFirstByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdAndStatus(
                TestOrganizations.TEST_ORGANIZATION, STUDENT_ID, CHALLENGE_ID, COURSE_ID, AttemptStatus.STARTED))
                .thenReturn(Optional.empty());
        when(attempts.findFirstByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdAndStatus(
                TestOrganizations.TEST_ORGANIZATION, STUDENT_ID, CHALLENGE_ID, COURSE_ID, AttemptStatus.PROVISIONING))
                .thenReturn(Optional.empty());
        when(attempts.countBudgetAttempts(
                TestOrganizations.TEST_ORGANIZATION, STUDENT_ID, CHALLENGE_ID, COURSE_ID, ChallengeCategory.NORMAL))
                .thenReturn(1L);
        when(attempts.findFirstByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdAndCategoryOrderByAttemptNumberAsc(
                TestOrganizations.TEST_ORGANIZATION, STUDENT_ID, CHALLENGE_ID, COURSE_ID, ChallengeCategory.NORMAL))
                .thenReturn(Optional.of(AttemptEntity.builder().attemptNumber(1).effectiveRetries(null).build()));
        assertThat(transactions.nextNormalAttemptStake(
                TestOrganizations.TEST_ORGANIZATION, STUDENT_ID, COURSE_ID, CHALLENGE_ID, null, 5)).isEmpty();

        when(attempts.findFirstByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdAndCategoryOrderByAttemptNumberAsc(
                TestOrganizations.TEST_ORGANIZATION, STUDENT_ID, CHALLENGE_ID, COURSE_ID, ChallengeCategory.NORMAL))
                .thenReturn(Optional.of(AttemptEntity.builder().attemptNumber(1).effectiveRetries(1).build()));
        when(attempts.existsCompletedRewardApproval(
                TestOrganizations.TEST_ORGANIZATION, STUDENT_ID, CHALLENGE_ID, COURSE_ID, new UUID(0L, 0L)))
                .thenReturn(false);
        assertThat(transactions.nextNormalAttemptStake(
                TestOrganizations.TEST_ORGANIZATION, STUDENT_ID, COURSE_ID, CHALLENGE_ID, null, 5))
                .contains(new AttemptOpeningTransactions.NextAttemptStake(true, 2, 1));
    }

    @Test
    @DisplayName("nextNormalAttemptStake answers no life at stake for the IDE tutorial, like the real opening does")
    void nextNormalAttemptStakeIsFalseForTheIdeTutorial() {
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(VERSION_ID).challengeId(CHALLENGE_ID).retries(0).build();
        for (boolean tutorial : new boolean[] {true, false}) {
            ChallengeEntity challenge = ChallengeEntity.builder()
                    .id(CHALLENGE_ID).organizationId(TestOrganizations.TEST_ORGANIZATION)
                    .status(ChallengeStatus.PUBLISHED).currentVersion(1).ideTutorial(tutorial).build();
            when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.of(challenge));
            doReturn(version).when(versions).current(challenge);
            when(attempts.countBudgetAttempts(TestOrganizations.TEST_ORGANIZATION, STUDENT_ID, CHALLENGE_ID,
                    COURSE_ID, ChallengeCategory.NORMAL)).thenReturn(0L);
            when(attempts.existsCompletedRewardApproval(TestOrganizations.TEST_ORGANIZATION, STUDENT_ID, CHALLENGE_ID,
                    COURSE_ID, new UUID(0L, 0L))).thenReturn(false);

            Optional<AttemptOpeningTransactions.NextAttemptStake> stake = transactions.nextNormalAttemptStake(
                    TestOrganizations.TEST_ORGANIZATION, STUDENT_ID, COURSE_ID, CHALLENGE_ID, null, 5);

            // retries = 0 and no approval: the first attempt is the last one, so any other challenge stakes a life
            assertThat(stake).isPresent();
            assertThat(stake.get().lifeAtStake()).isEqualTo(!tutorial);
        }
    }

    private AttemptEntity provision(UUID studentId, UUID challengeId, UUID courseId, UUID nodeId,
            ChallengeCategory category, RewardSnapshotCapture.CapturedParameters captured) {
        return provision(studentId, challengeId, courseId, nodeId, category, captured, OpeningOverrides.NONE);
    }

    private AttemptEntity provision(UUID studentId, UUID challengeId, UUID courseId, UUID nodeId,
            ChallengeCategory category, RewardSnapshotCapture.CapturedParameters captured, OpeningOverrides overrides) {
        return transactions.saveProvisioning(new AttemptTarget(studentId, challengeId, courseId, nodeId),
                new AttemptOpeningKind(category, false), captured, overrides, false);
    }
}
