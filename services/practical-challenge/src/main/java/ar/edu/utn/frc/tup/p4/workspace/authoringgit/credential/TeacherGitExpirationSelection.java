package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential;

import java.time.Duration;
import java.time.Instant;

/**
 * Expiration chosen for the credential a bootstrap will issue. {@link #DURATION}
 * counts from the successful exchange, {@link #DATE} carries the absolute
 * deadline resolved at bootstrap creation and {@link #NEVER} carries no
 * deadline at all.
 *
 * @param mode the expiration shape
 * @param ttlSeconds selected duration in seconds, null for legacy or other modes
 * @param absoluteDeadline resolved local-date deadline, null unless {@link #DATE}
 */
@SuppressWarnings({"PMD.CommentSize"})
public record TeacherGitExpirationSelection(TeacherGitExpirationMode mode, Long ttlSeconds,
        Instant absoluteDeadline) {

    /**
     * Legacy duration: the exchange uses the configured credential TTL.
     * @return the legacy selection
     */
    public static TeacherGitExpirationSelection legacyDuration() {
        return new TeacherGitExpirationSelection(TeacherGitExpirationMode.DURATION, null, null);
    }

    /**
     * Captured duration counted from the exchange.
     * @param duration the seconds captured at bootstrap creation
     * @return the duration selection
     */
    public static TeacherGitExpirationSelection ofDuration(Duration duration) {
        return new TeacherGitExpirationSelection(TeacherGitExpirationMode.DURATION, duration.toSeconds(), null);
    }

    /**
     * Selected duration counted from the exchange.
     * @param days one of the allowed presets
     * @return the duration selection
     */
    public static TeacherGitExpirationSelection ofDays(int days) {
        return new TeacherGitExpirationSelection(TeacherGitExpirationMode.DURATION,
                Duration.ofDays(days).toSeconds(), null);
    }

    /**
     * Absolute deadline resolved from a local calendar date.
     * @param deadline the exclusive instant the credential stops being valid
     * @return the date selection
     */
    public static TeacherGitExpirationSelection ofDate(Instant deadline) {
        return new TeacherGitExpirationSelection(TeacherGitExpirationMode.DATE, null, deadline);
    }

    /**
     * No time-based expiration.
     * @return the never selection
     */
    public static TeacherGitExpirationSelection never() {
        return new TeacherGitExpirationSelection(TeacherGitExpirationMode.NEVER, null, null);
    }

    /**
     * Resolves the absolute credential deadline at exchange time.
     * @param now the server instant of the successful exchange
     * @param defaultTtl the configured legacy duration
     * @return the deadline, or {@code null} when the credential never expires
     */
    public Instant resolveDeadline(Instant now, Duration defaultTtl) {
        return switch (mode) {
            case DURATION -> now.plusSeconds(ttlSeconds == null ? defaultTtl.toSeconds() : ttlSeconds);
            case DATE -> absoluteDeadline;
            case NEVER -> null;
        };
    }
}
