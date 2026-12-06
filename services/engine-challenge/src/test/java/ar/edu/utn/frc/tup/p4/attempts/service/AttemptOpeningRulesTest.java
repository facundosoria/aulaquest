package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import ar.edu.utn.frc.tup.p4.TestOrganizations;

import ar.edu.utn.frc.tup.p4.challenges.model.ChallengeSettings;
import ar.edu.utn.frc.tup.p4.attempts.integration.AsyncProvisioningProperties;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ClosureReason;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptCategoryNotAllowedException;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptCooldownActiveException;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAiClient;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Unit tests for opening restrictions before remote provisioning starts. */
class AttemptOpeningRulesTest {

    private static final Instant NOW = Instant.parse("2026-10-10T12:00:00Z");

    /** Wall clock the frozen {@link #NOW} reads as, so fixtures and the gate agree. */
    private static final LocalDateTime FROZEN_NOW = LocalDateTime.ofInstant(NOW, ZoneOffset.UTC);

    private final AttemptRepository attempts = mock(AttemptRepository.class);
    private final AttemptOpeningRules rules = new AttemptOpeningRules(attempts,
            new AsyncProvisioningProperties(false, 2500, 2500, Duration.ofMinutes(2), 5));
    private final UUID studentId = UUID.randomUUID();
    private final UUID challengeId = UUID.randomUUID();
    private final UUID courseId = UUID.randomUUID();

    @BeforeEach
    void freezeClock() {
        rules.setClock(Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void asyncProvisioningCoversPracticalChallengesWithOrWithoutTimer() {
        AttemptOpeningRules enabled = new AttemptOpeningRules(attempts,
                new AsyncProvisioningProperties(true, 2500, 2500, Duration.ofMinutes(2), 5));

        assertThat(enabled.useAsyncProvisioning(ChallengeType.PRACTICAL, null)).isTrue();
        assertThat(enabled.useAsyncProvisioning(ChallengeType.PRACTICAL, 45)).isTrue();
        assertThat(enabled.useAsyncProvisioning(ChallengeType.THEORETICAL, 45)).isFalse();
    }

    @Test
    void rejectsDisabledLlmBeforeReadingAttemptHistory() {
        ChallengeSettings settings = settings(false, 10);

        assertThatThrownBy(() -> requireAllowed(ChallengeCategory.LLM, settings))
                .isInstanceOfSatisfying(AttemptCategoryNotAllowedException.class,
                        error -> assertThat(error.getCategory()).isEqualTo(ChallengeCategory.LLM));
        verifyNoInteractions(attempts);
    }

    @Test
    void refusesOpeningUntilTheCooldownEnds() {
        ChallengeSettings settings = settings(true, 30);
        LocalDateTime closedAt = FROZEN_NOW.minusMinutes(5);
        when(attempts.findLastClosedAtExcludingCancelled(TestOrganizations.TEST_ORGANIZATION,
                studentId, challengeId, courseId, ClosureReason.CANCELLED.name()))
                .thenReturn(Optional.of(closedAt));

        assertThatThrownBy(() -> requireAllowed(ChallengeCategory.NORMAL, settings))
                .isInstanceOfSatisfying(AttemptCooldownActiveException.class,
                        error -> assertThat(error.getAvailableAt())
                                .isEqualTo(closedAt.plusMinutes(30).toInstant(ZoneOffset.UTC)));
    }

    @Test
    void reportsTheCooldownEndAsARealInstantInTheApplicationZone() {
        ZoneId buenosAires = ZoneId.of("America/Argentina/Buenos_Aires");
        rules.setClock(Clock.fixed(NOW, buenosAires));
        ChallengeSettings settings = settings(true, 30);
        LocalDateTime closedAt = LocalDateTime.ofInstant(NOW, buenosAires).minusMinutes(5);
        when(attempts.findLastClosedAtExcludingCancelled(TestOrganizations.TEST_ORGANIZATION,
                studentId, challengeId, courseId, ClosureReason.CANCELLED.name()))
                .thenReturn(Optional.of(closedAt));

        assertThatThrownBy(() -> requireAllowed(ChallengeCategory.NORMAL, settings))
                .isInstanceOfSatisfying(AttemptCooldownActiveException.class,
                        error -> assertThat(error.getAvailableAt())
                                .isEqualTo(closedAt.plusMinutes(30).atZone(buenosAires).toInstant()));
    }

    @Test
    void allowsOpeningAfterCooldownAndExcludesCancelledClosuresFromLookup() {
        ChallengeSettings settings = settings(true, 30);
        when(attempts.findLastClosedAtExcludingCancelled(TestOrganizations.TEST_ORGANIZATION,
                studentId, challengeId, courseId, ClosureReason.CANCELLED.name()))
                .thenReturn(Optional.of(FROZEN_NOW.minusMinutes(60)));

        requireAllowed(ChallengeCategory.NORMAL, settings);

        verify(attempts).findLastClosedAtExcludingCancelled(TestOrganizations.TEST_ORGANIZATION,
                studentId, challengeId, courseId, ClosureReason.CANCELLED.name());
    }

    @Test
    void theCooldownDecisionFollowsTheInjectedClockAndNotTheSystemClock() {
        ChallengeSettings settings = settings(true, 30);
        // Same stored closure for both runs: only the clock differs.
        when(attempts.findLastClosedAtExcludingCancelled(TestOrganizations.TEST_ORGANIZATION,
                studentId, challengeId, courseId, ClosureReason.CANCELLED.name()))
                .thenReturn(Optional.of(FROZEN_NOW.minusMinutes(5)));

        // Ten minutes after the closure: still inside the 30-minute cooldown.
        rules.setClock(Clock.fixed(FROZEN_NOW.plusMinutes(10).toInstant(ZoneOffset.UTC), ZoneOffset.UTC));
        assertThatThrownBy(() -> requireAllowed(ChallengeCategory.NORMAL, settings))
                .isInstanceOf(AttemptCooldownActiveException.class);

        // An hour after the closure: the cooldown has ended.
        rules.setClock(Clock.fixed(FROZEN_NOW.plusMinutes(60).toInstant(ZoneOffset.UTC), ZoneOffset.UTC));
        requireAllowed(ChallengeCategory.NORMAL, settings);
    }

    @Test
    void skipsHistoryLookupWhenNoCooldownIsConfigured() {
        requireAllowed(ChallengeCategory.NORMAL, settings(true, 0));

        verifyNoInteractions(attempts);
    }

    @Test
    void theCategoryRuleReadsNoAttemptHistoryBecauseTheGateAlreadyChoseTheType() {
        rules.requireCategoryAllowed(ChallengeCategory.LLM, settings(true, 30), null, null, null);

        verifyNoInteractions(attempts);
    }

    @Test
    void rejectsLlmWhenRoadmapExplicitlyDisablesAiForTheNode() {
        assertThatThrownBy(() -> rules.requireCategoryAllowed(
                ChallengeCategory.LLM, settings(true, 0), null, null, false))
                .isInstanceOfSatisfying(AttemptCategoryNotAllowedException.class, error -> {
                    assertThat(error.getCategory()).isEqualTo(ChallengeCategory.LLM);
                    assertThat(error.getReason()).isEqualTo(AttemptCategoryNotAllowedException.REASON_NODE_AI_DISABLED);
                });

        verifyNoInteractions(attempts);
    }

    @Test
    void allowsLlmWhenRoadmapAllowsAiOrHasNotReportedThePolicyYet() {
        ChallengeSettings settings = settings(true, 0);

        rules.requireCategoryAllowed(ChallengeCategory.LLM, settings, null, null, true);
        rules.requireCategoryAllowed(ChallengeCategory.LLM, settings, null, null, null);

        verifyNoInteractions(attempts);
    }

    @Test
    void nodeAiPolicyDoesNotBlockNormalAttempts() {
        rules.requireCategoryAllowed(ChallengeCategory.NORMAL, settings(false, 0), null, null, false);

        verifyNoInteractions(attempts);
    }

    @Test
    void theInsertTransactionRecheckAlsoAppliesTheNodeAiPolicy() {
        assertThatThrownBy(() -> rules.requireAllowed(TestOrganizations.TEST_ORGANIZATION, studentId, challengeId, courseId,
                ChallengeCategory.LLM, settings(true, 0), false))
                .isInstanceOfSatisfying(AttemptCategoryNotAllowedException.class, error ->
                        assertThat(error.getReason()).isEqualTo(AttemptCategoryNotAllowedException.REASON_NODE_AI_DISABLED));
    }

    @Test
    void transactionalRecheckDoesNotCallCourses() {
        CourseAiClient courseAi = mock(CourseAiClient.class);
        AttemptOpeningRules rulesWithAi = new AttemptOpeningRules(attempts,
                new AsyncProvisioningProperties(false, 2500, 2500, Duration.ofMinutes(2), 5), courseAi);

        rulesWithAi.requireAllowed(TestOrganizations.TEST_ORGANIZATION, studentId, challengeId, courseId,
                ChallengeCategory.LLM, settings(true, 0), true);

        verifyNoInteractions(courseAi);
    }

    @Test
    void aDisabledCohortKeepsItsOwnReasonEvenWhenRoadmapAlsoDeniesTheNode() {
        CourseAiClient courseAi = mock(CourseAiClient.class);
        when(courseAi.isAiEnabled(courseId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(false);
        AttemptOpeningRules rulesWithAi = new AttemptOpeningRules(attempts,
                new AsyncProvisioningProperties(false, 2500, 2500, Duration.ofMinutes(2), 5),
                courseAi);

        assertThatThrownBy(() -> rulesWithAi.requireCategoryAllowed(
                ChallengeCategory.LLM, settings(true, 10), courseId, TestOrganizations.TEST_ORGANIZATION, false))
                .isInstanceOfSatisfying(AttemptCategoryNotAllowedException.class, error ->
                        assertThat(error.getReason()).isEqualTo(AttemptCategoryNotAllowedException.REASON_COURSE_AI_DISABLED));
    }

    @Test
    void rejectsLlmWhenTheCohortAllowsAiButRoadmapDeniesTheNode() {
        CourseAiClient courseAi = mock(CourseAiClient.class);
        when(courseAi.isAiEnabled(courseId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(true);
        AttemptOpeningRules rulesWithAi = new AttemptOpeningRules(attempts,
                new AsyncProvisioningProperties(false, 2500, 2500, Duration.ofMinutes(2), 5),
                courseAi);

        assertThatThrownBy(() -> rulesWithAi.requireCategoryAllowed(
                ChallengeCategory.LLM, settings(true, 10), courseId, TestOrganizations.TEST_ORGANIZATION, false))
                .isInstanceOfSatisfying(AttemptCategoryNotAllowedException.class, error ->
                        assertThat(error.getReason()).isEqualTo(AttemptCategoryNotAllowedException.REASON_NODE_AI_DISABLED));
    }

    @Test
    void rejectsLlmWhenCourseCohortHasAiDisabled() {
        CourseAiClient courseAi = mock(CourseAiClient.class);
        when(courseAi.isAiEnabled(courseId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(false);
        AttemptOpeningRules rulesWithAi = new AttemptOpeningRules(attempts,
                new AsyncProvisioningProperties(false, 2500, 2500, Duration.ofMinutes(2), 5),
                courseAi);

        assertThatThrownBy(() -> rulesWithAi.requireCategoryAllowed(ChallengeCategory.LLM, settings(true, 10), courseId, TestOrganizations.TEST_ORGANIZATION, null))
                .isInstanceOfSatisfying(AttemptCategoryNotAllowedException.class, error -> {
                    assertThat(error.getCategory()).isEqualTo(ChallengeCategory.LLM);
                    assertThat(error.getReason()).isEqualTo(AttemptCategoryNotAllowedException.REASON_COURSE_AI_DISABLED);
                });
    }

    @Test
    void allowsLlmWhenCourseCohortHasAiEnabled() {
        CourseAiClient courseAi = mock(CourseAiClient.class);
        when(courseAi.isAiEnabled(courseId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(true);
        AttemptOpeningRules rulesWithAi = new AttemptOpeningRules(attempts,
                new AsyncProvisioningProperties(false, 2500, 2500, Duration.ofMinutes(2), 5),
                courseAi);

        rulesWithAi.requireCategoryAllowed(ChallengeCategory.LLM, settings(true, 10), courseId, TestOrganizations.TEST_ORGANIZATION, null);
    }

    @Test
    void rejectsLlmWhenChallengeDisallowsLlmEvenIfCourseHasAiEnabled() {
        CourseAiClient courseAi = mock(CourseAiClient.class);
        when(courseAi.isAiEnabled(courseId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(true);
        AttemptOpeningRules rulesWithAi = new AttemptOpeningRules(attempts,
                new AsyncProvisioningProperties(false, 2500, 2500, Duration.ofMinutes(2), 5),
                courseAi);

        assertThatThrownBy(() -> rulesWithAi.requireCategoryAllowed(ChallengeCategory.LLM, settings(false, 10), courseId, TestOrganizations.TEST_ORGANIZATION, null))
                .isInstanceOfSatisfying(AttemptCategoryNotAllowedException.class, error -> {
                    assertThat(error.getCategory()).isEqualTo(ChallengeCategory.LLM);
                    assertThat(error.getReason()).isNull();
                });
    }

    @Test
    void theCooldownRuleRefusesWithoutAnyAttemptTypeInvolved() {
        ChallengeSettings settings = settings(true, 30);
        when(attempts.findLastClosedAtExcludingCancelled(TestOrganizations.TEST_ORGANIZATION,
                studentId, challengeId, courseId, ClosureReason.CANCELLED.name()))
                .thenReturn(Optional.of(FROZEN_NOW.minusMinutes(5)));

        assertThatThrownBy(() -> rules.requireCooldown(TestOrganizations.TEST_ORGANIZATION, studentId, challengeId, courseId, settings))
                .isInstanceOf(AttemptCooldownActiveException.class);
    }

    private ChallengeSettings settings(boolean llmAllowed, int cooldownMinutes) {
        ChallengeSettings settings = mock(ChallengeSettings.class);
        when(settings.llmAllowed()).thenReturn(llmAllowed);
        when(settings.cooldownMinutes()).thenReturn(cooldownMinutes);
        return settings;
    }

    private void requireAllowed(ChallengeCategory category, ChallengeSettings settings) {
        rules.requireAllowed(TestOrganizations.TEST_ORGANIZATION, studentId, challengeId, courseId, category, settings, null);
    }
}
