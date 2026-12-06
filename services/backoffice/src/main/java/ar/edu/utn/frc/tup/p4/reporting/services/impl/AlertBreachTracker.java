package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.entities.AlertBreach;
import ar.edu.utn.frc.tup.p4.reporting.entities.AlertThreshold;
import ar.edu.utn.frc.tup.p4.reporting.repositories.AlertBreachRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.UUID;

/** Measures observed time outside the range, without assuming earlier breaches. */
@Component
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
public class AlertBreachTracker {
    /**
     * Slack for run timing: two ticks of a 15-minute cron can see a pair a few
     * seconds under 15 minutes apart, which would push the alert one tick.
     */
    static final Duration OBSERVATION_TOLERANCE = Duration.ofMinutes(1);

    /** Persistent windows with course-level RLS. */
    private final AlertBreachRepository repository;
    /** Shared, replaceable application clock. */
    private final Clock clock;

    /**
     * Starts or resumes the window and checks its elapsed duration.
     * @param threshold current threshold configuration
     * @param courseId observed course or platform
     * @return true once the duration, less {@link #OBSERVATION_TOLERANCE}, elapsed
     */
    public boolean ready(final AlertThreshold threshold, final String courseId) {
        // The window is owned by the organization of its threshold.
        final UUID organizationId = Objects.requireNonNull(threshold.getOrganizationId(),
                "Alert threshold has no organization");
        final OffsetDateTime now = OffsetDateTime.now(clock);
        repository.start(organizationId, threshold.getId(), courseId, now, threshold.getUpdatedAt());
        final AlertBreach breach = repository.findByThresholdIdAndCourseId(threshold.getId(), courseId)
                .orElseThrow(() -> new IllegalStateException("Alert breach window was not persisted"));
        // Compares instants, independently of the offset each side was stored with.
        if (!breach.getThresholdUpdatedAt().isEqual(threshold.getUpdatedAt())) {
            breach.setBreachSince(now);
            breach.setThresholdUpdatedAt(threshold.getUpdatedAt());
            repository.saveAndFlush(breach);
        }
        final OffsetDateTime due = breach.getBreachSince()
                .plusMinutes(threshold.getDurationMinutes())
                .minus(OBSERVATION_TOLERANCE);
        return !now.isBefore(due);
    }

    /**
     * Removes a window after a successful observation.
     * @param thresholdId observed threshold
     * @param courseId recovered course or platform
     */
    public void clear(final UUID thresholdId, final String courseId) {
        repository.deleteByThresholdIdAndCourseId(thresholdId, courseId);
    }

    /**
     * Invalidates previous observations after a configuration change.
     * @param thresholdId updated or disabled threshold
     */
    public void reset(final UUID thresholdId) {
        repository.resetThreshold(thresholdId);
    }
}
