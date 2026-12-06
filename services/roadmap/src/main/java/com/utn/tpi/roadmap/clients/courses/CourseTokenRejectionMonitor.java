package com.utn.tpi.roadmap.clients.courses;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Tracks consecutive HTTP 401 responses from Courses and alerts at the threshold.
 */
@Component
@Slf4j
public final class CourseTokenRejectionMonitor {

    /** Fixed alert window required for the Courses credential. */
    private static final Duration WINDOW = Duration.ofMinutes(15);

    /** Minimum supported alert threshold. */
    private static final int MIN_THRESHOLD = 1;

    /** Number of rejections required before emitting an alert. */
    private final int threshold;

    /** Timestamps for the current consecutive rejection streak. */
    private final Deque<Instant> rejections = new ArrayDeque<>();

    /**
     * Creates the monitor with an environment-configurable alert threshold.
     * @param configuredThreshold number of 401 responses in the alert window
     */
    public CourseTokenRejectionMonitor(
            @Value("${app.sync.courses.token-rejection-alert-threshold:3}") int configuredThreshold) {
        if (configuredThreshold < MIN_THRESHOLD) {
            throw new IllegalArgumentException("Course token rejection threshold must be positive");
        }
        this.threshold = configuredThreshold;
    }

    /**
     * Records a rejected Courses request and emits an alert on the threshold crossing.
     * @return true only when this rejection crosses the configured threshold
     */
    public synchronized boolean recordRejection() {
        return recordRejection(Instant.now());
    }

    synchronized boolean recordRejection(Instant now) {
        Instant cutoff = now.minus(WINDOW);
        while (!rejections.isEmpty() && rejections.peekFirst().isBefore(cutoff)) {
            rejections.removeFirst();
        }
        rejections.addLast(now);
        if (rejections.size() != threshold) {
            return false;
        }
        log.error("Alerta de integración Courses: {} rechazos consecutivos del token técnico en {} minutos",
                threshold, WINDOW.toMinutes());
        return true;
    }

    /** Clears the rejection streak after a complete successful catalog read. */
    public synchronized void recordSuccessfulRead() {
        rejections.clear();
    }
}
