package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.models.enums.CreditRetryKind;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests for {@link OrderCreditRetryEntity} (tpi-market#427).
 */
class OrderCreditRetryEntityTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 21, 12, 0);
    private static final List<Duration> DELAYS =
            List.of(Duration.ofMinutes(1), Duration.ofMinutes(5), Duration.ofMinutes(15));

    private static OrderCreditRetryEntity started() {
        OrderEntity order = OrderEntity.builder().id(42L).organizationId(TestOrganizations.ORG_A).build();
        return OrderCreditRetryEntity.start(order, CreditRetryKind.LIFE, NOW);
    }

    @Test
    @DisplayName("Each TECHNICAL_FAILURE schedules the next wait until the policy runs out")
    void schedulesEachWaitThenRunsOut() {
        OrderCreditRetryEntity retry = started();

        assertThat(retry.scheduleNext(DELAYS, NOW)).isTrue();
        assertThat(retry.getNextResendAt()).isEqualTo(NOW.plusMinutes(1));
        retry.markResent(NOW.plusMinutes(1));

        assertThat(retry.scheduleNext(DELAYS, NOW.plusMinutes(2))).isTrue();
        assertThat(retry.getNextResendAt()).isEqualTo(NOW.plusMinutes(7));
        retry.markResent(NOW.plusMinutes(7));

        assertThat(retry.scheduleNext(DELAYS, NOW.plusMinutes(8))).isTrue();
        assertThat(retry.getNextResendAt()).isEqualTo(NOW.plusMinutes(23));
        retry.markResent(NOW.plusMinutes(23));

        assertThat(retry.getResends()).isEqualTo(3);
        assertThat(retry.scheduleNext(DELAYS, NOW.plusMinutes(24))).isFalse();
        assertThat(retry.getNextResendAt()).isNull();
    }

    @Test
    @DisplayName("A repeated answer keeps the pending resend instead of pushing it back")
    void keepsPendingResend() {
        OrderCreditRetryEntity retry = started();
        retry.scheduleNext(DELAYS, NOW);

        assertThat(retry.scheduleNext(DELAYS, NOW.plusSeconds(30))).isTrue();

        assertThat(retry.getNextResendAt()).isEqualTo(NOW.plusMinutes(1));
        assertThat(retry.getResends()).isZero();
    }

    @Test
    @DisplayName("A resend is due only once its time has come, and not after it is closed")
    void dueOnlyWhenScheduledAndReached() {
        OrderCreditRetryEntity retry = started();
        assertThat(retry.isDue(NOW)).isFalse();

        retry.scheduleNext(DELAYS, NOW);
        assertThat(retry.isDue(NOW.plusSeconds(59))).isFalse();
        assertThat(retry.isDue(NOW.plusMinutes(1))).isTrue();

        retry.close(NOW.plusMinutes(1));
        assertThat(retry.isDue(NOW.plusMinutes(2))).isFalse();
        assertThat(retry.getResends()).isZero();
    }

    @Test
    @DisplayName("A retry requires a persisted order with its organization")
    void requiresPersistedOrder() {
        OrderEntity unsaved = OrderEntity.builder().organizationId(TestOrganizations.ORG_A).build();

        assertThatThrownBy(() -> OrderCreditRetryEntity.start(unsaved, CreditRetryKind.ITEM, NOW))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
