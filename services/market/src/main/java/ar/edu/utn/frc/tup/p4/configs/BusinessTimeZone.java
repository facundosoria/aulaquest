package ar.edu.utn.frc.tup.p4.configs;

import java.time.ZoneId;

/**
 * Zone of the business calendar of the Mercado (Task #14341): the days,
 * weeks and opening hours of cohorts and chest limits are those
 * of America/Argentina/Buenos_Aires, whatever the zone of the server. The
 * application {@link java.time.Clock} keeps the system zone (see
 * {@link ClockConfig}); rules compute in this zone and convert the result to
 * the zone of the clock before comparing it with stored timestamps.
 */
public final class BusinessTimeZone {

    /**
     * America/Argentina/Buenos_Aires.
     */
    public static final ZoneId ZONE = ZoneId.of("America/Argentina/Buenos_Aires");

    /**
     * Not instantiable: constants only.
     */
    private BusinessTimeZone() {
    }
}
