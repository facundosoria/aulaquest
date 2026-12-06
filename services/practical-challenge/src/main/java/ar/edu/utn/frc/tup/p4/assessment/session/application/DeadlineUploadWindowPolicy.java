package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.AttemptDeadlinePort;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.DeadlineUploadProperties;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;

import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/** Resolves the upload bounds from the same cutoff used by the deadline freeze. */
@Component
final class DeadlineUploadWindowPolicy {

    /** Effective cutoff of the attempt. */
    private final AttemptDeadlinePort deadlines;

    /** Rollout settings. */
    private final DeadlineUploadProperties settings;

    /** Configured window capped by session flush grace. */
    private final Duration duration;

    DeadlineUploadWindowPolicy(AttemptDeadlinePort deadlinePort, DeadlineUploadProperties uploadSettings,
            AssessmentProperties assessmentProperties) {
        this.deadlines = deadlinePort;
        this.settings = uploadSettings;
        Duration flushGrace = assessmentProperties.session().flushGrace();
        this.duration = settings.window().compareTo(flushGrace) < 0 ? settings.window() : flushGrace;
    }

    boolean enabled() {
        return settings.enabled();
    }

    Optional<Window> windowOf(AttemptEntity attempt) {
        return deadlines.closeAtOf(attempt).flatMap(cutoff -> {
            Instant until = cutoff.plus(duration);
            Instant absolute = attempt.getAbsoluteDeadline();
            if (absolute != null && absolute.isBefore(until)) {
                until = absolute;
            }
            return until.isAfter(cutoff) ? Optional.of(new Window(cutoff, until)) : Optional.empty();
        });
    }

    /**
     * Bounds of a negotiated upload window.
     * @param startsAt inclusive academic cutoff
     * @param endsAt exclusive end of upload authorization
     */
    record Window(Instant startsAt, Instant endsAt) {

        boolean started(Instant now) {
            return !now.isBefore(startsAt);
        }

        boolean contains(Instant now) {
            return started(now) && now.isBefore(endsAt);
        }
    }
}
