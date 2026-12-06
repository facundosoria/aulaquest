package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.services.impl.PurchaseReviewPolicy;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Bounded verification cutoff, including the legacy timestamp zone. */
class PurchaseReviewPolicyTest {
    private static final Instant NOW = Instant.parse("2026-10-05T15:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneId.of("America/Argentina/Cordoba"));

    @Test
    void cutoff_shouldUseUtcExpiry_andStrictBoundary() {
        PurchaseReviewPolicy policy = new PurchaseReviewPolicy(CLOCK, 600, 300L);
        OrderEntity order = OrderEntity.builder().organizationId(TestOrganizations.ORG_A).holdExpiresAt(LocalDateTime.of(2026, 10, 5, 14, 50)).build();
        assertThat(policy.isPastCutoff(order)).isFalse();
        order.setHoldExpiresAt(order.getHoldExpiresAt().minusNanos(1));
        assertThat(policy.isPastCutoff(order)).isTrue();
    }

    @Test
    void cutoff_shouldUseLegacyUpdatedAtZonePlusTtl() {
        PurchaseReviewPolicy policy = new PurchaseReviewPolicy(CLOCK, 600, 300L);
        OrderEntity order = OrderEntity.builder().organizationId(TestOrganizations.ORG_A).updatedAt(LocalDateTime.of(2026, 10, 5, 11, 45)).build();
        assertThat(policy.isPastCutoff(order)).isFalse();
        order.setUpdatedAt(order.getUpdatedAt().minusSeconds(1));
        assertThat(policy.isPastCutoff(order)).isTrue();
    }

    @Test
    void cutoff_shouldHonorConfiguredDelay() {
        OrderEntity order = OrderEntity.builder().organizationId(TestOrganizations.ORG_A).holdExpiresAt(LocalDateTime.of(2026, 10, 5, 14, 59)).build();
        assertThat(new PurchaseReviewPolicy(CLOCK, 60, 300L).isPastCutoff(order)).isFalse();
        assertThat(new PurchaseReviewPolicy(CLOCK, 59, 300L).isPastCutoff(order)).isTrue();
        assertThatThrownBy(() -> new PurchaseReviewPolicy(CLOCK, -1, 300L)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void cutoff_shouldUseConfiguredDefaultTtlForLegacyRows_andRejectNonPositiveDefaultTtl() {
        PurchaseReviewPolicy policy = new PurchaseReviewPolicy(CLOCK, 600, 120);
        OrderEntity order = OrderEntity.builder()
                .organizationId(TestOrganizations.ORG_A)
                .updatedAt(LocalDateTime.of(2026, 10, 5, 11, 48))
                .build();
        assertThat(policy.isPastCutoff(order)).isFalse();
        order.setUpdatedAt(order.getUpdatedAt().minusSeconds(1));
        assertThat(policy.isPastCutoff(order)).isTrue();
        assertThatThrownBy(() -> new PurchaseReviewPolicy(CLOCK, 600, 0))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("market.holds.direct-purchase.default-ttl-seconds");
    }

    @Test
    void cutoff_shouldEscalate_whenNoTimestampCanBoundRetries() {
        assertThat(new PurchaseReviewPolicy(CLOCK, 600, 300L).isPastCutoff(OrderEntity.builder().organizationId(TestOrganizations.ORG_A).build())).isTrue();
    }
}
