package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.attempts.model.NodeCustomParameters;
import ar.edu.utn.frc.tup.p4.challenges.model.ChallengeSettings;
import ar.edu.utn.frc.tup.p4.shared.domain.model.ItemReservationPolicy;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ResultsVisibility;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Precedence rules between the pinned version and the node overrides (#302). */
@DisplayName("NodeParameterRules")
class NodeParameterRulesTest {

    private static final ZoneOffset ZONE = ZoneOffset.UTC;

    private static ChallengeVersionEntity version(Integer retries, Integer timeLimitMinutes) {
        ChallengeVersionEntity version = new ChallengeVersionEntity();
        version.setRetries(retries);
        version.setTimeLimitMinutes(timeLimitMinutes);
        return version;
    }

    private static Clock fixed(LocalDateTime now) {
        return Clock.fixed(now.toInstant(ZONE), ZONE);
    }

    private static ChallengeSettings itemsSettings(boolean itemsAllowed, List<String> effects) {
        ChallengeSettings defaults = ChallengeSettings.defaults();
        return new ChallengeSettings(defaults.latePolicy(), defaults.latePenaltyPercent(),
                defaults.timeLimitMinutes(), defaults.onTimeLimit(), defaults.cooldownMinutes(),
                defaults.gradingMode(), defaults.maxScore(), defaults.thresholdInclusive(),
                defaults.scoreRounding(), defaults.countedAttempt(),
                defaults.coins(), defaults.xp(), defaults.qualityVariationEnabled(),
                defaults.aiAdjustmentEnabled(), itemsAllowed, effects, defaults.maxItemsPerAttempt(),
                defaults.llmAllowed(), defaults.llmComplexity(), null, defaults.resultsVisibility(),
                defaults.correctionRelease());
    }

    @Test
    @DisplayName("a positive node time limit replaces the version limit")
    void nodeTimeLimitWinsWhenPositive() {
        assertThat(NodeParameterRules.timeLimitMinutes(version(null, 90), new NodeCustomParameters(30, null, null, false)))
                .isEqualTo(30);
    }

    @Test
    @DisplayName("a missing, zero or negative node time limit leaves the version in charge")
    void unusableNodeTimeLimitFallsBackToTheVersion() {
        assertThat(NodeParameterRules.timeLimitMinutes(version(null, 90), NodeCustomParameters.NONE))
                .isEqualTo(90);
        assertThat(NodeParameterRules.timeLimitMinutes(version(null, 90), new NodeCustomParameters(0, null, null, false)))
                .isEqualTo(90);
        assertThat(NodeParameterRules.timeLimitMinutes(version(null, 90), new NodeCustomParameters(-5, null, null, false)))
                .isEqualTo(90);
        assertThat(NodeParameterRules.timeLimitMinutes(version(null, null), NodeCustomParameters.NONE)).isNull();
    }

    @Test
    @DisplayName("the node retry budget wins as soon as it is reported, including zero")
    void nodeRetriesWinWhenReported() {
        assertThat(NodeParameterRules.retries(version(2, null), new NodeCustomParameters(null, 0, null, false)))
                .isZero();
        assertThat(NodeParameterRules.retries(version(2, null), new NodeCustomParameters(null, 5, null, false)))
                .isEqualTo(5);
        assertThat(NodeParameterRules.retries(version(2, null), NodeCustomParameters.NONE)).isEqualTo(2);
        assertThat(NodeParameterRules.retries(version(null, null), NodeCustomParameters.NONE)).isZero();
    }

    @Test
    @DisplayName("a negative node retry budget is unusable and leaves the version in charge")
    void negativeNodeRetriesFallBackToTheVersion() {
        assertThat(NodeParameterRules.retries(version(2, null), new NodeCustomParameters(null, -1, null, false)))
                .isEqualTo(2);
    }

    @Test
    @DisplayName("the frozen attempt overrides win over the pinned version")
    void frozenAttemptOverridesWin() {
        AttemptEntity attempt = AttemptEntity.builder()
                .nodeTimeLimitMinutes(15)
                .nodeAllowedRetries(1)
                .build();
        assertThat(NodeParameterRules.timeLimitMinutes(version(null, 90), attempt)).isEqualTo(15);

        AttemptEntity withoutOverrides = new AttemptEntity();
        assertThat(NodeParameterRules.timeLimitMinutes(version(null, 90), withoutOverrides)).isEqualTo(90);
    }

    @Test
    @DisplayName("without a node item list the version rules apply unchanged")
    void itemPolicyWithoutNodeListKeepsVersionRules() {
        ChallengeSettings settings = ChallengeSettings.defaults();
        ItemReservationPolicy policy = NodeItemPolicyRules.itemPolicy(policyOf(settings), new AttemptEntity(), true);
        assertThat(policy.itemsAllowed()).isEqualTo(settings.itemsAllowed());
        assertThat(policy.allowedEffects()).isEqualTo(settings.allowedItemEffects());
    }

    @Test
    @DisplayName("a frozen node item list decides the reserved types, and an empty one forbids every item")
    void nodeItemListDecidesTheReservedTypes() {
        ChallengeSettings settings = itemsSettings(true, List.of("SHIELD", "BOOST_XP"));
        AttemptEntity restricted = AttemptEntity.builder().nodeAllowedItemTypes("SHIELD,BOOST_XP").build();
        ItemReservationPolicy allowed = NodeItemPolicyRules.itemPolicy(policyOf(settings), restricted, true);
        assertThat(allowed.itemsAllowed()).isTrue();
        assertThat(allowed.allowedEffects()).containsExactly("SHIELD", "BOOST_XP");
        assertThat(allowed.maxItemsPerAttempt()).isEqualTo(settings.maxItemsPerAttempt());

        AttemptEntity forbidden = AttemptEntity.builder().nodeAllowedItemTypes("").build();
        ItemReservationPolicy none = NodeItemPolicyRules.itemPolicy(policyOf(settings), forbidden, true);
        assertThat(none.itemsAllowed()).isFalse();
        assertThat(none.allowedEffects()).isEmpty();
        assertThat(none).isEqualTo(ItemReservationPolicy.disabled());
    }

    @Test
    @DisplayName("node item list matches version rules through canonical aliases")
    void nodeItemListMatchesCanonicalAliases() {
        ChallengeSettings settings = itemsSettings(true, List.of("SHIELD"));
        AttemptEntity attempt = AttemptEntity.builder().nodeAllowedItemTypes("ABSORB_FAILURE").build();
        ItemReservationPolicy policy = NodeItemPolicyRules.itemPolicy(policyOf(settings), attempt, true);
        assertThat(policy.itemsAllowed()).isTrue();
        assertThat(policy.allowedEffects()).containsExactly("ABSORB_FAILURE");
    }

    @Test
    @DisplayName("an unrestricted pre-V30 policy is replaced by the node list or kept intact when null")
    void unrestrictedPreV30PolicyReplacedByNodeList() {
        ItemReservationPolicy unrestricted = ItemReservationPolicy.unrestricted();

        AttemptEntity restricted = AttemptEntity.builder().nodeAllowedItemTypes("SHIELD").build();
        ItemReservationPolicy replaced = NodeItemPolicyRules.itemPolicy(unrestricted, restricted, true);
        assertThat(replaced.itemsAllowed()).isTrue();
        assertThat(replaced.allowedEffects()).containsExactly("SHIELD");

        AttemptEntity emptyNode = AttemptEntity.builder().nodeAllowedItemTypes("").build();
        ItemReservationPolicy forbidden = NodeItemPolicyRules.itemPolicy(unrestricted, emptyNode, true);
        assertThat(forbidden.itemsAllowed()).isFalse();
        assertThat(forbidden.allowedEffects()).isEmpty();

        AttemptEntity nullNode = new AttemptEntity();
        ItemReservationPolicy intact = NodeItemPolicyRules.itemPolicy(unrestricted, nullNode, true);
        assertThat(intact.itemsAllowed()).isTrue();
        assertThat(intact.allowedEffects()).isEmpty();
    }

    @Test
    @DisplayName("a frozen node item list never widens what the version forbids or allows")
    void nodeItemListNeverWidensBeyondTheVersionRules() {
        AttemptEntity reported = AttemptEntity.builder().nodeAllowedItemTypes("SHIELD,BOOST_XP").build();

        ItemReservationPolicy closedVersion = NodeItemPolicyRules.itemPolicy(
                policyOf(itemsSettings(false, List.of())), reported, true);
        assertThat(closedVersion.itemsAllowed()).isFalse();
        assertThat(closedVersion.allowedEffects()).isEmpty();

        ItemReservationPolicy narrowedVersion = NodeItemPolicyRules.itemPolicy(
                policyOf(itemsSettings(true, List.of("BOOST_XP"))), reported, true);
        assertThat(narrowedVersion.itemsAllowed()).isTrue();
        assertThat(narrowedVersion.allowedEffects()).containsExactly("BOOST_XP");

        ItemReservationPolicy disjointVersion = NodeItemPolicyRules.itemPolicy(
                policyOf(itemsSettings(true, List.of("COIN_MULTIPLIER"))), reported, true);
        assertThat(disjointVersion.itemsAllowed()).isFalse();
        assertThat(disjointVersion.allowedEffects()).isEmpty();
    }

    @Test
    @DisplayName("an exam closes when its effective end is past, and stays open until then")
    void examClosedFollowsTheEffectiveEnd() {
        LocalDateTime now = LocalDateTime.of(2026, 10, 21, 12, 0);
        ChallengeVersionEntity unlimited = version(null, null);
        AttemptEntity running = AttemptEntity.builder().expiresAt(now.plusMinutes(10)).build();
        assertThat(NodeParameterRules.examClosed(running, unlimited, fixed(now))).isFalse();
        assertThat(NodeParameterRules.examClosed(running, unlimited, fixed(now.plusMinutes(10)))).isTrue();

        AttemptEntity withoutDeadline = new AttemptEntity();
        assertThat(NodeParameterRules.examClosed(withoutDeadline, unlimited, fixed(now))).isTrue();

        ChallengeVersionEntity dueDate = version(null, null);
        dueDate.setDueDate(now.plusMinutes(30));
        assertThat(NodeParameterRules.examClosed(new AttemptEntity(), dueDate, fixed(now))).isFalse();
    }

    @Test
    @DisplayName("unknown item types are dropped and blank ones never reach the policy")
    void nodeParametersSanitizeItemTypes() {
        NodeCustomParameters parameters =
                new NodeCustomParameters(null, null, List.of("SHIELD", "NOT_AN_EFFECT", " ", "BOOST_XP"), false);
        assertThat(parameters.allowedItemTypes()).containsExactly("SHIELD", "BOOST_XP");
        assertThat(parameters.restrictsItemTypes()).isTrue();

        NodeCustomParameters unknownOnly =
                new NodeCustomParameters(null, null, List.of("NOT_AN_EFFECT"), false);
        assertThat(unknownOnly.allowedItemTypes()).isEmpty();
        assertThat(NodeCustomParameters.NONE.restrictsItemTypes()).isFalse();
    }

    @Test
    @DisplayName("difficulty in node parameters is trimmed and blank is treated as null")
    void nodeParametersSanitizeDifficulty() {
        NodeCustomParameters withDifficulty =
                new NodeCustomParameters(null, null, null, false, "  expert  ");
        assertThat(withDifficulty.difficulty()).isEqualTo("expert");

        NodeCustomParameters blankDifficulty =
                new NodeCustomParameters(null, null, null, false, "   ");
        assertThat(blankDifficulty.difficulty()).isNull();

        assertThat(NodeCustomParameters.NONE.difficulty()).isNull();
    }

    private static ItemReservationPolicy policyOf(ChallengeSettings settings) {
        return new ItemReservationPolicy(
                settings.itemsAllowed(), settings.allowedItemEffects(), settings.maxItemsPerAttempt());
    }

    private static ChallengeSettings llmSettings(boolean llmAllowed) {
        ChallengeSettings defaults = ChallengeSettings.defaults();
        return new ChallengeSettings(defaults.latePolicy(), defaults.latePenaltyPercent(),
                defaults.timeLimitMinutes(), defaults.onTimeLimit(), defaults.cooldownMinutes(),
                defaults.gradingMode(), defaults.maxScore(), defaults.thresholdInclusive(),
                defaults.scoreRounding(), defaults.countedAttempt(),
                defaults.coins(), defaults.xp(), defaults.qualityVariationEnabled(),
                defaults.aiAdjustmentEnabled(), defaults.itemsAllowed(), defaults.allowedItemEffects(),
                defaults.maxItemsPerAttempt(), llmAllowed, defaults.llmComplexity(),
                null,
                defaults.resultsVisibility(), defaults.correctionRelease());
    }

    @Test
    @DisplayName("the AI tutor follows the cohort veto, then the node decision, then the version")
    void aiTutorFollowsCohortNodeVersionPrecedence() {
        ChallengeSettings allows = llmSettings(true);
        ChallengeSettings denies = llmSettings(false);
        AttemptEntity nodeOn = AttemptEntity.builder().nodeUsesAi(Boolean.TRUE).build();
        AttemptEntity nodeOff = AttemptEntity.builder().nodeUsesAi(Boolean.FALSE).build();
        AttemptEntity inherit = new AttemptEntity();

        assertThat(NodeAiRules.aiTutorAllowed(allows, inherit, true)).isTrue();
        assertThat(NodeAiRules.aiTutorAllowed(denies, inherit, true)).isFalse();
        assertThat(NodeAiRules.aiTutorAllowed(denies, nodeOn, true)).isTrue();
        assertThat(NodeAiRules.aiTutorAllowed(allows, nodeOff, true)).isFalse();
        assertThat(NodeAiRules.aiTutorAllowed(allows, nodeOn, false)).isFalse();
        assertThat(NodeAiRules.aiTutorAllowed(allows, nodeOff, false)).isFalse();
        assertThat(NodeAiRules.aiTutorAllowed(allows, null, true)).isTrue();
        assertThat(NodeAiRules.aiTutorAllowed(denies, null, true)).isFalse();
    }

    @Test
    @DisplayName("the node AI roles travel only with the effective AI permission")
    void aiCorrectorRolesFollowTheEffectivePermission() {
        AttemptEntity both = AttemptEntity.builder().nodeAiRoles("TUTOR,CORRECTOR").build();

        assertThat(NodeAiRules.aiCorrectorRoles(both, true)).containsExactly("TUTOR", "CORRECTOR");
        // A cohort without AI, or the node's own off switch, cancels every role: the corrector
        // must not reach the practical service and pick the LLM evaluator on its own.
        assertThat(NodeAiRules.aiCorrectorRoles(both, false)).isEmpty();
        assertThat(NodeAiRules.aiCorrectorRoles(
                AttemptEntity.builder().nodeAiRoles("CORRECTOR").build(), false)).isEmpty();

        // A node that set no roles still inherits the pinned version's decision.
        assertThat(NodeAiRules.aiCorrectorRoles(new AttemptEntity(), false)).isNull();
        assertThat(NodeAiRules.aiCorrectorRoles(null, false)).isNull();
    }

    @Test
    @DisplayName("the frozen node AI roles are parsed back, or null when the node set none")
    void aiCorrectorRolesParsesTheFrozenColumn() {
        AttemptEntity withRoles = AttemptEntity.builder().nodeAiRoles("TUTOR, CORRECTOR,TUTOR").build();
        assertThat(NodeAiRules.aiCorrectorRoles(withRoles)).containsExactly("TUTOR", "CORRECTOR");

        AttemptEntity noRoles = AttemptEntity.builder().nodeAiRoles("").build();
        assertThat(NodeAiRules.aiCorrectorRoles(noRoles)).isEmpty();

        assertThat(NodeAiRules.aiCorrectorRoles(new AttemptEntity())).isNull();
        assertThat(NodeAiRules.aiCorrectorRoles(null)).isNull();
    }

    @Test
    @DisplayName("AI roles outside the closed set are dropped and the rest normalized")
    void nodeParametersSanitizeAiRoles() {
        NodeCustomParameters parameters = new NodeCustomParameters(null, null, null, false, null, null,
                List.of(" tutor ", "UNKNOWN", "corrector", "TUTOR"), null);

        assertThat(parameters.aiRoles()).containsExactly("TUTOR", "CORRECTOR");
        assertThat(parameters.restrictsAiRoles()).isTrue();
        assertThat(NodeCustomParameters.NONE.restrictsAiRoles()).isFalse();
        assertThat(NodeCustomParameters.NONE.aiRoles()).isNull();
    }

    @Test
    @DisplayName("a frozen node item list only narrows the version list it is applied to")
    void nodeItemOverrideNarrowsTheVersionList() {
        ItemReservationPolicy versionPolicy = new ItemReservationPolicy(true, List.of("SHIELD"), 2);

        // Roadmap has no item flag today, so the frozen list alone drives the decision, and it
        // can only keep the types the version also allows.
        AttemptEntity disjoint = AttemptEntity.builder().nodeAllowedItemTypes("COIN_MULTIPLIER").build();
        ItemReservationPolicy narrowedOut = NodeItemPolicyRules.itemPolicy(versionPolicy, disjoint, true);
        assertThat(narrowedOut.itemsAllowed()).isFalse();
        assertThat(narrowedOut.allowedEffects()).isEmpty();

        AttemptEntity same = AttemptEntity.builder().nodeAllowedItemTypes("SHIELD").build();
        ItemReservationPolicy kept = NodeItemPolicyRules.itemPolicy(versionPolicy, same, true);
        assertThat(kept.itemsAllowed()).isTrue();
        assertThat(kept.allowedEffects()).containsExactly("SHIELD");
        assertThat(kept.maxItemsPerAttempt()).isEqualTo(2);

        AttemptEntity emptyList = AttemptEntity.builder().nodeAllowedItemTypes("").build();
        ItemReservationPolicy none = NodeItemPolicyRules.itemPolicy(versionPolicy, emptyList, true);
        assertThat(none.itemsAllowed()).isFalse();
        assertThat(none.allowedEffects()).isEmpty();

        AttemptEntity closedVersion = AttemptEntity.builder().nodeAllowedItemTypes("SHIELD").build();
        assertThat(NodeItemPolicyRules.itemPolicy(
                new ItemReservationPolicy(false, List.of(), 0), closedVersion, true).allowedEffects())
                .isEmpty();

        AttemptEntity noList = AttemptEntity.builder().nodeItemsAllowed(Boolean.TRUE).build();
        ItemReservationPolicy versionEffects = NodeItemPolicyRules.itemPolicy(versionPolicy, noList, true);
        assertThat(versionEffects.itemsAllowed()).isTrue();
        assertThat(versionEffects.allowedEffects()).containsExactly("SHIELD");

        AttemptEntity noListForbidden = AttemptEntity.builder().nodeItemsAllowed(Boolean.FALSE).build();
        assertThat(NodeItemPolicyRules.itemPolicy(versionPolicy, noListForbidden, true).itemsAllowed()).isFalse();

        assertThat(NodeItemPolicyRules.itemPolicy(versionPolicy, new AttemptEntity(), true)).isEqualTo(versionPolicy);
    }

    @Test
    @DisplayName("with the node item override disabled the frozen list still narrows the version")
    void disabledNodeItemOverrideKeepsTheVersionRules() {
        ItemReservationPolicy versionPolicy = new ItemReservationPolicy(true, List.of("SHIELD"), 2);
        AttemptEntity nodeList = AttemptEntity.builder().nodeAllowedItemTypes("COIN_MULTIPLIER").build();

        // The frozen list narrowed the version before this override existed, so switching the
        // override off must not widen it back.
        assertThat(NodeItemPolicyRules.itemPolicy(versionPolicy, nodeList, false).itemsAllowed()).isFalse();

        AttemptEntity declined = AttemptEntity.builder().itemsDeclined(Boolean.TRUE).build();
        assertThat(NodeItemPolicyRules.itemPolicy(versionPolicy, declined, false).itemsAllowed()).isFalse();

        // The node's own on/off switch is the only surface this flag owns.
        AttemptEntity nodeOff = AttemptEntity.builder().nodeItemsAllowed(Boolean.FALSE).build();
        assertThat(NodeItemPolicyRules.itemPolicy(versionPolicy, nodeOff, false)).isEqualTo(versionPolicy);
    }

    @Test
    @DisplayName("an exam closes at the student's frozen close, not at the version due date")
    void examClosedUsesTheFrozenStudentClose() {
        LocalDateTime now = LocalDateTime.of(2026, 10, 21, 12, 0);
        ChallengeVersionEntity dueSoon = version(null, null);
        dueSoon.setDueDate(now.plusMinutes(5));
        AttemptEntity reopened = AttemptEntity.builder().effectiveClosesAt(now.plusMinutes(30)).build();

        assertThat(NodeParameterRules.examClosed(reopened, dueSoon, fixed(now.plusMinutes(10)))).isFalse();
        assertThat(NodeParameterRules.examClosed(reopened, dueSoon, fixed(now.plusMinutes(30)))).isTrue();
    }

    @Test
    @DisplayName("after-close results stay hidden until the student's frozen close, not the version due date")
    void resultsHiddenUsesTheFrozenStudentClose() {
        LocalDateTime due = LocalDateTime.of(2026, 10, 21, 12, 0);
        ChallengeVersionEntity version = version(null, null);
        version.setDueDate(due);
        version.setResultsVisibility(ResultsVisibility.AFTER_CLOSE);
        AttemptEntity reopened = AttemptEntity.builder().effectiveClosesAt(due.plusHours(2)).build();

        // Due dates are zoneless Buenos Aires times (UTC-3); the test clock runs in UTC.
        assertThat(NodeParameterRules.resultsHidden(reopened, version, fixed(due.plusHours(4)))).isTrue();
        assertThat(NodeParameterRules.resultsHidden(reopened, version, fixed(due.plusHours(6)))).isFalse();
    }

    @Test
    @DisplayName("resultsVisibleAt returns the effective end for an open exam and null once closed")
    void resultsVisibleAtForExamAttempts() {
        LocalDateTime now = LocalDateTime.of(2026, 10, 21, 12, 0);
        LocalDateTime expires = now.plusMinutes(30);
        ChallengeVersionEntity unlimited = version(null, null);
        AttemptEntity exam = AttemptEntity.builder().isExam(true).expiresAt(expires).build();

        assertThat(NodeParameterRules.resultsVisibleAt(exam, unlimited, fixed(now)))
                .isEqualTo(expires.toInstant(ZONE));
        assertThat(NodeParameterRules.resultsVisibleAt(exam, unlimited, fixed(expires)))
                .isNull();

        AttemptEntity nodeExam = AttemptEntity.builder().nodeExamMode(Boolean.TRUE).expiresAt(expires).build();
        assertThat(NodeParameterRules.resultsVisibleAt(nodeExam, unlimited, fixed(now)))
                .isEqualTo(expires.toInstant(ZONE));

        AttemptEntity noDeadline = AttemptEntity.builder().isExam(true).build();
        assertThat(NodeParameterRules.resultsVisibleAt(noDeadline, unlimited, fixed(now)))
                .isNull();
    }

    @Test
    @DisplayName("resultsVisibleAt returns the Buenos Aires close instant for AFTER_CLOSE and null when visible")
    void resultsVisibleAtForAfterCloseAndVisibleAttempts() {
        ZoneId argentina = ZoneId.of("America/Argentina/Buenos_Aires");
        LocalDateTime due = LocalDateTime.of(2026, 10, 21, 12, 0);
        ChallengeVersionEntity afterClose = version(null, null);
        afterClose.setDueDate(due);
        afterClose.setResultsVisibility(ResultsVisibility.AFTER_CLOSE);

        AttemptEntity regular = new AttemptEntity();
        assertThat(NodeParameterRules.resultsVisibleAt(regular, afterClose, fixed(due.plusHours(1))))
                .isEqualTo(due.atZone(argentina).toInstant());
        assertThat(NodeParameterRules.resultsVisibleAt(regular, afterClose, fixed(due.plusHours(4))))
                .isNull();

        ChallengeVersionEntity noDue = version(null, null);
        noDue.setResultsVisibility(ResultsVisibility.AFTER_CLOSE);
        assertThat(NodeParameterRules.resultsVisibleAt(regular, noDue, fixed(due)))
                .isNull();

        ChallengeVersionEntity immediate = version(null, null);
        immediate.setResultsVisibility(ResultsVisibility.ON_CORRECTION);
        assertThat(NodeParameterRules.resultsVisibleAt(regular, immediate, fixed(due)))
                .isNull();
    }

    @Test
    @DisplayName("open exam visibility honors IMMEDIATE and manual publication while keeping ON_CORRECTION and null hidden")
    void openExamVisibilityHonorsImmediateAndManualPublication() {
        LocalDateTime now = LocalDateTime.of(2026, 10, 21, 12, 0);
        LocalDateTime expires = now.plusMinutes(30);
        Clock clock = fixed(now);

        AttemptEntity openExam = AttemptEntity.builder().isExam(true).expiresAt(expires).build();

        ChallengeVersionEntity immediateVersion = version(null, null);
        immediateVersion.setResultsVisibility(ResultsVisibility.IMMEDIATE);
        assertThat(NodeParameterRules.resultsHidden(openExam, immediateVersion, clock)).isFalse();
        assertThat(NodeParameterRules.resultsVisibleAt(openExam, immediateVersion, clock)).isNull();

        ChallengeVersionEntity onCorrectionVersion = version(null, null);
        onCorrectionVersion.setResultsVisibility(ResultsVisibility.ON_CORRECTION);
        assertThat(NodeParameterRules.resultsHidden(openExam, onCorrectionVersion, clock)).isTrue();
        assertThat(NodeParameterRules.resultsVisibleAt(openExam, onCorrectionVersion, clock))
                .isEqualTo(expires.toInstant(ZONE));

        ChallengeVersionEntity nullVisibilityVersion = version(null, null);
        assertThat(NodeParameterRules.resultsHidden(openExam, nullVisibilityVersion, clock)).isTrue();
        assertThat(NodeParameterRules.resultsVisibleAt(openExam, nullVisibilityVersion, clock))
                .isEqualTo(expires.toInstant(ZONE));
        assertThat(NodeParameterRules.resultsHidden(openExam, null, clock)).isTrue();
        assertThat(NodeParameterRules.resultsVisibleAt(openExam, null, clock))
                .isEqualTo(expires.toInstant(ZONE));

        AttemptEntity publishedOpenExam = AttemptEntity.builder()
                .isExam(true)
                .expiresAt(expires)
                .resultsPublishedAt(now.toInstant(ZONE))
                .build();
        assertThat(NodeParameterRules.resultsHidden(publishedOpenExam, onCorrectionVersion, clock)).isFalse();
        assertThat(NodeParameterRules.resultsVisibleAt(publishedOpenExam, onCorrectionVersion, clock)).isNull();
    }
}
