package com.utn.tpi.roadmap.services.dashboard;

import com.utn.tpi.roadmap.support.BoundTestOrganization;
import org.junit.jupiter.api.extension.ExtendWith;
import com.utn.tpi.roadmap.common.time.StudentZone;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.repositories.XpMovementRepository;
import java.sql.Date;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Weekly boundaries, signed XP and missing-data semantics. */
@ExtendWith(BoundTestOrganization.class)
class StudentXpTimelineServiceTest {
    private final XpMovementRepository movements = mock(XpMovementRepository.class);
    private final UUID course = UUID.randomUUID();
    private final UUID student = UUID.randomUUID();
    private final Clock clock = Clock.fixed(Instant.parse("2026-10-23T15:00:00Z"), ZoneOffset.UTC);
    private final StudentXpTimelineService service = new StudentXpTimelineService(movements, clock);

    @Test
    void usesIsoYearAndFillsEmptyWeeksWithoutAccumulatingXp() {
        when(movements.findStudentDailyXp(eq(course), eq(student), any(), any(), any(), any())).thenReturn(List.of(
                row("2025-12-29", 120), row("2026-01-02", -20), row("2026-01-12", 30)));
        var result = service.timelineOf(course, student, LocalDate.parse("2025-12-29"), LocalDate.parse("2026-01-18"));
        assertThat(result.points()).extracting(point -> point.period())
                .containsExactly("2026-W01", "2026-W02", "2026-W03");
        assertThat(result.points()).extracting(point -> point.xp()).containsExactly(100L, 0L, 30L);
        assertThat(result.generatedAt()).isEqualTo(clock.instant());
        assertThat(result.status()).isEqualTo("AVAILABLE");
    }

    @Test
    void restrictsTheQueryToInclusiveLocalDatesAndTheAuthorizedStudent() {
        LocalDate date = LocalDate.parse("2026-10-23");
        service.timelineOf(course, student, date, date);
        verify(movements).findStudentDailyXp(course, student, date.atStartOfDay(StudentZone.ID).toInstant(),
                date.plusDays(1).atStartOfDay(StudentZone.ID).toInstant(), StudentZone.ID.getId(),
                com.utn.tpi.roadmap.support.TestOrganization.ID);
    }

    @Test
    void returnsNoDataInsteadOfInventedZeroPoints() {
        var result = service.timelineOf(course, student, LocalDate.parse("2026-10-01"), LocalDate.parse("2026-10-23"));
        assertThat(result.status()).isEqualTo("NO_DATA");
        assertThat(result.points()).isEmpty();
    }

    @Test
    void preservesKnownZeroAndNegativeWeeklyMovements() {
        when(movements.findStudentDailyXp(any(), any(), any(), any(), any(), any()))
                .thenReturn(List.of(row("2026-10-01", 0), row("2026-10-08", -80)));
        var result = service.timelineOf(course, student, LocalDate.parse("2026-10-01"), LocalDate.parse("2026-10-08"));
        assertThat(result.status()).isEqualTo("AVAILABLE");
        assertThat(result.points()).extracting(point -> point.xp()).containsExactly(0L, -80L);
    }

    @Test
    void rejectsReversedAndOversizedRangesBeforeReadingTheLedger() {
        LocalDate date = LocalDate.parse("2026-10-23");
        assertThatThrownBy(() -> service.timelineOf(course, student, date.plusDays(1), date))
                .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> service.timelineOf(course, student, date.minusWeeks(53).minusDays(1), date))
                .isInstanceOf(ApiException.class);
        verifyNoInteractions(movements);
    }

    private static Object[] row(String date, long xp) {
        return new Object[] {Date.valueOf(date), xp};
    }
}
