package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.configs.BusinessTimeZone;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Days of the business calendar (Task #14342): a day is a day in
 * {@link BusinessTimeZone}, whatever the zone of the server. Its start is
 * returned as a {@link LocalDateTime} in the zone of the application
 * {@link Clock}, the zone timestamps are stored in, so it can be compared
 * with them directly. Shared by the report periods.
 */
final class BusinessDays {

    /**
     * Not instantiable: static helpers only.
     */
    private BusinessDays() {
    }

    /**
     * Start of a business day.
     *
     * @param day day in the business zone
     * @param clock application clock
     * @return 00:00 of that day in the business zone, in the zone of the clock
     */
    static LocalDateTime startOf(LocalDate day, Clock clock) {
        return day.atStartOfDay(BusinessTimeZone.ZONE).withZoneSameInstant(clock.getZone()).toLocalDateTime();
    }
}
