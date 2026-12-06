package ar.edu.utn.frc.tup.p4.shared.domain.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Verifies that attempt item rules remain immutable after provisioning. */
class ItemReservationPolicyTest {

    @Test
    void copiesAllowedEffectsAtConstructionTime() {
        List<String> effects = new ArrayList<>(List.of("ABSORB_FAILURE"));

        ItemReservationPolicy policy = new ItemReservationPolicy(true, effects, 1);
        effects.add("PROTECT_LIFE");

        assertThat(policy.allowedEffects()).containsExactly("ABSORB_FAILURE");
    }

    @Test
    void exposesAnUnmodifiableEffectList() {
        ItemReservationPolicy policy = new ItemReservationPolicy(
                true, List.of("ABSORB_FAILURE"), null);

        assertThatThrownBy(() -> policy.allowedEffects().add("PROTECT_LIFE"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void unrestrictedPolicyAllowsEveryEffectWithoutAnItemLimit() {
        ItemReservationPolicy policy = ItemReservationPolicy.unrestricted();

        assertThat(policy.itemsAllowed()).isTrue();
        assertThat(policy.allowedEffects()).isEmpty();
        assertThat(policy.maxItemsPerAttempt()).isNull();
    }

    @Test
    void disabledPolicyDisallowsItemsWithZeroCount() {
        ItemReservationPolicy policy = ItemReservationPolicy.disabled();

        assertThat(policy.itemsAllowed()).isFalse();
        assertThat(policy.allowedEffects()).isEmpty();
        assertThat(policy.maxItemsPerAttempt()).isZero();
    }

    @Test
    void permitsEffectReturnsFalseWhenItemsAreDisallowed() {
        ItemReservationPolicy policy = ItemReservationPolicy.disabled();

        assertThat(policy.permitsEffect("SHIELD")).isFalse();
        assertThat(policy.permitsEffect("ABSORB_FAILURE")).isFalse();
        assertThat(policy.permitsEffect(null)).isFalse();
    }

    @Test
    void permitsEffectReturnsTrueForAnyNonNullEffectInUnrestrictedPolicy() {
        ItemReservationPolicy policy = ItemReservationPolicy.unrestricted();

        assertThat(policy.permitsEffect("SHIELD")).isTrue();
        assertThat(policy.permitsEffect("BOOST_XP")).isTrue();
        assertThat(policy.permitsEffect("CUSTOM_EFFECT")).isTrue();
        assertThat(policy.permitsEffect(null)).isFalse();
    }

    @Test
    void permitsEffectMatchesConfiguredEffectsCaseInsensitively() {
        ItemReservationPolicy policy = new ItemReservationPolicy(
                true, List.of("SHIELD", "BOOST_XP"), 2);

        assertThat(policy.permitsEffect("SHIELD")).isTrue();
        assertThat(policy.permitsEffect("shield")).isTrue();
        assertThat(policy.permitsEffect("  SHIELD  ")).isTrue();
        assertThat(policy.permitsEffect("BOOST_XP")).isTrue();
        assertThat(policy.permitsEffect("boost_xp")).isTrue();
        assertThat(policy.permitsEffect("  boost_xp  ")).isTrue();
        assertThat(policy.permitsEffect("BOOST_COINS")).isFalse();
        assertThat(policy.permitsEffect("")).isFalse();
        assertThat(policy.permitsEffect("   ")).isFalse();
        assertThat(policy.permitsEffect(null)).isFalse();
    }

    @Test
    void permitsCountEnforcesAttemptBoundaryWhenConfigured() {
        ItemReservationPolicy policy = new ItemReservationPolicy(
                true, List.of("SHIELD"), 2);

        assertThat(policy.permitsCount(-1)).isFalse();
        assertThat(policy.permitsCount(0)).isTrue();
        assertThat(policy.permitsCount(1)).isTrue();
        assertThat(policy.permitsCount(2)).isTrue();
        assertThat(policy.permitsCount(3)).isFalse();
    }

    @Test
    void permitsCountAllowsAnyNonNegativeCountWhenMaxItemsIsNull() {
        ItemReservationPolicy policy = ItemReservationPolicy.unrestricted();

        assertThat(policy.permitsCount(-1)).isFalse();
        assertThat(policy.permitsCount(0)).isTrue();
        assertThat(policy.permitsCount(1)).isTrue();
        assertThat(policy.permitsCount(10)).isTrue();
    }

    @Test
    void permitsCountRejectsPositiveCountWhenItemsDisallowed() {
        ItemReservationPolicy policy = ItemReservationPolicy.disabled();

        assertThat(policy.permitsCount(-1)).isFalse();
        assertThat(policy.permitsCount(0)).isTrue();
        assertThat(policy.permitsCount(1)).isFalse();
    }
}
