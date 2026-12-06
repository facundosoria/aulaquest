package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.ChestEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.exceptions.ChestLimitReachedException;
import ar.edu.utn.frc.tup.p4.models.enums.ChestLimitPeriod;
import ar.edu.utn.frc.tup.p4.models.enums.OrderKind;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.ChestRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The limit guard with the real counter and the order repository
 * (US-12004 T03 / Task #12018). The application clock is fixed on Monday
 * 2026-10-19 12:00 in <b>UTC</b>, so the week starts at 03:00 of the clock
 * (00:00 in Buenos Aires, DEC-045). {@code ChestPurchaseLimitGuardPostgresTest}
 * runs the same cases on PostgreSQL.
 */
@DataJpaTest
@Import({OrderChestPurchaseCounter.class, ChestPurchaseLimitGuard.class, ChestLimitPeriodResolver.class,
        ChestPurchaseLimitGuardIntegrationTest.UtcClock.class})
@DisplayName("ChestPurchaseLimitGuard with the real count (US-12004 T03)")
public class ChestPurchaseLimitGuardIntegrationTest {

    private static final String STUDENT = "student-a";
    private static final LocalDateTime MONDAY_NOON = LocalDateTime.parse("2026-10-19T12:00");

    @Autowired
    private ChestPurchaseLimitGuard guard;

    @Autowired
    private ChestLimitPeriodResolver periodResolver;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private ChestRepository chestRepository;

    @Test
    void twoPurchasesInARow_should_rejectTheSecond() {
        ChestEntity chest = chest(1, ChestLimitPeriod.DAY);

        assertThatCode(() -> guard.check(chest, STUDENT)).doesNotThrowAnyException();
        saveOrder(chest, OrderStatus.CREATED, MONDAY_NOON);

        assertThatThrownBy(() -> guard.check(chest, STUDENT)).isInstanceOf(ChestLimitReachedException.class);
    }

    @Test
    void mondayBorder_withTheClockInUtc_should_countFromMidnightInBuenosAires() {
        LocalDateTime weekStart = periodResolver.periodStart(ChestLimitPeriod.WEEK);
        assertThat(weekStart).isEqualTo(LocalDateTime.parse("2026-10-19T03:00"));
        ChestEntity chest = chest(1, ChestLimitPeriod.WEEK);

        saveOrder(chest, OrderStatus.CONFIRMED, weekStart.minusNanos(1_000));
        assertThatCode(() -> guard.check(chest, STUDENT)).doesNotThrowAnyException();

        saveOrder(chest, OrderStatus.CONFIRMED, weekStart);
        assertThatThrownBy(() -> guard.check(chest, STUDENT)).isInstanceOf(ChestLimitReachedException.class);
    }

    private ChestEntity chest(int max, ChestLimitPeriod period) {
        return chestRepository.saveAndFlush(ChestEntity.builder()
                .organizationId(TestOrganizations.ORG_A)
                .courseId("COURSE_PROG4_2026")
                .createdBy("prof-1")
                .name("Cofre con límite")
                .coinPrice(100)
                .maxPerStudent(max)
                .limitPeriod(period)
                .build());
    }

    private void saveOrder(ChestEntity chest, OrderStatus status, LocalDateTime createdAt) {
        orderRepository.saveAndFlush(OrderEntity.builder()
                .organizationId(TestOrganizations.ORG_A)
                .courseId(chest.getCourseId())
                .studentId(STUDENT)
                .orderKind(OrderKind.CHEST)
                .chestId(chest.getId())
                .appliedPrice(new BigDecimal("100.00"))
                .status(status)
                .idempotencyKey(UUID.randomUUID().toString())
                .createdAt(createdAt)
                .updatedAt(createdAt)
                .deleted(false)
                .build());
    }

    /**
     * Application clock fixed on Monday 2026-10-19 12:00 UTC.
     */
    @TestConfiguration
    static class UtcClock {

        @Bean
        Clock clock() {
            return Clock.fixed(Instant.parse("2026-10-19T12:00:00Z"), ZoneOffset.UTC);
        }
    }
}
