package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application;

import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.TeacherGitExpirationSelection;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Set;

/**
 * Parses and resolves the strict expiration union of the credential-issuance
 * contract. Presets are elapsed durations; a custom date includes the whole
 * local calendar day and is converted to the start of the next day in the
 * supplied IANA zone, which is the exclusive deadline.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
public final class TeacherGitExpirationResolver {

    /** Expiration mode of an elapsed duration. */
    private static final String MODE_DAYS = "DAYS";

    /** Expiration mode of a local calendar date. */
    private static final String MODE_DATE = "DATE";

    /** Expiration mode without a deadline. */
    private static final String MODE_NEVER = "NEVER";

    /** Allowed duration presets, in days. */
    private static final Set<Integer> PRESET_DAYS = Set.of(7, 15, 30, 90, 180);

    /** Zone id the contract allows in addition to IANA region ids. */
    private static final String UTC_ZONE = "UTC";

    /** Leaf names of fixed-offset or UTC aliases that are not region zones. */
    private static final Set<String> NON_REGION_ZONE_LEAVES = Set.of(
            "GMT", "GMT0", "UTC", "UCT", "Universal", "Zulu", "Greenwich");

    /**
     * PostgreSQL {@code timestamptz} lower bound (MIN_TIMESTAMP), inclusive.
     */
    private static final Instant POSTGRES_TIMESTAMP_MIN = Instant.parse("-4713-11-24T00:00:00Z");

    /**
     * PostgreSQL {@code timestamptz} upper bound (END_TIMESTAMP), exclusive.
     */
    private static final Instant POSTGRES_TIMESTAMP_END = Instant.parse("+294277-01-01T00:00:00Z");

    /** Field path of the local calendar date. */
    private static final String EXPIRES_ON = "expiration.expires_on";

    private TeacherGitExpirationResolver() {
    }

    /**
     * Resolves a requested expiration into the value captured by the bootstrap.
     * @param mode the requested mode, never blank
     * @param days the preset duration for {@code DAYS}
     * @param expiresOn the strict ISO local date for {@code DATE}
     * @param timeZone the IANA zone id for {@code DATE}
     * @param now the server instant of the bootstrap creation
     * @return the captured selection
     * @throws TeacherGitProfileValidationException when the union is invalid, the date already passed or it
     *     cannot be persisted as a PostgreSQL timestamp
     */
    public static TeacherGitExpirationSelection resolve(String mode, Integer days, String expiresOn,
            String timeZone, Instant now) {
        if (mode == null || mode.isBlank()) {
            throw invalid("expiration.mode", "expiration mode is required");
        }
        return switch (mode.trim()) {
            case MODE_DAYS -> resolveDays(days, expiresOn, timeZone);
            case MODE_DATE -> resolveDate(days, expiresOn, timeZone, now);
            case MODE_NEVER -> resolveNever(days, expiresOn, timeZone);
            default -> throw invalid("expiration.mode", "unknown expiration mode");
        };
    }

    private static TeacherGitExpirationSelection resolveDays(Integer days, String expiresOn, String timeZone) {
        requireAbsent(expiresOn, EXPIRES_ON);
        requireAbsent(timeZone, "expiration.time_zone");
        if (days == null || !PRESET_DAYS.contains(days)) {
            throw invalid("expiration.days", "days must be one of 7, 15, 30, 90 or 180");
        }
        return TeacherGitExpirationSelection.ofDays(days);
    }

    private static TeacherGitExpirationSelection resolveDate(Integer days, String expiresOn, String timeZone,
            Instant now) {
        if (days != null) {
            throw invalid("expiration.days", "a custom date does not accept days");
        }
        if (expiresOn == null || expiresOn.isBlank()) {
            throw invalid(EXPIRES_ON, "expires_on is required");
        }
        if (timeZone == null || timeZone.isBlank()) {
            throw invalid("expiration.time_zone", "time_zone is required");
        }
        try {
            LocalDate date = LocalDate.parse(expiresOn.trim());
            ZoneId zone = requireRegionZone(timeZone.trim());
            Instant deadline = date.plusDays(1).atStartOfDay(zone).toInstant();
            if (!deadline.isAfter(now)) {
                throw invalid(EXPIRES_ON, "the selected date already passed");
            }
            if (deadline.isBefore(POSTGRES_TIMESTAMP_MIN) || !deadline.isBefore(POSTGRES_TIMESTAMP_END)) {
                throw invalid(EXPIRES_ON, "the selected date is outside the supported range");
            }
            return TeacherGitExpirationSelection.ofDate(deadline);
        } catch (DateTimeException invalid) {
            throw new TeacherGitProfileValidationException(EXPIRES_ON, "expires_on or time_zone is not a valid "
                    + "future date", invalid);
        }
    }

    private static TeacherGitExpirationSelection resolveNever(Integer days, String expiresOn, String timeZone) {
        requireAbsent(expiresOn, EXPIRES_ON);
        requireAbsent(timeZone, "expiration.time_zone");
        if (days != null) {
            throw invalid("expiration.days", "no expiration does not accept days");
        }
        return TeacherGitExpirationSelection.never();
    }

    private static ZoneId requireRegionZone(String id) {
        if (!UTC_ZONE.equals(id) && (isNonRegionZone(id) || !ZoneId.getAvailableZoneIds().contains(id))) {
            throw invalid("expiration.time_zone", "time_zone must be an IANA region id or UTC");
        }
        return ZoneId.of(id);
    }

    private static boolean isNonRegionZone(String id) {
        String leaf = id.substring(id.lastIndexOf('/') + 1);
        return NON_REGION_ZONE_LEAVES.contains(leaf) || leaf.startsWith("GMT+") || leaf.startsWith("GMT-");
    }

    private static void requireAbsent(String value, String field) {
        if (value != null) {
            throw invalid(field, "this member is not allowed for the selected mode");
        }
    }

    private static TeacherGitProfileValidationException invalid(String field, String message) {
        return new TeacherGitProfileValidationException(field, message);
    }
}
