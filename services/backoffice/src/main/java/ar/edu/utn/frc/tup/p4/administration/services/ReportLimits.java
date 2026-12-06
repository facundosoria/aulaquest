package ar.edu.utn.frc.tup.p4.administration.services;

/**
 * Day limits of the report periods (SYS-05), read by the reports engine.
 * Not a wire DTO: it never travels over HTTP nor Kafka.
 *
 * @param minDays shortest period accepted
 * @param defaultDays period used when none is chosen
 * @param maxDays longest period accepted
 */
public record ReportLimits(int minDays, int defaultDays, int maxDays) {

    /** Seed value of SYS-05, used when the stored one cannot be read. */
    public static final ReportLimits DEFAULTS = new ReportLimits(7, 30, 180);
}
