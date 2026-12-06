package com.utn.socialnotifications.bienestar.service;

import com.utn.socialnotifications.bienestar.api.WellbeingAttendanceView;
import com.utn.socialnotifications.bienestar.model.WellbeingParams;
import com.utn.socialnotifications.bienestar.port.AttendanceSummaryPort;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Objects;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Resolves the attendance of the last seven days for the wellbeing weekly summary.
 *
 * <p>A missing Courses endpoint, a missing scope or an unavailable service are all an empty answer:
 * the rest of the dashboard keeps working and the attendance cell shows its empty state.</p>
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class WellbeingAttendanceService {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(WellbeingAttendanceService.class);

    /** Days included in the weekly attendance window. */
    private static final int WINDOW_DAYS = 7;

    /** Days between the first day of the window and today. */
    private static final int DAYS_BEFORE_TODAY = WINDOW_DAYS - 1;

    /** Attendance source. */
    private final AttendanceSummaryPort attendance;

    /** Configuration source for the course zone. */
    private final WellbeingConfigService configService;

    /** Clock. */
    private final Clock clock;

    /**
     * Creates the service.
     *
     * @param attendancePort attendance source.
     * @param wellbeingConfigService configuration source.
     * @param serviceClock clock.
     */
    public WellbeingAttendanceService(final AttendanceSummaryPort attendancePort,
                                      final WellbeingConfigService wellbeingConfigService,
                                      final Clock serviceClock) {
        this.attendance = Objects.requireNonNull(attendancePort, "attendancePort must not be null");
        this.configService = Objects.requireNonNull(wellbeingConfigService,
                "wellbeingConfigService must not be null");
        this.clock = Objects.requireNonNull(serviceClock, "serviceClock must not be null");
    }

    /**
     * Reads the attendance of the last seven days.
     *
     * @param courseId course identifier.
     * @param organizationId organization that owns the course.
     * @param studentId student identifier.
     * @return attendance view, or null when there are no classes or Courses cannot answer.
     */
    public WellbeingAttendanceView weeklyAttendance(final UUID courseId, final UUID organizationId,
                                                  final UUID studentId) {
        final WellbeingParams params = configService.currentParams();
        final LocalDate today = LocalDate.now(clock.withZone(ZoneId.of(params.zoneId())));
        try {
            return attendance.summary(courseId, organizationId, studentId, today.minusDays(DAYS_BEFORE_TODAY), today)
                    .filter(summary -> summary.total() > 0 && summary.percentage() != null)
                    .map(summary -> new WellbeingAttendanceView(summary.present(), summary.total(),
                            summary.percentage()))
                    .orElse(null);
        } catch (RuntimeException unavailable) {
            LOGGER.warn("Attendance of student {} in course {} is unavailable: {}", studentId, courseId,
                    unavailable.getMessage());
            return null;
        }
    }
}
