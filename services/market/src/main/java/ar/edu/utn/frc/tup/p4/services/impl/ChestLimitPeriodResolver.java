package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.configs.BusinessTimeZone;
import ar.edu.utn.frc.tup.p4.models.enums.ChestLimitPeriod;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZonedDateTime;
import java.time.temporal.TemporalAdjusters;

/**
 * Start of the current period of a per-student chest limit (US-12003 T02 /
 * Task #12013). Days and weeks are those of
 * America/Argentina/Buenos_Aires; the start is returned as a
 * {@link LocalDateTime} in the zone of the application {@link Clock}, the
 * zone of the order timestamps. Shared with the purchase limit check.
 */
@Component
public class ChestLimitPeriodResolver {

    /**
     * Application time source.
     */
    private final Clock clock;

    /**
     * Constructs the resolver.
     *
     * @param appClock application clock
     */
    public ChestLimitPeriodResolver(Clock appClock) {
        this.clock = appClock;
    }

    /**
     * Resolves the inclusive start of the current period.
     *
     * @param period period of the limit
     * @return 00:00 of today for {@code DAY}, 00:00 of this week's Monday
     *         for {@code WEEK}, and {@code null} (no lower bound) for
     *         {@code COHORT}: a chest belongs to one course, which is one
     *         cohort
     */
    public LocalDateTime periodStart(ChestLimitPeriod period) {
        LocalDate today = ZonedDateTime.now(clock).withZoneSameInstant(BusinessTimeZone.ZONE)
                .toLocalDate();
        return switch (period) {
            case DAY -> inClockZone(today);
            case WEEK -> inClockZone(today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)));
            case COHORT -> null;
        };
    }

    /**
     * Converts 00:00 of a Buenos Aires day to the zone of the clock.
     *
     * @param day day in Buenos Aires
     * @return its start in the zone of the application clock
     */
    private LocalDateTime inClockZone(LocalDate day) {
        return day.atStartOfDay(BusinessTimeZone.ZONE).withZoneSameInstant(clock.getZone())
                .toLocalDateTime();
    }
}
