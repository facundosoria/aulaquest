package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.ChestEntity;
import ar.edu.utn.frc.tup.p4.exceptions.ChestLimitReachedException;
import ar.edu.utn.frc.tup.p4.models.enums.ChestLimitPeriod;
import ar.edu.utn.frc.tup.p4.services.ChestPurchaseCounter;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The per-student chest limit, checked before the order exists
 * (US-12004 T03 / Task #12018). The period start comes from a real
 * {@link ChestLimitPeriodResolver} on a fixed clock: Friday 2026-10-23
 * 15:00 in Buenos Aires, so the day starts on 2026-10-23 and the week on
 * Monday 2026-10-19.
 */
@DisplayName("ChestPurchaseLimitGuard: per-student limit before the order (US-12004 T03)")
class ChestPurchaseLimitGuardTest {

    private static final ZoneId BUENOS_AIRES = ZoneId.of("America/Argentina/Buenos_Aires");
    private static final Clock FRIDAY = Clock.fixed(Instant.parse("2026-10-23T18:00:00Z"), BUENOS_AIRES);
    private static final LocalDateTime TODAY = LocalDateTime.parse("2026-10-23T00:00");
    private static final LocalDateTime MONDAY = LocalDateTime.parse("2026-10-19T00:00");
    private static final String STUDENT = "student-a";

    private final RecordingCounter counter = new RecordingCounter();
    private final ChestPurchaseLimitGuard guard = new ChestPurchaseLimitGuard(counter,
            new ChestLimitPeriodResolver(FRIDAY));

    private final Logger logger = (Logger) LoggerFactory.getLogger(ChestPurchaseLimitGuard.class);
    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();

    @BeforeEach
    void attachAppender() {
        appender.start();
        logger.addAppender(appender);
    }

    @AfterEach
    void detachAppender() {
        logger.detachAppender(appender);
    }

    @Test
    void noLimit_should_pass_withoutCounting() {
        assertThatCode(() -> guard.check(chest(null, null), STUDENT)).doesNotThrowAnyException();

        assertThat(counter.calls).isEmpty();
    }

    @Test
    void belowTheWeeklyLimit_should_pass_countingSinceMonday() {
        counter.purchases.put(MONDAY, 1L);

        assertThatCode(() -> guard.check(chest(2, ChestLimitPeriod.WEEK), STUDENT)).doesNotThrowAnyException();

        assertThat(counter.calls).containsExactly(new Call(7L, STUDENT, MONDAY));
        assertThat(appender.list).isEmpty();
    }

    @Test
    void noPurchases_should_pass() {
        assertThatCode(() -> guard.check(chest(1, ChestLimitPeriod.DAY), STUDENT)).doesNotThrowAnyException();
    }

    @Test
    void dailyLimitOfOneAlreadyUsed_should_reject() {
        counter.purchases.put(TODAY, 1L);

        assertThatThrownBy(() -> guard.check(chest(1, ChestLimitPeriod.DAY), STUDENT))
                .isInstanceOf(ChestLimitReachedException.class)
                .hasMessage("Ya llegaste al máximo de 1 compra por día de este cofre. No se te cobró nada.");
        assertThat(counter.calls).containsExactly(new Call(7L, STUDENT, TODAY));
    }

    @Test
    void morePurchasesThanTheLimit_should_reject() {
        counter.purchases.put(TODAY, 3L);

        assertThatThrownBy(() -> guard.check(chest(2, ChestLimitPeriod.DAY), STUDENT))
                .isInstanceOf(ChestLimitReachedException.class);
    }

    @Test
    void wholeCohort_should_countEverything_andReject() {
        counter.purchases.put(null, 3L);

        assertThatThrownBy(() -> guard.check(chest(3, ChestLimitPeriod.COHORT), STUDENT))
                .isInstanceOf(ChestLimitReachedException.class);
        assertThat(counter.calls).containsExactly(new Call(7L, STUDENT, null));
    }

    @Test
    void anOrderOfYesterdayStillInFlight_should_notCountToday() {
        counter.purchases.put(TODAY.minusDays(1), 1L);

        assertThatCode(() -> guard.check(chest(1, ChestLimitPeriod.DAY), STUDENT)).doesNotThrowAnyException();
    }

    @Test
    void rejection_should_logAWarning_withTheLimitData() {
        counter.purchases.put(MONDAY, 2L);

        assertThatThrownBy(() -> guard.check(chest(2, ChestLimitPeriod.WEEK), STUDENT))
                .isInstanceOf(ChestLimitReachedException.class);

        assertThat(appender.list).singleElement().satisfies(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.WARN);
            assertThat(event.getFormattedMessage()).contains("chestId=7", "studentId=student-a", "period=WEEK",
                    "purchases=2", "maxPerStudent=2");
        });
    }

    private static ChestEntity chest(Integer max, ChestLimitPeriod period) {
        ChestEntity chest = ChestEntity.builder().courseId("course-1").name("Cofre").coinPrice(100)
                .maxPerStudent(max).limitPeriod(period).build();
        chest.setId(7L);
        return chest;
    }

    private record Call(Long chestId, String studentId, LocalDateTime periodStart) {
    }

    /**
     * Counter whose purchases are keyed by the period start they were made
     * after: a purchase made after {@code start} counts for every period
     * start up to it, which is what {@code createdAt >= periodStart} means.
     */
    private static final class RecordingCounter implements ChestPurchaseCounter {

        private final Map<LocalDateTime, Long> purchases = new HashMap<>();
        private final List<Call> calls = new ArrayList<>();

        @Override
        public Map<Long, Long> countPurchases(UUID organizationId, Collection<Long> chestIds, String studentId,
                                              LocalDateTime periodStart) {
            Long chestId = chestIds.iterator().next();
            calls.add(new Call(chestId, studentId, periodStart));
            long count = purchases.entrySet().stream()
                    .filter(entry -> periodStart == null
                            || entry.getKey() != null && !entry.getKey().isBefore(periodStart))
                    .mapToLong(Map.Entry::getValue).sum();
            return count == 0 ? Map.of() : Map.of(chestId, count);
        }
    }
}
