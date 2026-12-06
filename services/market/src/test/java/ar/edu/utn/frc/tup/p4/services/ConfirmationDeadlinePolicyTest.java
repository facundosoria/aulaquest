package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.services.impl.ConfirmationDeadlinePolicy;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit coverage for {@link ConfirmationDeadlinePolicy} (US-7697 T03): the
 * deadline is {@code holdExpiresAt - margin} in UTC, legacy rows without
 * {@code holdExpiresAt} fall back to {@code updatedAt} in the clock zone.
 */
class ConfirmationDeadlinePolicyTest {

    private static final long MARGIN_SECONDS = 90;

    /** 15:00 UTC seen from a server in ART (UTC-3), where the local time is 12:00. */
    private static final Clock ART_CLOCK = Clock.fixed(Instant.parse("2026-10-05T15:00:00Z"),
            ZoneId.of("America/Argentina/Cordoba"));

    private static final LocalDateTime NOW_UTC = LocalDateTime.of(2026, 10, 5, 15, 0, 0);
    private static final LocalDateTime NOW_LOCAL = LocalDateTime.of(2026, 10, 5, 12, 0, 0);

    private final ConfirmationDeadlinePolicy policy = new ConfirmationDeadlinePolicy(ART_CLOCK, MARGIN_SECONDS,
            0.3, 300L);

    private static OrderEntity orderExpiringAt(LocalDateTime holdExpiresAt) {
        return OrderEntity.builder().organizationId(TestOrganizations.ORG_A).id(1L).status(OrderStatus.ITEM_PROVISION_REQUESTED)
                .holdExpiresAt(holdExpiresAt).build();
    }

    private static OrderEntity orderWithGrantAndExpiry(LocalDateTime grantedAtLocal, LocalDateTime holdExpiresAtUtc) {
        return OrderEntity.builder().organizationId(TestOrganizations.ORG_A).id(1L)
                .status(OrderStatus.ITEM_PROVISION_REQUESTED)
                .holdGrantedAt(grantedAtLocal)
                .updatedAt(grantedAtLocal)
                .holdExpiresAt(holdExpiresAtUtc)
                .build();
    }

    private static OrderEntity legacyOrderUpdatedAt(LocalDateTime updatedAt) {
        return OrderEntity.builder().organizationId(TestOrganizations.ORG_A).id(1L).status(OrderStatus.ITEM_PROVISION_REQUESTED)
                .createdAt(updatedAt)
                .updatedAt(updatedAt).build();
    }

    @ParameterizedTest
    @EnumSource(value = OrderStatus.class, names = "ITEM_PROVISION_REQUESTED", mode = EnumSource.Mode.EXCLUDE)
    void isPastRequestedDeadline_shouldBeFalse_whenTheOrderIsNotAwaitingTheCredit(OrderStatus status) {
        OrderEntity provisioned = OrderEntity.builder().organizationId(TestOrganizations.ORG_A).id(1L).status(status)
                .holdExpiresAt(NOW_UTC.plusSeconds(30)).build();

        assertThat(policy.isPastRequestedDeadline(provisioned)).isFalse();
    }

    @Test
    void isPastRequestedDeadline_shouldBeTrue_whenHoldExpiresWithinTheMargin() {
        assertThat(policy.isPastRequestedDeadline(orderExpiringAt(NOW_UTC.plusSeconds(89)))).isTrue();
    }

    @Test
    void isPastRequestedDeadline_shouldBeFalse_whenTheDeadlineIsStillAhead() {
        assertThat(policy.isPastRequestedDeadline(orderExpiringAt(NOW_UTC.plusSeconds(91)))).isFalse();
    }

    @Test
    void isPastRequestedDeadline_shouldBeFalse_exactlyAtTheDeadline() {
        assertThat(policy.isPastRequestedDeadline(orderExpiringAt(NOW_UTC.plusSeconds(MARGIN_SECONDS)))).isFalse();
    }

    @Test
    void isPastRequestedDeadline_shouldCompareHoldExpiresAtInUtc_notInTheClockZone() {
        // 12:05 would be ahead of the ART local time, but holdExpiresAt is UTC: 12:05 UTC is long past.
        assertThat(policy.isPastRequestedDeadline(orderExpiringAt(NOW_LOCAL.plusMinutes(5)))).isTrue();
    }

    @Test
    void isPastRequestedDeadline_shouldUseUpdatedAtInTheClockZone_whenHoldExpiresAtIsMissing() {
        assertThat(policy.isPastRequestedDeadline(legacyOrderUpdatedAt(NOW_LOCAL.minusSeconds(211)))).isTrue();
        assertThat(policy.isPastRequestedDeadline(legacyOrderUpdatedAt(NOW_LOCAL.minusSeconds(209)))).isFalse();
    }

    @Test
    void isPastRequestedDeadline_shouldBeFalse_whenNoTimestampIsKnown() {
        assertThat(policy.isPastRequestedDeadline(OrderEntity.builder().organizationId(TestOrganizations.ORG_A).id(1L)
                .status(OrderStatus.ITEM_PROVISION_REQUESTED).build())).isFalse();
    }

    @Test
    void isPastRequestedDeadline_shouldBeFalseRightAfterGrant_whenHoldLifetimeIs60Seconds() {
        OrderEntity order = orderWithGrantAndExpiry(NOW_LOCAL, NOW_UTC.plusSeconds(60));

        assertThat(policy.isPastRequestedDeadline(order)).isFalse();
        assertThat(policy.isPastRequestedDeadline(
                orderWithGrantAndExpiry(NOW_LOCAL.minusSeconds(42), NOW_UTC.plusSeconds(18)))).isFalse();
        assertThat(policy.isPastRequestedDeadline(
                orderWithGrantAndExpiry(NOW_LOCAL.minusSeconds(43), NOW_UTC.plusSeconds(17)))).isTrue();
    }

    @Test
    void isPastRequestedDeadline_shouldKeep90SecondMargin_whenHoldLifetimeIs300Seconds() {
        assertThat(policy.isPastRequestedDeadline(
                orderWithGrantAndExpiry(NOW_LOCAL.minusSeconds(210), NOW_UTC.plusSeconds(90)))).isFalse();
        assertThat(policy.isPastRequestedDeadline(
                orderWithGrantAndExpiry(NOW_LOCAL.minusSeconds(211), NOW_UTC.plusSeconds(89)))).isTrue();
    }

    @Test
    void isPastRequestedDeadline_shouldCapMarginAtConfigured90Seconds_whenHoldLifetimeIs86400Seconds() {
        assertThat(policy.isPastRequestedDeadline(
                orderWithGrantAndExpiry(NOW_LOCAL.minusSeconds(86310), NOW_UTC.plusSeconds(90)))).isFalse();
        assertThat(policy.isPastRequestedDeadline(
                orderWithGrantAndExpiry(NOW_LOCAL.minusSeconds(86311), NOW_UTC.plusSeconds(89)))).isTrue();
    }

    @Test
    void isPastRequestedDeadline_shouldFallBackToConfiguredMargin_whenHoldLifetimeIsUnknown() {
        assertThat(policy.isPastRequestedDeadline(orderExpiringAt(NOW_UTC.plusSeconds(90)))).isFalse();
        assertThat(policy.isPastRequestedDeadline(orderExpiringAt(NOW_UTC.plusSeconds(89)))).isTrue();
    }

    @Test
    @DisplayName("effectiveMarginSeconds uses holdGrantedAt so bumped updatedAt does not collapse margin")
    void effectiveMarginSeconds_shouldUseHoldGrantedAt_whenUpdatedAtIsBumpedNearExpiry() {
        Instant nowUtc = ART_CLOCK.instant();
        LocalDateTime expiry = LocalDateTime.ofInstant(nowUtc.plusSeconds(5), ZoneOffset.UTC);
        LocalDateTime grantedAt = LocalDateTime.ofInstant(nowUtc.minusSeconds(295), ART_CLOCK.getZone());
        LocalDateTime updated = LocalDateTime.ofInstant(nowUtc, ART_CLOCK.getZone());

        OrderEntity order = OrderEntity.builder()
                .organizationId(TestOrganizations.ORG_A)
                .holdGrantedAt(grantedAt)
                .updatedAt(updated)
                .holdExpiresAt(expiry)
                .build();

        assertThat(policy.effectiveMarginSeconds(order)).isEqualTo(90L);
    }

    @Test
    void constructor_shouldFailFast_whenTheMarginIsNegative() {
        assertThatThrownBy(() -> new ConfirmationDeadlinePolicy(ART_CLOCK, -1, 0.3, 300L))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("purchase.confirmation-deadline.margin-seconds");
    }

    @ParameterizedTest
    @ValueSource(longs = {0, 299, 300, 301, 600})
    void constructor_shouldAcceptAnyNonNegativeMargin(long margin) {
        assertThatCode(() -> new ConfirmationDeadlinePolicy(ART_CLOCK, margin, 0.3, 300L))
                .doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(doubles = {0.0, -0.1, 1.0, 1.5, Double.NaN, Double.POSITIVE_INFINITY})
    void constructor_shouldFailFast_whenMaxMarginRatioIsOutsideOpenUnitInterval(double ratio) {
        assertThatThrownBy(() -> new ConfirmationDeadlinePolicy(ART_CLOCK, MARGIN_SECONDS, ratio, 300))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("purchase.confirmation-deadline.max-margin-ratio");
    }

    @ParameterizedTest
    @ValueSource(longs = {0, -1})
    void constructor_shouldFailFast_whenDefaultTtlSecondsIsNotPositive(long defaultTtl) {
        assertThatThrownBy(() -> new ConfirmationDeadlinePolicy(ART_CLOCK, MARGIN_SECONDS, 0.3, defaultTtl))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("market.holds.direct-purchase.default-ttl-seconds");
    }

    @Test
    void customDefaultTtlAndRatio_shouldDriveLegacyFallbackAndPinning() {
        ConfirmationDeadlinePolicy customPolicy = new ConfirmationDeadlinePolicy(ART_CLOCK, 90, 0.25, 120);
        OrderEntity legacyOrder = legacyOrderUpdatedAt(NOW_LOCAL);

        customPolicy.pinLegacyHoldExpiry(legacyOrder);

        assertThat(legacyOrder.getHoldExpiresAt()).isEqualTo(NOW_UTC.plusSeconds(120));
        // Pinning also records holdGrantedAt = updatedAt, so the margin is min(90, floor(120 * 0.25)) = 30 s.
        assertThat(legacyOrder.getHoldGrantedAt()).isEqualTo(NOW_LOCAL);
        assertThat(customPolicy.effectiveMarginSeconds(legacyOrder)).isEqualTo(30L);
        assertThat(customPolicy.cutoffs().provisionedUpdatedBefore()).isEqualTo(NOW_LOCAL.minusSeconds(120));
        assertThat(customPolicy.cutoffs().requestedUpdatedBefore()).isEqualTo(NOW_LOCAL.minusSeconds(90));
    }

    @Test
    void cutoffs_shouldShiftRequestedByTheMarginAndProvisionedByNothing() {
        ConfirmationDeadlinePolicy.Cutoffs cutoffs = policy.cutoffs();

        assertThat(cutoffs.requestedHoldExpiresBefore()).isEqualTo(NOW_UTC.plusSeconds(MARGIN_SECONDS));
        assertThat(cutoffs.requestedUpdatedBefore()).isEqualTo(NOW_LOCAL.minusSeconds(300 - MARGIN_SECONDS));
        assertThat(cutoffs.provisionedHoldExpiresBefore()).isEqualTo(NOW_UTC);
        assertThat(cutoffs.provisionedUpdatedBefore()).isEqualTo(NOW_LOCAL.minusSeconds(300));
    }

    @Test
    void pinLegacyHoldExpiry_shouldSetExpectedUtcValue_whenHoldExpiresAtIsNullAndUpdatedAtIsSet() {
        // Given: orden legacy sin holdExpiresAt y updatedAt a las 12:00 en ART (15:00 UTC)
        OrderEntity order = legacyOrderUpdatedAt(NOW_LOCAL);

        // When: se fija la expiración del hold legacy
        policy.pinLegacyHoldExpiry(order);

        // Then: holdExpiresAt queda fijado a updatedAt + HOLD_TTL (300 s) convertido a UTC (15:05:00)
        // y holdGrantedAt toma updatedAt, como el backfill de V47
        assertThat(order.getHoldExpiresAt()).isEqualTo(NOW_UTC.plusSeconds(300));
        assertThat(order.getHoldGrantedAt()).isEqualTo(NOW_LOCAL);
    }

    @Test
    void pinLegacyHoldExpiry_shouldLeaveExistingHoldExpiresAtUntouched() {
        // Given: orden con holdExpiresAt preexistente
        LocalDateTime existingExpiry = NOW_UTC.plusHours(1);
        OrderEntity order = OrderEntity.builder()
                .organizationId(TestOrganizations.ORG_A)
                .id(1L)
                .status(OrderStatus.ITEM_PROVISION_REQUESTED)
                .holdExpiresAt(existingExpiry)
                .updatedAt(NOW_LOCAL)
                .build();

        // When: se llama a pinLegacyHoldExpiry
        policy.pinLegacyHoldExpiry(order);

        // Then: holdExpiresAt no se modifica y holdGrantedAt tampoco se completa
        assertThat(order.getHoldExpiresAt()).isEqualTo(existingExpiry);
        assertThat(order.getHoldGrantedAt()).isNull();
    }

    @Test
    void pinLegacyHoldExpiry_shouldKeepExistingHoldGrantedAt() {
        // Given: orden legacy sin holdExpiresAt pero con holdGrantedAt ya registrado
        LocalDateTime grantedAt = NOW_LOCAL.minusSeconds(60);
        OrderEntity order = legacyOrderUpdatedAt(NOW_LOCAL);
        order.setHoldGrantedAt(grantedAt);

        // When: se fija la expiración del hold legacy
        policy.pinLegacyHoldExpiry(order);

        // Then: se fija holdExpiresAt y holdGrantedAt conserva su valor
        assertThat(order.getHoldExpiresAt()).isEqualTo(NOW_UTC.plusSeconds(300));
        assertThat(order.getHoldGrantedAt()).isEqualTo(grantedAt);
    }

    @Test
    void pinLegacyHoldExpiry_shouldBeNoOp_whenUpdatedAtIsNull() {
        // Given: orden legacy sin holdExpiresAt ni updatedAt
        OrderEntity order = OrderEntity.builder()
                .organizationId(TestOrganizations.ORG_A)
                .id(1L)
                .status(OrderStatus.ITEM_PROVISION_REQUESTED)
                .holdExpiresAt(null)
                .updatedAt(null)
                .build();

        // When: se llama a pinLegacyHoldExpiry
        policy.pinLegacyHoldExpiry(order);

        // Then: no-op, holdExpiresAt y holdGrantedAt siguen nulos
        assertThat(order.getHoldExpiresAt()).isNull();
        assertThat(order.getHoldGrantedAt()).isNull();
    }
}
