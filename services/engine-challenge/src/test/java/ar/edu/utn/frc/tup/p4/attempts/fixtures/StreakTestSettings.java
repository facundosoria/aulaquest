package ar.edu.utn.frc.tup.p4.attempts.fixtures;

import ar.edu.utn.frc.tup.p4.shared.domain.model.StreakSettings;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseStreakSettingsProvider;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseStreakSettingsClient;
import java.time.Duration;

/**
 * Disabled daily goal and streak settings for isolated fixtures that only need the
 * service bean to exist.
 */
public final class StreakTestSettings {

    private StreakTestSettings() {
    }

    /**
     * Returns a streak provider that never contacts Courses and keeps every streak off.
     *
     * @return isolated provider with disabled settings
     */
    public static CourseStreakSettingsProvider disabledProvider() {
        return new CourseStreakSettingsProvider(
                (courseCohortId, organizationId) -> StreakSettings.disabled(), Duration.ofMinutes(10));
    }

    /**
     * Returns a Courses client that keeps every streak off, for full-context tests that
     * must not reach the real gateway now that the provider fails closed.
     *
     * @return isolated client with disabled settings
     */
    public static CourseStreakSettingsClient disabledClient() {
        return (courseCohortId, organizationId) -> StreakSettings.disabled();
    }
}
