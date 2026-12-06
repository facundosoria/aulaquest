package com.utn.tpi.roadmap.services.dashboard;

import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.common.time.StudentZone;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.StudentDashboardDtos.StudentXpTimeline;
import com.utn.tpi.roadmap.dtos.StudentDashboardDtos.XpPoint;
import com.utn.tpi.roadmap.repositories.XpMovementRepository;
import java.sql.Date;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.IsoFields;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Personal course XP series, independent of the development-only ledger endpoint. */
@Service
@RequiredArgsConstructor
public class StudentXpTimelineService {
    /** Same bounded date range as the cohort timeline. */
    private static final int MAX_RANGE_WEEKS = 53;
    /** One daily aggregate query; never loads individual movements or other students. */
    private final XpMovementRepository movements;
    /** Shared application clock. */
    private final Clock clock;

    /** Computes signed XP per ISO week, clipping edge weeks to the requested dates.
     * @param courseId cohort of the student's course
     * @param studentId authorized student
     * @param from inclusive local start
     * @param to inclusive local end
     * @return chronological points, or an empty NO_DATA series
     */
    @Transactional(readOnly = true)
    public StudentXpTimeline timelineOf(UUID courseId, UUID studentId, LocalDate from, LocalDate to) {
        if (from.isAfter(to) || from.isBefore(to.minusWeeks(MAX_RANGE_WEEKS))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "timeline.range-invalid");
        }
        Instant start = from.atStartOfDay(StudentZone.ID).toInstant();
        Instant end = to.plusDays(1).atStartOfDay(StudentZone.ID).toInstant();
        List<Object[]> rows = movements.findStudentDailyXp(courseId, studentId, start, end, StudentZone.ID.getId(),
                OrganizationContext.requireCurrent());
        if (rows.isEmpty()) {
            return new StudentXpTimeline(clock.instant(), "week", from, to, "NO_DATA", List.of());
        }
        Map<String, Long> xp = new HashMap<>();
        for (Object[] row : rows) {
            LocalDate date = row[0] instanceof LocalDate local ? local : ((Date) row[0]).toLocalDate();
            xp.merge(week(date), ((Number) row[1]).longValue(), Long::sum);
        }
        List<XpPoint> points = new ArrayList<>();
        LocalDate first = from.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        LocalDate last = to.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        for (LocalDate cursor = first; !cursor.isAfter(last); cursor = cursor.plusWeeks(1)) {
            String period = week(cursor);
            points.add(new XpPoint(period, xp.getOrDefault(period, 0L)));
        }
        return new StudentXpTimeline(clock.instant(), "week", from, to, "AVAILABLE", List.copyOf(points));
    }

    /** Formats ISO week-based years correctly at the calendar year boundary.
     * @param date local date
     * @return ISO year and week
     */
    private static String week(LocalDate date) {
        return String.format(Locale.ROOT, "%d-W%02d", date.get(IsoFields.WEEK_BASED_YEAR),
                date.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR));
    }
}
