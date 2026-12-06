package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.StudentActivitySummaryDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.AlertNotificationRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.notices.ManualNoticeRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.notices.ManualNoticeResultDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.Alert;
import ar.edu.utn.frc.tup.p4.reporting.entities.AlertIndicator;
import ar.edu.utn.frc.tup.p4.reporting.entities.AlertThreshold;
import ar.edu.utn.frc.tup.p4.reporting.entities.RiskLevel;
import ar.edu.utn.frc.tup.p4.reporting.services.CohortSummaryQuery;
import ar.edu.utn.frc.tup.p4.reporting.services.ManualNoticeService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.function.Executable;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link AlertNotificationDispatcher}.
 */
@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("Unit tests for AlertNotificationDispatcher")
class AlertNotificationDispatcherTest {

    private static final UUID ORGANIZATION_ID = UUID.fromString("44444444-4444-4444-8444-444444444444");
    private static final String COURSE_ID = "CS-101";

    @Mock
    private CohortSummaryQuery cohortSummaryQuery;

    @Mock
    private ManualNoticeService manualNoticeService;

    private AlertNotificationDispatcher dispatcher;

    @BeforeEach
    void setUp() {
        dispatcher = new AlertNotificationDispatcher(
                cohortSummaryQuery,
                manualNoticeService
        );
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("dispatchAlertNotifications: null course id throws BAD_REQUEST")
    void dispatchAlertNotifications_nullCourseId_throwsBadRequestException() {
        // GIVEN
        final Alert alert = new Alert();
        alert.setId(UUID.randomUUID());
        alert.setCourseId(null);
        alert.setIndicator(AlertIndicator.HIGH_RISK_STUDENTS_RATE);

        // WHEN
        final Executable action = () -> dispatcher.dispatchAlertNotifications(alert, null);

        // THEN
        final ResponseStatusException ex = assertThrows(ResponseStatusException.class, action);
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
        assertTrue(ex.getReason().contains("Alert must be associated with a course"));
        verify(manualNoticeService, never()).notify(any(), any(), any(), any());
    }

    @Test
    @DisplayName("dispatchAlertNotifications: no students to notify throws BAD_REQUEST")
    void dispatchAlertNotifications_noStudents_throwsBadRequestException() {
        // GIVEN
        final Alert alert = new Alert();
        alert.setId(UUID.randomUUID());
        alert.setCourseId(COURSE_ID);
        alert.setIndicator(AlertIndicator.HIGH_RISK_STUDENTS_RATE);

        when(cohortSummaryQuery.getCohortSummary(COURSE_ID)).thenReturn(List.of());

        // WHEN
        final Executable action = () -> dispatcher.dispatchAlertNotifications(alert, null);

        // THEN
        final ResponseStatusException ex = assertThrows(ResponseStatusException.class, action);
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
        assertTrue(ex.getReason().contains("No affected students found"));
        verify(manualNoticeService, never()).notify(any(), any(), any(), any());
    }

    @Test
    @DisplayName("dispatchAlertNotifications: explicit student IDs dispatches notices")
    void dispatchAlertNotifications_explicitStudentIds_dispatchesNotices() {
        // GIVEN
        final UUID alertId = UUID.randomUUID();
        final Alert alert = new Alert();
        alert.setId(alertId);
        alert.setCourseId(COURSE_ID);

        final UUID s1 = UUID.randomUUID();
        final UUID s2 = UUID.randomUUID();
        final AlertNotificationRequestDto request = AlertNotificationRequestDto.builder()
                .studentIds(List.of(s1, s2))
                .reason("Riesgo detectado")
                .build();

        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("prof_carballo", "pass")
        );

        when(cohortSummaryQuery.isStudentEnrolled(eq(COURSE_ID), any())).thenReturn(true);
        when(manualNoticeService.notify(any(ManualNoticeRequestDto.class), any(String.class), any(String.class), any()))
                .thenReturn(ManualNoticeResultDto.builder().noticeId(UUID.randomUUID()).build());

        // WHEN
        final int count = dispatcher.dispatchAlertNotifications(alert, request);

        // THEN
        assertEquals(2, count);
        verify(manualNoticeService, times(2)).notify(any(ManualNoticeRequestDto.class), any(String.class), eq("prof_carballo"), any());
    }

    @Test
    @DisplayName("dispatchAlertNotifications: unenrolled student throws BAD_REQUEST")
    void dispatchAlertNotifications_unenrolledStudent_throwsBadRequestException() {
        // GIVEN
        final Alert alert = new Alert();
        alert.setId(UUID.randomUUID());
        alert.setCourseId(COURSE_ID);

        final UUID outsideStudent = UUID.randomUUID();
        final AlertNotificationRequestDto request = AlertNotificationRequestDto.builder()
                .studentIds(List.of(outsideStudent))
                .build();

        when(cohortSummaryQuery.isStudentEnrolled(COURSE_ID, outsideStudent.toString())).thenReturn(false);

        // WHEN
        final Executable action = () -> dispatcher.dispatchAlertNotifications(alert, request);

        // THEN
        final ResponseStatusException ex = assertThrows(ResponseStatusException.class, action);
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
        assertTrue(ex.getReason().contains("is not enrolled in course"));
        verify(manualNoticeService, never()).notify(any(), any(), any(), any());
    }

    @Test
    @DisplayName("dispatchAlertNotifications: without explicit students resolves RED risk students")
    void dispatchAlertNotifications_cohortHighRisk_dispatchesNotices() {
        // GIVEN
        final UUID alertId = UUID.randomUUID();
        final Alert alert = new Alert();
        alert.setId(alertId);
        alert.setCourseId(COURSE_ID);
        alert.setOrganizationId(ORGANIZATION_ID);
        alert.setIndicator(AlertIndicator.HIGH_RISK_STUDENTS_RATE);
        alert.setDetails("High risk rate exceeded");

        final UUID studentId = UUID.randomUUID();
        final StudentActivitySummaryDto summary = StudentActivitySummaryDto.builder()
                .studentId(studentId.toString())
                .riskLevel(RiskLevel.RED)
                .build();

        when(cohortSummaryQuery.getCohortSummary(COURSE_ID)).thenReturn(List.of(summary));
        when(manualNoticeService.notify(any(), any(), any(), any()))
                .thenReturn(ManualNoticeResultDto.builder().noticeId(UUID.randomUUID()).build());

        // WHEN
        final int count = dispatcher.dispatchAlertNotifications(alert, null);

        // THEN
        assertEquals(1, count);
        verify(manualNoticeService).notify(
                any(ManualNoticeRequestDto.class),
                eq("alert-" + alertId + "-student-" + studentId),
                eq("system"),
                eq(ORGANIZATION_ID)
        );
    }

    @Test
    @DisplayName("dispatchAlertNotifications: FAILURE_RATE resolves students with failed challenges")
    void dispatchAlertNotifications_failureRate_dispatchesNotices() {
        // GIVEN
        final UUID alertId = UUID.randomUUID();
        final Alert alert = new Alert();
        alert.setId(alertId);
        alert.setCourseId(COURSE_ID);
        alert.setIndicator(AlertIndicator.FAILURE_RATE);

        final UUID studentId = UUID.randomUUID();
        final StudentActivitySummaryDto summary = StudentActivitySummaryDto.builder()
                .studentId(studentId.toString())
                .challengesFailed(3)
                .riskLevel(RiskLevel.GREEN)
                .build();

        when(cohortSummaryQuery.getCohortSummary(COURSE_ID)).thenReturn(List.of(summary));
        when(manualNoticeService.notify(any(), any(), any(), any()))
                .thenReturn(ManualNoticeResultDto.builder().noticeId(UUID.randomUUID()).build());

        // WHEN
        final int count = dispatcher.dispatchAlertNotifications(alert, null);

        // THEN
        assertEquals(1, count);
        verify(manualNoticeService).notify(
                any(ManualNoticeRequestDto.class),
                eq("alert-" + alertId + "-student-" + studentId),
                eq("system"),
                any()
        );
    }

    @Test
    @DisplayName("dispatchAlertNotifications: INACTIVITY_DAYS resolves inactive students")
    void dispatchAlertNotifications_inactivityDays_dispatchesNotices() {
        // GIVEN
        final UUID alertId = UUID.randomUUID();
        final Alert alert = new Alert();
        alert.setId(alertId);
        alert.setCourseId(COURSE_ID);
        alert.setIndicator(AlertIndicator.INACTIVITY_DAYS);
        alert.setCurrentValue(BigDecimal.valueOf(5));

        final UUID inactiveStudentId = UUID.randomUUID();
        final UUID activeStudentId = UUID.randomUUID();
        final StudentActivitySummaryDto inactiveSummary = StudentActivitySummaryDto.builder()
                .studentId(inactiveStudentId.toString())
                .lastActivityAt(OffsetDateTime.now(ZoneOffset.UTC).minusDays(10))
                .build();
        final StudentActivitySummaryDto activeSummary = StudentActivitySummaryDto.builder()
                .studentId(activeStudentId.toString())
                .lastActivityAt(OffsetDateTime.now(ZoneOffset.UTC).minusDays(1))
                .build();

        when(cohortSummaryQuery.getCohortSummary(COURSE_ID)).thenReturn(List.of(inactiveSummary, activeSummary));
        when(manualNoticeService.notify(any(), any(), any(), any()))
                .thenReturn(ManualNoticeResultDto.builder().noticeId(UUID.randomUUID()).build());

        // WHEN
        final int count = dispatcher.dispatchAlertNotifications(alert, null);

        // THEN
        assertEquals(1, count);
        verify(manualNoticeService).notify(
                any(ManualNoticeRequestDto.class),
                eq("alert-" + alertId + "-student-" + inactiveStudentId),
                eq("system"),
                any()
        );
    }

    @Test
    @DisplayName("dispatchAlertNotifications: DROPOUT_RATE resolves students with 0 attempts")
    void dispatchAlertNotifications_dropoutRate_dispatchesNotices() {
        // GIVEN
        final UUID alertId = UUID.randomUUID();
        final Alert alert = new Alert();
        alert.setId(alertId);
        alert.setCourseId(COURSE_ID);
        alert.setIndicator(AlertIndicator.DROPOUT_RATE);

        final UUID dropoutStudentId = UUID.randomUUID();
        final UUID normalStudentId = UUID.randomUUID();
        final StudentActivitySummaryDto dropoutSummary = StudentActivitySummaryDto.builder()
                .studentId(dropoutStudentId.toString())
                .attempts(0)
                .build();
        final StudentActivitySummaryDto normalSummary = StudentActivitySummaryDto.builder()
                .studentId(normalStudentId.toString())
                .attempts(5)
                .build();

        when(cohortSummaryQuery.getCohortSummary(COURSE_ID)).thenReturn(List.of(dropoutSummary, normalSummary));
        when(manualNoticeService.notify(any(), any(), any(), any()))
                .thenReturn(ManualNoticeResultDto.builder().noticeId(UUID.randomUUID()).build());

        // WHEN
        final int count = dispatcher.dispatchAlertNotifications(alert, null);

        // THEN
        assertEquals(1, count);
        verify(manualNoticeService).notify(
                any(ManualNoticeRequestDto.class),
                eq("alert-" + alertId + "-student-" + dropoutStudentId),
                eq("system"),
                any()
        );
    }

    @Test
    @DisplayName("dispatchAlertNotifications: CSAT indicator without explicit student IDs throws BAD_REQUEST")
    void dispatchAlertNotifications_csatWithoutExplicitStudents_throwsBadRequestException() {
        // GIVEN
        final Alert alert = new Alert();
        alert.setId(UUID.randomUUID());
        alert.setCourseId(COURSE_ID);
        alert.setIndicator(AlertIndicator.CSAT_SATISFACTION);

        final StudentActivitySummaryDto summary = StudentActivitySummaryDto.builder()
                .studentId(UUID.randomUUID().toString())
                .build();
        when(cohortSummaryQuery.getCohortSummary(COURSE_ID)).thenReturn(List.of(summary));

        // WHEN
        final Executable action = () -> dispatcher.dispatchAlertNotifications(alert, null);

        // THEN
        final ResponseStatusException ex = assertThrows(ResponseStatusException.class, action);
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
        assertTrue(ex.getReason().contains("does not target individual students automatically"));
        verify(manualNoticeService, never()).notify(any(), any(), any(), any());
    }

    @Test
    @DisplayName("dispatchAlertNotifications: invalid student UUID string in cohort is ignored gracefully")
    void dispatchAlertNotifications_invalidUuidInCohort_ignoredGracefully() {
        // GIVEN
        final UUID alertId = UUID.randomUUID();
        final Alert alert = new Alert();
        alert.setId(alertId);
        alert.setCourseId(COURSE_ID);
        alert.setIndicator(AlertIndicator.HIGH_RISK_STUDENTS_RATE);

        final UUID validStudentId = UUID.randomUUID();
        final StudentActivitySummaryDto validSummary = StudentActivitySummaryDto.builder()
                .studentId(validStudentId.toString())
                .riskLevel(RiskLevel.RED)
                .build();
        final StudentActivitySummaryDto invalidSummary = StudentActivitySummaryDto.builder()
                .studentId("not-a-valid-uuid")
                .riskLevel(RiskLevel.RED)
                .build();

        when(cohortSummaryQuery.getCohortSummary(COURSE_ID)).thenReturn(List.of(validSummary, invalidSummary));
        when(manualNoticeService.notify(any(), any(), any(), any()))
                .thenReturn(ManualNoticeResultDto.builder().noticeId(UUID.randomUUID()).build());

        // WHEN
        final int count = dispatcher.dispatchAlertNotifications(alert, null);

        // THEN
        assertEquals(1, count);
        verify(manualNoticeService, times(1)).notify(
                any(ManualNoticeRequestDto.class),
                eq("alert-" + alertId + "-student-" + validStudentId),
                eq("system"),
                any()
        );
    }

    @Test
    @DisplayName("dispatchAlertNotifications: INACTIVITY_DAYS resolves threshold from maxValue")
    void dispatchAlertNotifications_inactivityThresholdFromMaxValue_dispatchesNotices() {
        // GIVEN
        final UUID alertId = UUID.randomUUID();
        final AlertThreshold threshold = new AlertThreshold();
        threshold.setMaxValue(BigDecimal.valueOf(7));
        threshold.setMinValue(null);

        final Alert alert = new Alert();
        alert.setId(alertId);
        alert.setCourseId(COURSE_ID);
        alert.setIndicator(AlertIndicator.INACTIVITY_DAYS);
        alert.setThreshold(threshold);
        alert.setCurrentValue(BigDecimal.valueOf(35));

        final UUID overdueStudentId = UUID.randomUUID();
        final UUID recentStudentId = UUID.randomUUID();
        final StudentActivitySummaryDto overdueSummary = StudentActivitySummaryDto.builder()
                .studentId(overdueStudentId.toString())
                .lastActivityAt(OffsetDateTime.now(ZoneOffset.UTC).minusDays(8))
                .build();
        final StudentActivitySummaryDto recentSummary = StudentActivitySummaryDto.builder()
                .studentId(recentStudentId.toString())
                .lastActivityAt(OffsetDateTime.now(ZoneOffset.UTC).minusDays(6))
                .build();

        when(cohortSummaryQuery.getCohortSummary(COURSE_ID)).thenReturn(List.of(overdueSummary, recentSummary));
        when(manualNoticeService.notify(any(), any(), any(), any()))
                .thenReturn(ManualNoticeResultDto.builder().noticeId(UUID.randomUUID()).build());

        // WHEN
        final int count = dispatcher.dispatchAlertNotifications(alert, null);

        // THEN
        assertEquals(1, count);
        verify(manualNoticeService).notify(
                any(ManualNoticeRequestDto.class),
                eq("alert-" + alertId + "-student-" + overdueStudentId),
                eq("system"),
                any()
        );
    }

    @Test
    @DisplayName("resolveCurrentActor: username exceeding 64 characters is truncated to 64")
    void resolveCurrentActor_longActorName_truncatedTo64Characters() {
        // GIVEN
        final String longUsername = "a".repeat(100);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(longUsername, "pwd")
        );

        // WHEN
        final String resolved = dispatcher.resolveCurrentActor();

        // THEN
        assertEquals(64, resolved.length());
        assertEquals("a".repeat(64), resolved);
    }

    @Test
    @DisplayName("dispatchAlertNotifications: reason longer than 450 chars is truncated")
    void dispatchAlertNotifications_longReason_truncatedCleanly() {
        // GIVEN
        final Alert alert = new Alert();
        alert.setId(UUID.randomUUID());
        alert.setCourseId(COURSE_ID);

        final UUID studentId = UUID.randomUUID();
        final String longReason = "A".repeat(600);
        final AlertNotificationRequestDto request = AlertNotificationRequestDto.builder()
                .studentIds(List.of(studentId))
                .reason(longReason)
                .build();

        when(cohortSummaryQuery.isStudentEnrolled(eq(COURSE_ID), any())).thenReturn(true);
        when(manualNoticeService.notify(any(), any(), any(), any()))
                .thenReturn(ManualNoticeResultDto.builder().noticeId(UUID.randomUUID()).build());

        // WHEN
        dispatcher.dispatchAlertNotifications(alert, request);

        // THEN
        final ArgumentCaptor<ManualNoticeRequestDto> captor = ArgumentCaptor.forClass(ManualNoticeRequestDto.class);
        verify(manualNoticeService).notify(captor.capture(), any(String.class), any(String.class), any());
        assertEquals(450, captor.getValue().getReason().length());
    }
}
