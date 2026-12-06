package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.challenges.model.ChallengeSettings;
import ar.edu.utn.frc.tup.p4.shared.domain.model.ItemReservationPolicy;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The item rules the reservation follows, from the version and the node decisions. The opening
 * reads them from the attempt it froze and the student's pre-opening read (#489) from the gate:
 * both must answer the same for the same inputs.
 */
@DisplayName("NodeItemPolicyRules")
class NodeItemPolicyRulesTest {

    private static final ItemReservationPolicy SHIELD_OR_XP =
            new ItemReservationPolicy(true, List.of("SHIELD", "BOOST_XP"), 2);

    static Stream<Arguments> inputs() {
        List<ItemReservationPolicy> versions = List.of(
                ItemReservationPolicy.unrestricted(),
                ItemReservationPolicy.disabled(),
                SHIELD_OR_XP,
                new ItemReservationPolicy(true, List.of(), 1));
        Boolean[] declined = {null, false, true};
        Boolean[] switches = {null, true, false};
        String[] lists = {null, "", "SHIELD", "BOOST_COINS", "SHIELD,BOOST_COINS", " SHIELD , ,BOOST_XP "};
        List<Arguments> cases = new ArrayList<>();
        for (ItemReservationPolicy version : versions) {
            for (Boolean decline : declined) {
                for (Boolean nodeSwitch : switches) {
                    for (String list : lists) {
                        for (boolean override : new boolean[] {true, false}) {
                            cases.add(Arguments.of(version, decline, nodeSwitch, list, override));
                        }
                    }
                }
            }
        }
        return cases.stream();
    }

    @ParameterizedTest(name = "version {0}, declined {1}, switch {2}, list [{3}], override {4}")
    @MethodSource("inputs")
    @DisplayName("the read from loose node decisions equals the one from the frozen attempt")
    void looseDecisionsEqualTheFrozenAttempt(ItemReservationPolicy version, Boolean declined,
            Boolean nodeSwitch, String list, boolean override) {
        AttemptEntity frozen = AttemptEntity.builder().effectiveRetries(0)
                .itemsDeclined(declined).nodeItemsAllowed(nodeSwitch).nodeAllowedItemTypes(list).build();

        assertThat(NodeItemPolicyRules.itemPolicy(version, declined, nodeSwitch, list, override))
                .isEqualTo(NodeItemPolicyRules.itemPolicy(version, frozen, override));
    }

    @ParameterizedTest(name = "version {0}, switch {2}, list [{3}], override {4}")
    @MethodSource("inputs")
    @DisplayName("without an explicit node enable the node never grants an effect the version forbids")
    void nodeNeverWidensTheVersion(ItemReservationPolicy version, Boolean declined,
            Boolean nodeSwitch, String list, boolean override) {
        ItemReservationPolicy effective = NodeItemPolicyRules.itemPolicy(version, declined, nodeSwitch, list, override);

        if (override && Boolean.TRUE.equals(nodeSwitch) && list != null && !list.isBlank()) {
            return;
        }
        if (!version.itemsAllowed()) {
            assertThat(effective.itemsAllowed()).isFalse();
        }
        if (effective.itemsAllowed()) {
            assertThat(effective.allowedEffects()).allSatisfy(effect ->
                    assertThat(version.permitsEffect(effect)).isTrue());
            assertThat(effective.maxItemsPerAttempt()).isEqualTo(version.maxItemsPerAttempt());
        }
    }

    @ParameterizedTest(name = "version {0}, switch {2}, list [{3}], override {4}")
    @MethodSource("inputs")
    @DisplayName("a student who enters without items gets none, whatever the version and node say")
    void declinedAlwaysWins(ItemReservationPolicy version, Boolean declined,
            Boolean nodeSwitch, String list, boolean override) {
        ItemReservationPolicy effective = NodeItemPolicyRules.itemPolicy(version, true, nodeSwitch, list, override);

        assertThat(effective).isEqualTo(ItemReservationPolicy.disabled());
    }

    @Test
    @DisplayName("no node decision leaves the version as it is")
    void noNodeDecisionKeepsTheVersion() {
        assertThat(NodeItemPolicyRules.itemPolicy(SHIELD_OR_XP, null, null, null, true)).isEqualTo(SHIELD_OR_XP);
    }

    @Test
    @DisplayName("an empty node list forbids every item")
    void emptyListForbidsEverything() {
        assertThat(NodeItemPolicyRules.itemPolicy(SHIELD_OR_XP, null, null, "", true).itemsAllowed()).isFalse();
    }

    @Test
    @DisplayName("a node list is intersected with the version and keeps its maximum")
    void listIsIntersected() {
        ItemReservationPolicy effective = NodeItemPolicyRules.itemPolicy(
                SHIELD_OR_XP, null, null, "SHIELD,BOOST_COINS", true);

        assertThat(effective.allowedEffects()).containsExactly("SHIELD");
        assertThat(effective.maxItemsPerAttempt()).isEqualTo(2);
    }

    @Test
    @DisplayName("a node list that shares nothing with the version forbids every item")
    void disjointListForbidsEverything() {
        assertThat(NodeItemPolicyRules.itemPolicy(SHIELD_OR_XP, null, null, "BOOST_COINS", true).itemsAllowed())
                .isFalse();
    }

    @Test
    @DisplayName("an explicit node enable with a list turns items on over a version with items off")
    void explicitEnableOverridesVersionOff() {
        ItemReservationPolicy effective = NodeItemPolicyRules.itemPolicy(
                ItemReservationPolicy.disabled(), null, true, "SHIELD,BOOST_COINS", true);

        assertThat(effective.itemsAllowed()).isTrue();
        assertThat(effective.allowedEffects()).containsExactly("SHIELD", "BOOST_COINS");
        assertThat(effective.maxItemsPerAttempt()).isEqualTo(ChallengeSettings.MAX_ITEMS_PER_ATTEMPT);
    }

    @Test
    @DisplayName("an explicit node enable replaces a narrower version list and keeps its maximum")
    void explicitEnableReplacesVersionList() {
        ItemReservationPolicy effective = NodeItemPolicyRules.itemPolicy(
                SHIELD_OR_XP, null, true, "SHIELD,BOOST_COINS,FREEZE", true);

        assertThat(effective.allowedEffects()).containsExactly("SHIELD", "BOOST_COINS", "FREEZE");
        assertThat(effective.maxItemsPerAttempt()).isEqualTo(2);
    }

    @Test
    @DisplayName("a node list without the explicit enable still intersects, even over items off")
    void listWithoutEnableStillIntersects() {
        assertThat(NodeItemPolicyRules.itemPolicy(SHIELD_OR_XP, null, null, "SHIELD,BOOST_COINS", true)
                .allowedEffects()).containsExactly("SHIELD");
        assertThat(NodeItemPolicyRules.itemPolicy(ItemReservationPolicy.disabled(), null, null, "SHIELD", true)
                .itemsAllowed()).isFalse();
    }

    @Test
    @DisplayName("an exam never takes the explicit enable, from loose decisions or a frozen attempt")
    void examIgnoresTheExplicitEnable() {
        ItemReservationPolicy off = ItemReservationPolicy.disabled();
        assertThat(NodeItemPolicyRules.itemPolicy(off, null, true, "SHIELD", true, true)).isEqualTo(off);
        assertThat(NodeItemPolicyRules.itemPolicy(SHIELD_OR_XP, null, true, "SHIELD", true, true)).isEqualTo(off);
        AttemptEntity exam = AttemptEntity.builder().effectiveRetries(0).isExam(true)
                .nodeItemsAllowed(true).nodeAllowedItemTypes("SHIELD").build();
        AttemptEntity nodeExam = AttemptEntity.builder().effectiveRetries(0).nodeExamMode(true)
                .nodeItemsAllowed(true).nodeAllowedItemTypes("SHIELD").build();
        assertThat(NodeItemPolicyRules.itemPolicy(off, exam, true)).isEqualTo(off);
        assertThat(NodeItemPolicyRules.itemPolicy(off, nodeExam, true)).isEqualTo(off);
    }

    @Test
    @DisplayName("node FALSE, empty list, a declined student or a disabled override never widen")
    void explicitEnableBoundaries() {
        ItemReservationPolicy off = ItemReservationPolicy.disabled();
        assertThat(NodeItemPolicyRules.itemPolicy(off, null, false, "SHIELD", true).itemsAllowed()).isFalse();
        assertThat(NodeItemPolicyRules.itemPolicy(off, null, true, "", true).itemsAllowed()).isFalse();
        assertThat(NodeItemPolicyRules.itemPolicy(off, true, true, "SHIELD", true).itemsAllowed()).isFalse();
        assertThat(NodeItemPolicyRules.itemPolicy(off, null, true, "SHIELD", false).itemsAllowed()).isFalse();
        assertThat(NodeItemPolicyRules.itemPolicy(SHIELD_OR_XP, null, true, "BOOST_COINS", false).itemsAllowed())
                .isFalse();
    }

    @ParameterizedTest(name = "override {0}")
    @ValueSource(booleans = {true, false})
    @DisplayName("the node switch only turns the items off when the override applies")
    void switchDependsOnTheOverride(boolean override) {
        assertThat(NodeItemPolicyRules.itemPolicy(SHIELD_OR_XP, null, false, null, override).itemsAllowed())
                .isEqualTo(!override);
    }

    @ParameterizedTest(name = "attempt {0}")
    @NullSource
    @DisplayName("without an attempt the version rules apply")
    void withoutAttemptTheVersionApplies(AttemptEntity attempt) {
        assertThat(NodeItemPolicyRules.itemPolicy(SHIELD_OR_XP, attempt, true)).isEqualTo(SHIELD_OR_XP);
    }

    // ------------------------------------------------------------ version item rules

    @Test
    @DisplayName("a version saved before item settings existed allows every item")
    void legacyVersionAllowsEverything() {
        assertThat(VersionItemPolicy.of(version(null, null, null))).isEqualTo(ItemReservationPolicy.unrestricted());
    }

    @ParameterizedTest(name = "stored effects \"{0}\"")
    @ValueSource(strings = {"", "   "})
    @DisplayName("blank stored effects on a version without the switch still allow every item")
    void blankEffectsAllowEverything(String effects) {
        assertThat(VersionItemPolicy.of(version(null, effects, null))).isEqualTo(ItemReservationPolicy.unrestricted());
    }

    @Test
    @DisplayName("a version that takes no items reserves none")
    void versionWithoutItems() {
        assertThat(VersionItemPolicy.of(version(false, null, null)).itemsAllowed()).isFalse();
    }

    @Test
    @DisplayName("a version list and maximum become the reservation rules")
    void versionListAndMaximum() {
        ItemReservationPolicy policy = VersionItemPolicy.of(version(true, "SHIELD,BOOST_XP", 2));

        assertThat(policy.itemsAllowed()).isTrue();
        assertThat(policy.allowedEffects()).containsExactlyInAnyOrder("SHIELD", "BOOST_XP");
        assertThat(policy.maxItemsPerAttempt()).isEqualTo(2);
    }

    @Test
    @DisplayName("a version with effects but no switch takes the effects")
    void effectsWithoutSwitch() {
        ItemReservationPolicy policy = VersionItemPolicy.of(version(null, "BOOST_COINS", null));

        assertThat(policy.allowedEffects()).contains("BOOST_COINS");
    }

    @Test
    @DisplayName("the version rules feed the node rules exactly as the opening does")
    void versionFeedsTheNodeRules() {
        ChallengeVersionEntity version = version(true, "SHIELD,BOOST_XP", 1);
        AttemptEntity frozen = AttemptEntity.builder().effectiveRetries(0).nodeAllowedItemTypes("BOOST_XP").build();

        ItemReservationPolicy effective = NodeItemPolicyRules.itemPolicy(VersionItemPolicy.of(version), frozen, true);

        assertThat(effective.allowedEffects()).containsExactly("BOOST_XP");
        assertThat(effective.maxItemsPerAttempt()).isEqualTo(1);
    }

    private static ChallengeVersionEntity version(Boolean itemsAllowed, String effects, Integer max) {
        ChallengeVersionEntity version = new ChallengeVersionEntity();
        version.setItemsAllowed(itemsAllowed);
        version.setAllowedItemEffects(effects);
        version.setMaxItemsPerAttempt(max);
        return version;
    }
}
