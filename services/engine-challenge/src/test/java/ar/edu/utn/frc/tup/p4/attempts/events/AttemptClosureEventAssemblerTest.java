package ar.edu.utn.frc.tup.p4.attempts.events;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ClosureCause;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.TimeLimitAction;
import ar.edu.utn.frc.tup.p4.shared.events.ChallengeClosurePayload;
import ar.edu.utn.frc.tup.p4.shared.events.ChallengeEventTypes;
import ar.edu.utn.frc.tup.p4.shared.events.ClosurePerformer;
import ar.edu.utn.frc.tup.p4.shared.events.Event;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptRewardRules;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Contract tests for newly assembled closure events. */
class AttemptClosureEventAssemblerTest {
    private static final UUID STUDENT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID ATTEMPT_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID ITEM_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private final AttemptClosureEventAssembler assembler = new AttemptClosureEventAssembler(
            new AttemptRewardRules(), Clock.systemUTC());

    @Test
    void closureInstantsInterpretPersistedWallTimeInApplicationZone() {
        ZoneId zone = ZoneId.of("America/Argentina/Buenos_Aires");
        LocalDateTime started = LocalDateTime.of(2026, 9, 20, 10, 0);
        LocalDateTime submitted = started.plusMinutes(30);
        LocalDateTime completed = started.plusMinutes(35);
        LocalDateTime expires = started.plusHours(1);
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).effectiveRetries(0)
                .id(ATTEMPT_ID).studentId(STUDENT_ID).startedAt(started)
                .submittedAt(submitted).completedAt(completed).expiresAt(expires).build();
        AttemptResultEntity result = AttemptResultEntity.builder()
                .status(AcademicResultStatus.PASSED).score(new BigDecimal("90.00")).build();

        Clock applicationClock = Clock.fixed(completed.atZone(zone).toInstant(), zone);
        AttemptClosureEventAssembler zonedAssembler = new AttemptClosureEventAssembler(
                new AttemptRewardRules(), applicationClock);
        Event<ChallengeClosurePayload> event = zonedAssembler.completed(attempt, null, null, result);

        assertThat(event.timestamp()).isEqualTo(completed.atZone(zone).toInstant());
        assertThat(event.payload().result().completedAt()).isEqualTo(completed.atZone(zone).toInstant());
        assertThat(event.payload().result().startedAt()).isEqualTo(started.atZone(zone).toInstant());
        assertThat(event.payload().result().submittedAt()).isEqualTo(submitted.atZone(zone).toInstant());
        assertThat(zonedAssembler.expired(attempt, ChallengeType.THEORETICAL, TimeLimitAction.SUBMIT)
                .payload().expiredAt())
                .isEqualTo(expires.atZone(zone).toInstant());
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"44444444-4444-4444-4444-444444444444"})
    void bothClosureEventsUseTheStoredNodeWithoutFallingBackToTheChallenge(String node) {
        UUID nodeId = node == null ? null : UUID.fromString(node);
        UUID challengeId = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).effectiveRetries(0)
                .id(ATTEMPT_ID).studentId(STUDENT_ID).challengeId(challengeId).nodeId(nodeId)
                .completedAt(LocalDateTime.of(2026, 9, 20, 10, 35)).build();
        AttemptResultEntity result = AttemptResultEntity.builder()
                .status(AcademicResultStatus.PASSED).score(new BigDecimal("90.00")).build();

        ChallengeClosurePayload completed = assembler.completed(attempt, null, null, result).payload();
        ChallengeClosurePayload aborted = assembler.aborted(attempt, null, null, "CANCELLED", null, null, null).payload();

        assertThat(completed.nodeId()).isEqualTo(nodeId);
        assertThat(aborted.nodeId()).isEqualTo(nodeId);
        assertThat(completed.challengeId()).isEqualTo(challengeId);
        assertThat(aborted.challengeId()).isEqualTo(challengeId);
    }

    @Test
    void closureMandatoryComesFromTheAttemptWithVersionAsFallback() {
        AttemptEntity mandatoryAttempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).effectiveRetries(0).isMandatory(true).build();
        AttemptEntity optionalAttempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).effectiveRetries(0).isMandatory(false).build();
        ChallengeVersionEntity mandatoryVersion = ChallengeVersionEntity.builder().mandatory(true).build();
        ChallengeVersionEntity optionalVersion = ChallengeVersionEntity.builder().mandatory(false).build();
        ChallengeVersionEntity agnosticVersion = ChallengeVersionEntity.builder().mandatory(null).build();

        assertThat(ClosureEventMappings.isMandatory(mandatoryAttempt, optionalVersion)).isTrue();
        assertThat(ClosureEventMappings.isMandatory(optionalAttempt, mandatoryVersion)).isFalse();
        assertThat(ClosureEventMappings.isMandatory(optionalAttempt, agnosticVersion)).isFalse();
        assertThat(ClosureEventMappings.isMandatory(mandatoryAttempt, agnosticVersion)).isTrue();
        assertThat(ClosureEventMappings.isMandatory(mandatoryAttempt, null)).isTrue();
    }

    @Test
    void closureDifficultyUsesNodeOverrideWhenCanonicalAndFallsBackToVersion() {
        AttemptEntity easyAttempt = AttemptEntity.builder().effectiveRetries(0).nodeDifficulty("easy").build();
        AttemptEntity mediumAttempt = AttemptEntity.builder().effectiveRetries(0).nodeDifficulty("medium").build();
        AttemptEntity hardAttempt = AttemptEntity.builder().effectiveRetries(0).nodeDifficulty("hard").build();
        AttemptEntity customAttempt = AttemptEntity.builder().effectiveRetries(0).nodeDifficulty("expert").build();
        AttemptEntity blankAttempt = AttemptEntity.builder().effectiveRetries(0).nodeDifficulty(null).build();

        ChallengeVersionEntity basicVersion = ChallengeVersionEntity.builder()
                .difficulty(ChallengeDifficulty.BASIC).build();
        ChallengeVersionEntity advancedVersion = ChallengeVersionEntity.builder()
                .difficulty(ChallengeDifficulty.ADVANCED).build();

        assertThat(ClosureEventMappings.difficulty(easyAttempt, advancedVersion)).isEqualTo("BASIC");
        assertThat(ClosureEventMappings.difficulty(mediumAttempt, basicVersion)).isEqualTo("MEDIUM");
        assertThat(ClosureEventMappings.difficulty(hardAttempt, basicVersion)).isEqualTo("ADVANCED");
        // Custom PAR-01 difficulty falls back to version enum to preserve the wire schema enum
        assertThat(ClosureEventMappings.difficulty(customAttempt, basicVersion)).isEqualTo("BASIC");
        assertThat(ClosureEventMappings.difficulty(blankAttempt, advancedVersion)).isEqualTo("ADVANCED");
        assertThat(ClosureEventMappings.difficulty(blankAttempt, null)).isNull();
    }

    @Test
    void completedEventAdoptsNodeDifficultyOverrideInClosurePayload() {
        AttemptEntity attempt = AttemptEntity.builder().effectiveRetries(0)
                .id(ATTEMPT_ID)
                .studentId(STUDENT_ID)
                .challengeId(UUID.randomUUID())
                .nodeDifficulty("hard")
                .experience(150)
                .completedAt(LocalDateTime.of(2026, 9, 20, 10, 35))
                .build();
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .versionNumber(1)
                .difficulty(ChallengeDifficulty.BASIC)
                .build();
        ChallengeEntity challenge = ChallengeEntity.builder().type(ChallengeType.THEORETICAL).build();
        AttemptResultEntity result = AttemptResultEntity.builder()
                .status(AcademicResultStatus.PASSED)
                .score(new BigDecimal("100.00"))
                .build();

        Event<ChallengeClosurePayload> event = assembler.completed(attempt, version, challenge, result);

        assertThat(event.payload().difficulty()).isEqualTo("ADVANCED");
        assertThat(event.payload().resources().xp()).isEqualTo(150);
    }

    @Test
    void completedEventUsesPersistedRewardsAndPinnedVersionVocabulary() {
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).effectiveRetries(1)
                .id(ATTEMPT_ID)
                .studentId(STUDENT_ID)
                .challengeId(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .category(ChallengeCategory.NORMAL)
                .attemptNumber(2)
                .isLate(true)
                .isMandatory(false)
                .coins(new BigDecimal("12.30"))
                .experience(77)
                .usedItems("[\"" + ITEM_ID + "\"]")
                .startedAt(LocalDateTime.of(2026, 9, 20, 10, 0))
                .submittedAt(LocalDateTime.of(2026, 9, 20, 10, 30))
                .completedAt(LocalDateTime.of(2026, 9, 20, 10, 35))
                .resolutionDurationSeconds(1800L)
                .build();
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .versionNumber(2)
                .approvalThreshold(70)
                .retries(2)
                .difficulty(ChallengeDifficulty.ADVANCED)
                .mandatory(true)
                .build();
        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).type(ChallengeType.PRACTICAL).build();
        AttemptResultEntity result = AttemptResultEntity.builder()
                .status(AcademicResultStatus.PASSED)
                .score(new BigDecimal("86.00"))
                .build();

        Event<ChallengeClosurePayload> event = assembler.completed(attempt, version, challenge, result);

        assertThat(event.eventType()).isEqualTo(ChallengeEventTypes.CHALLENGE_COMPLETED);
        assertThat(event.timestamp()).isEqualTo(Instant.parse("2026-09-20T10:35:00Z"));
        assertThat(event.payload().challengeVersion()).isEqualTo(2);
        assertThat(event.payload().challengeType()).isEqualTo("NORMAL");
        assertThat(event.payload().contentType()).isEqualTo("PRACTICAL");
        assertThat(event.payload().difficulty()).isEqualTo("ADVANCED");
        assertThat(event.payload().mandatory()).isFalse();
        assertThat(event.payload().resources().coins()).isEqualByComparingTo("12.30");
        assertThat(event.payload().resources().xp()).isEqualTo(77);
        assertThat(event.payload().resources().activeItem()).containsExactly(ITEM_ID.toString());
        assertThat(event.payload().result().status()).isEqualTo("APPROVED");
        assertThat(event.payload().result().score()).isEqualTo(86);
        assertThat(event.payload().result().maxScore()).isEqualTo(100);
        assertThat(event.payload().result().approvalThreshold()).isEqualTo(70);
        assertThat(event.payload().result().maxAttempts()).isEqualTo(2);
        assertThat(event.payload().result().lastAttempt()).isTrue();
        assertThat(event.payload().result().late()).isTrue();
        assertThat(event.payload().performedByRole()).isEqualTo(ClosurePerformer.ROLE_STUDENT);
    }

    @Test
    void recoveryCompletionGrantsLifeButKeepsCoinsAndXpAtZero() {
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).effectiveRetries(0)
                .id(ATTEMPT_ID)
                .studentId(STUDENT_ID)
                .category(ChallengeCategory.RECOVERY)
                .completedAt(LocalDateTime.of(2026, 9, 20, 10, 35))
                .build();
        AttemptResultEntity result = AttemptResultEntity.builder()
                .status(AcademicResultStatus.PASSED)
                .score(new BigDecimal("90.00"))
                .build();

        Event<ChallengeClosurePayload> event = assembler.completed(attempt, null, null, result);

        assertThat(event.payload().challengeType()).isEqualTo("LIVES");
        assertThat(event.payload().resources().coins()).isEqualByComparingTo("0.00");
        assertThat(event.payload().resources().xp()).isZero();
        assertThat(event.payload().resources().addLive()).isTrue();
        assertThat(event.payload().resources().subtractLive()).isFalse();
    }

    @Test
    void decimalScoreWithNoneRoundingIsPublishedAsHalfUpInteger() {
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).effectiveRetries(0)
                .id(ATTEMPT_ID)
                .studentId(STUDENT_ID)
                .category(ChallengeCategory.NORMAL)
                .completedAt(LocalDateTime.of(2026, 9, 20, 10, 35))
                .isLate(false)
                .attemptNumber(1)
                .build();
        AttemptResultEntity result = AttemptResultEntity.builder()
                .status(AcademicResultStatus.PASSED)
                .score(new BigDecimal("60.50"))
                .build();

        Event<ChallengeClosurePayload> event = assembler.completed(attempt, null, null, result);

        // NONE rounding stores 60.50 as-is; assembler must publish 61 (HALF_UP), not 60 (truncation)
        assertThat(event.payload().result().score()).isEqualTo(61);
    }

    @Test
    void publishesTheConfiguredScoreScaleWithTheRoundedGrade() {
        AttemptEntity attempt = AttemptEntity.builder()
                .id(ATTEMPT_ID)
                .studentId(STUDENT_ID)
                .category(ChallengeCategory.NORMAL)
                .effectiveRetries(0)
                .completedAt(LocalDateTime.of(2026, 9, 20, 10, 35))
                .build();
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .maxScore(1000)
                .approvalThreshold(600)
                .build();
        AttemptResultEntity result = AttemptResultEntity.builder()
                .status(AcademicResultStatus.PASSED)
                .score(new BigDecimal("800.00"))
                .build();

        Event<ChallengeClosurePayload> event = assembler.completed(
                attempt, version, ChallengeEntity.builder().type(ChallengeType.PRACTICAL).build(), result);

        assertThat(event.payload().result().score()).isEqualTo(800);
        assertThat(event.payload().result().maxScore()).isEqualTo(1000);
    }

    @Test
    void unavailablePinnedVersionPublishesNullMaxScoreAndKeepsTheStoredScore() {
        AttemptEntity attempt = AttemptEntity.builder()
                .id(ATTEMPT_ID)
                .studentId(STUDENT_ID)
                .category(ChallengeCategory.NORMAL)
                .completedAt(LocalDateTime.of(2026, 9, 20, 10, 35))
                .build();
        AttemptResultEntity result = AttemptResultEntity.builder()
                .status(AcademicResultStatus.PASSED)
                .score(new BigDecimal("86.00"))
                .build();

        Event<ChallengeClosurePayload> event = assembler.completed(attempt, null, null, result);

        assertThat(event.payload().result().score()).isEqualTo(86);
        assertThat(event.payload().result().maxScore()).isNull();
    }

    @Test
    void failedAttemptWithShieldOrProtectLifeDoesNotSubtractLife() {
        AttemptEntity shieldedAttempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).effectiveRetries(0)
                .id(ATTEMPT_ID)
                .studentId(STUDENT_ID)
                .category(ChallengeCategory.NORMAL)
                .itemEffects("ABSORB_FAILURE")
                .lifeHoldId("hold-123")
                .completedAt(LocalDateTime.of(2026, 9, 20, 10, 35))
                .build();
        AttemptResultEntity failedResult = AttemptResultEntity.builder()
                .status(AcademicResultStatus.FAILED)
                .score(new BigDecimal("40.00"))
                .build();

        Event<ChallengeClosurePayload> event = assembler.completed(shieldedAttempt, null, null, failedResult);

        assertThat(event.payload().result().status()).isEqualTo("DISAPPROVE");
        assertThat(event.payload().resources().subtractLive()).isFalse();

        AttemptEntity unshieldedAttempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).effectiveRetries(0)
                .id(ATTEMPT_ID)
                .studentId(STUDENT_ID)
                .category(ChallengeCategory.NORMAL)
                .itemEffects("BOOST_XP, BOOST_COINS")
                .lifeHoldId("hold-123")
                .completedAt(LocalDateTime.of(2026, 9, 20, 10, 35))
                .build();

        Event<ChallengeClosurePayload> unshieldedEvent = assembler.completed(unshieldedAttempt, null, null, failedResult);

        assertThat(unshieldedEvent.payload().result().status()).isEqualTo("DISAPPROVE");
        assertThat(unshieldedEvent.payload().resources().subtractLive()).isTrue();
    }

    @Test
    void abortedEventDefaultsMissingContextAndPerformerButKeepsExplicitNulls() {
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).effectiveRetries(0)
                .id(ATTEMPT_ID)
                .studentId(STUDENT_ID)
                .completedAt(LocalDateTime.of(2026, 9, 20, 10, 35))
                .build();

        Event<ChallengeClosurePayload> event = assembler.aborted(
                attempt, null, null, " cancelled ", null, "  ", null);

        assertThat(event.eventType()).isEqualTo(ChallengeEventTypes.CHALLENGE_ABORTED);
        assertThat(event.payload().performedByUserId()).isNull();
        assertThat(event.payload().performedByRole()).isEqualTo(ClosurePerformer.ROLE_SYSTEM);
        assertThat(event.payload().challengeVersion()).isNull();
        assertThat(event.payload().contentType()).isNull();
        assertThat(event.payload().result().status()).isNull();
        assertThat(event.payload().result().score()).isNull();
        assertThat(event.payload().result().maxScore()).isNull();
        assertThat(event.payload().result().closureReason()).isEqualTo("CANCELLED");
        assertThat(event.payload().result().closureDetail()).isNull();
        assertThat(event.payload().resources().activeItem()).isEmpty();
    }

    @Test
    void difficultyUsesBasicMediumAdvancedVocabulary() {
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).effectiveRetries(0)
                .id(ATTEMPT_ID).studentId(STUDENT_ID)
                .category(ChallengeCategory.NORMAL)
                .completedAt(LocalDateTime.of(2026, 9, 20, 10, 35))
                .build();
        AttemptResultEntity result = AttemptResultEntity.builder()
                .status(AcademicResultStatus.FAILED)
                .score(new BigDecimal("40.00"))
                .build();

        ChallengeVersionEntity basic = ChallengeVersionEntity.builder().difficulty(ChallengeDifficulty.BASIC).build();
        ChallengeVersionEntity medium = ChallengeVersionEntity.builder().difficulty(ChallengeDifficulty.MEDIUM).build();
        ChallengeVersionEntity advanced = ChallengeVersionEntity.builder()
                .difficulty(ChallengeDifficulty.ADVANCED).build();

        assertThat(assembler.completed(attempt, basic, null, result).payload().difficulty()).isEqualTo("BASIC");
        assertThat(assembler.completed(attempt, medium, null, result).payload().difficulty()).isEqualTo("MEDIUM");
        assertThat(assembler.completed(attempt, advanced, null, result).payload().difficulty())
                .isEqualTo("ADVANCED");
    }

    @Test
    void llmFailedWithHoldNeverSubtractsLife() {
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).effectiveRetries(0)
                .id(ATTEMPT_ID).studentId(STUDENT_ID)
                .category(ChallengeCategory.LLM)
                .lifeHoldId("hold-abc")
                .completedAt(LocalDateTime.of(2026, 9, 20, 10, 35))
                .build();
        AttemptResultEntity result = AttemptResultEntity.builder()
                .status(AcademicResultStatus.FAILED)
                .score(new BigDecimal("40.00"))
                .build();

        Event<ChallengeClosurePayload> event = assembler.completed(attempt, null, null, result);

        assertThat(event.payload().challengeType()).isEqualTo("LLM");
        assertThat(event.payload().resources().subtractLive()).isFalse();
        assertThat(event.payload().resources().addLive()).isFalse();
    }

    @Test
    void normalFailedWithHoldSubtractsLife() {
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).effectiveRetries(0)
                .id(ATTEMPT_ID).studentId(STUDENT_ID)
                .category(ChallengeCategory.NORMAL)
                .lifeHoldId("hold-abc")
                .completedAt(LocalDateTime.of(2026, 9, 20, 10, 35))
                .build();
        AttemptResultEntity result = AttemptResultEntity.builder()
                .status(AcademicResultStatus.FAILED)
                .score(new BigDecimal("40.00"))
                .build();

        Event<ChallengeClosurePayload> event = assembler.completed(attempt, null, null, result);

        assertThat(event.payload().resources().subtractLive()).isTrue();
        assertThat(event.payload().resources().addLive()).isFalse();
    }

    @Test
    void normalFailedWithoutHoldDoesNotSubtractLife() {
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).effectiveRetries(0)
                .id(ATTEMPT_ID).studentId(STUDENT_ID)
                .category(ChallengeCategory.NORMAL)
                // lifeHoldId null — retries still available, no life was reserved
                .completedAt(LocalDateTime.of(2026, 9, 20, 10, 35))
                .build();
        AttemptResultEntity result = AttemptResultEntity.builder()
                .status(AcademicResultStatus.FAILED)
                .score(new BigDecimal("40.00"))
                .build();

        Event<ChallengeClosurePayload> event = assembler.completed(attempt, null, null, result);

        assertThat(event.payload().resources().subtractLive()).isFalse();
        assertThat(event.payload().resources().addLive()).isFalse();
    }

    @Test
    void cancelledAttemptNeverCostsALife() {
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).effectiveRetries(0)
                .id(ATTEMPT_ID).studentId(STUDENT_ID)
                .category(ChallengeCategory.NORMAL)
                .lifeHoldId("hold-abc")
                .completedAt(LocalDateTime.of(2026, 9, 20, 10, 35))
                .build();

        Event<ChallengeClosurePayload> event = assembler.aborted(
                attempt, null, null, "CANCELLED", null, null, null);

        assertThat(event.payload().resources().subtractLive()).isFalse();
        assertThat(event.payload().resources().addLive()).isFalse();
        assertThat(event.payload().result().cause()).isNull();
    }

    @Test
    void expiredAttemptNeverCostsALife() {
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).effectiveRetries(0)
                .id(ATTEMPT_ID).studentId(STUDENT_ID)
                .category(ChallengeCategory.NORMAL)
                .lifeHoldId("hold-abc")
                .completedAt(LocalDateTime.of(2026, 9, 20, 10, 35))
                .build();

        Event<ChallengeClosurePayload> event = assembler.aborted(
                attempt, null, null, "EXPIRED", null, null, ClosureCause.TIME_LIMIT_CLOSE);

        assertThat(event.payload().resources().subtractLive()).isFalse();
        assertThat(event.payload().resources().addLive()).isFalse();
        assertThat(event.payload().result().cause()).isEqualTo(ClosureCause.TIME_LIMIT_CLOSE);
    }

    @Test
    void rejectsInvalidAcademicVerdictAndExceptionalReason() {
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).effectiveRetries(0).id(ATTEMPT_ID).build();
        AttemptResultEntity pending = AttemptResultEntity.builder().status(AcademicResultStatus.PENDING).build();

        assertThatThrownBy(() -> assembler.completed(attempt, null, null, pending))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> assembler.aborted(attempt, null, null, "OTHER", null, null, null))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
