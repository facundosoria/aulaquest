package com.utn.socialnotifications.bienestar.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.bienestar.api.WellbeingAttendanceView;
import com.utn.socialnotifications.bienestar.model.WellbeingParams;
import com.utn.socialnotifications.bienestar.model.WellbeingParams.BaseThresholds;
import com.utn.socialnotifications.bienestar.model.WellbeingParams.Hysteresis;
import com.utn.socialnotifications.bienestar.model.WellbeingParams.MessageRules;
import com.utn.socialnotifications.bienestar.model.WellbeingParams.Weights;
import com.utn.socialnotifications.bienestar.model.WellbeingParams.Windows;
import com.utn.socialnotifications.bienestar.port.AttendanceSummary;
import com.utn.socialnotifications.bienestar.port.AttendanceSummaryPort;
import com.utn.socialnotifications.support.Organizations;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class WellbeingAttendanceServiceTest {

    private static final UUID COURSE = UUID.randomUUID();
    private static final UUID STUDENT = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2026-10-17T10:00:00Z");

    private AttendanceSummaryPort attendance;
    private WellbeingAttendanceService service;

    @BeforeEach
    void setUp() {
        attendance = mock(AttendanceSummaryPort.class);
        WellbeingConfigService config = mock(WellbeingConfigService.class);
        when(config.currentParams()).thenReturn(params());
        service = new WellbeingAttendanceService(attendance, config,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void readsTheLastSevenDays() {
        when(attendance.summary(COURSE, Organizations.ORG_A, STUDENT, LocalDate.of(2026, 10, 11), LocalDate.of(2026, 10, 17)))
                .thenReturn(Optional.of(new AttendanceSummary(11.5, 12, 95.83)));

        WellbeingAttendanceView result = service.weeklyAttendance(COURSE, Organizations.ORG_A, STUDENT);

        assertEquals(11.5, result.presentes());
        assertEquals(12, result.total());
        assertEquals(95.83, result.porcentaje());
    }

    @Test
    void noClassesIsAnEmptyAttendance() {
        when(attendance.summary(COURSE, Organizations.ORG_A, STUDENT, LocalDate.of(2026, 10, 11), LocalDate.of(2026, 10, 17)))
                .thenReturn(Optional.of(new AttendanceSummary(0, 0, null)));

        assertNull(service.weeklyAttendance(COURSE, Organizations.ORG_A, STUDENT));
    }

    @Test
    void anUnavailableCoursesIsAnEmptyAttendance() {
        when(attendance.summary(COURSE, Organizations.ORG_A, STUDENT, LocalDate.of(2026, 10, 11), LocalDate.of(2026, 10, 17)))
                .thenReturn(Optional.empty());

        assertNull(service.weeklyAttendance(COURSE, Organizations.ORG_A, STUDENT));
    }

    @Test
    void aFailingCoursesPortIsAnEmptyAttendance() {
        when(attendance.summary(COURSE, Organizations.ORG_A, STUDENT, LocalDate.of(2026, 10, 11), LocalDate.of(2026, 10, 17)))
                .thenThrow(new IllegalStateException("malformed response"));

        assertNull(service.weeklyAttendance(COURSE, Organizations.ORG_A, STUDENT));
    }

    private static WellbeingParams params() {
        return new WellbeingParams(
                new Weights(new BigDecimal("0.300"), new BigDecimal("0.300"),
                        new BigDecimal("0.200"), new BigDecimal("0.200")),
                new BaseThresholds(39, 70),
                new Hysteresis(42, 37, 72, 65),
                new Windows(4, 5),
                new MessageRules(10, 2, 1, 5, null),
                "America/Argentina/Buenos_Aires", 0L);
    }
}
