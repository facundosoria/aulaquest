package com.utn.tpi.roadmap.clients.courses;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class CourseTokenRejectionMonitorTest {

    @Test
    void alertsAtThresholdOnlyAndResetsAfterSuccessfulRead() {
        CourseTokenRejectionMonitor monitor = new CourseTokenRejectionMonitor(3);
        Instant firstRejection = Instant.parse("2026-10-06T12:00:00Z");

        assertThat(monitor.recordRejection(firstRejection)).isFalse();
        assertThat(monitor.recordRejection(firstRejection.plusSeconds(60))).isFalse();
        assertThat(monitor.recordRejection(firstRejection.plusSeconds(120))).isTrue();
        assertThat(monitor.recordRejection(firstRejection.plusSeconds(180))).isFalse();

        monitor.recordSuccessfulRead();
        assertThat(monitor.recordRejection(firstRejection.plusSeconds(240))).isFalse();
    }

    @Test
    void discardsRejectionsOutsideTheFifteenMinuteWindow() {
        CourseTokenRejectionMonitor monitor = new CourseTokenRejectionMonitor(2);
        Instant firstRejection = Instant.parse("2026-10-06T12:00:00Z");

        assertThat(monitor.recordRejection(firstRejection)).isFalse();
        assertThat(monitor.recordRejection(firstRejection.plusSeconds(15 * 60L + 1))).isFalse();
    }
}
