package com.utn.socialnotifications.notifications.iagovernance.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.notifications.iagovernance.IaGovernanceProperties;
import com.utn.socialnotifications.notifications.iagovernance.model.CalibrationApproval;
import com.utn.socialnotifications.notifications.iagovernance.model.CalibrationStatus;
import com.utn.socialnotifications.notifications.iagovernance.model.CourseIaCalibration;
import com.utn.socialnotifications.notifications.iagovernance.model.CourseProjection;
import com.utn.socialnotifications.notifications.iagovernance.model.AlertRecipient;
import com.utn.socialnotifications.notifications.iagovernance.model.GovernanceEventType;
import com.utn.socialnotifications.notifications.iagovernance.model.GovernanceRecipientType;
import com.utn.socialnotifications.notifications.iagovernance.model.GovernanceSeverity;
import com.utn.socialnotifications.notifications.iagovernance.model.IaGovernanceAlert;
import com.utn.socialnotifications.notifications.iagovernance.model.ProjectedCourseStatus;
import com.utn.socialnotifications.notifications.iagovernance.repository.CourseIaCalibrationRepository;
import com.utn.socialnotifications.notifications.iagovernance.repository.IaGovernanceAlertRepository;
import com.utn.socialnotifications.support.Organizations;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class PreventiveCalibrationScannerTest {

    private static final UUID COURSE = UUID.fromString("55555555-5555-5555-5555-555555555555");
    private static final UUID DOCENTE = UUID.fromString("66666666-6666-6666-6666-666666666666");
    private static final UUID ADMIN = UUID.fromString("77777777-7777-7777-7777-777777777777");

    /** 8 March, the morning the job runs in the BDD scenarios. */
    private static final Instant NOW = Instant.parse("2026-03-08T04:00:00Z");

    /** 15 March, exactly 7 days after the run. */
    private static final Instant STARTS_IN_SEVEN_DAYS = Instant.parse("2026-03-15T04:00:00Z");

    @Mock
    private CourseIaCalibrationRepository calibrationRepository;

    @Mock
    private IaGovernanceAlertRepository alertRepository;

    @Mock
    private GovernanceBellDispatcher bellDispatcher;

    private PreventiveCalibrationScanner scanner;

    @BeforeEach
    void setUp() {
        scanner = new PreventiveCalibrationScanner(
                calibrationRepository,
                alertRepository,
                IaGovernanceProperties.withDefaults(Duration.ofDays(7), Duration.ofHours(48), 5.0),
                new GovernanceRecipientResolver(),
                bellDispatcher);
    }

    private CourseIaCalibration draftStartingAt(final Instant startsAt, final UUID titular) {
        return new CourseIaCalibration(Organizations.ORG_A, COURSE, CalibrationStatus.NO_CALIBRADA, null, null,
                new CourseProjection(ProjectedCourseStatus.DRAFT, startsAt, titular), NOW);
    }

    @Test
    void scansWholeCalendarDaysNotExactHours() {
        when(calibrationRepository.findUncalibratedDraftsStartingBefore(any(), any())).thenReturn(List.of());

        scanner.scan(NOW);

        // The story says "7 días corridos o menos": a scan at dawn on 8 March must already reach a
        // course starting at any hour of 15 March, not only one starting after 04:00.
        verify(calibrationRepository).findUncalibratedDraftsStartingBefore(
                NOW, Instant.parse("2026-03-15T23:59:59.999999999Z"));
    }

    @Test
    void alertsOnlyTheTitularSevenDaysBeforeTheStart() {
        when(calibrationRepository.findUncalibratedDraftsStartingBefore(any(), any()))
                .thenReturn(List.of(draftStartingAt(STARTS_IN_SEVEN_DAYS, DOCENTE)));

        PreventiveScanSummary summary = scanner.scan(NOW);

        ArgumentCaptor<IaGovernanceAlert> saved = ArgumentCaptor.forClass(IaGovernanceAlert.class);
        verify(alertRepository).save(saved.capture());
        List<IaGovernanceAlert> alerts = saved.getAllValues();

        assertEquals(DOCENTE, alerts.get(0).getRecipientId());
        assertEquals(GovernanceRecipientType.DOCENTE, alerts.get(0).getRecipientType());
        for (IaGovernanceAlert alert : alerts) {
            assertEquals(GovernanceEventType.CURSO_SIN_CALIBRACION, alert.getEventType());
            assertEquals(GovernanceSeverity.ADVERTENCIA, alert.getSeverity());
            assertEquals("/admin/ia-governance/calibration/" + COURSE, alert.getTargetUrl());
        }
        assertEquals(new PreventiveScanSummary(1, 1, 0), summary);
    }

    @Test
    void escalatesToCriticalInsideTheFortyEightHourWindow() {
        when(calibrationRepository.findUncalibratedDraftsStartingBefore(any(), any()))
                .thenReturn(List.of(draftStartingAt(NOW.plus(Duration.ofHours(30)), DOCENTE)));

        scanner.scan(NOW);

        ArgumentCaptor<IaGovernanceAlert> saved = ArgumentCaptor.forClass(IaGovernanceAlert.class);
        verify(alertRepository).save(saved.capture());
        for (IaGovernanceAlert alert : saved.getAllValues()) {
            assertEquals(GovernanceSeverity.CRITICA, alert.getSeverity());
        }
    }

    @Test
    void doesNotRepeatAnAlertTheRecipientAlreadyGot() {
        when(calibrationRepository.findUncalibratedDraftsStartingBefore(any(), any()))
                .thenReturn(List.of(draftStartingAt(STARTS_IN_SEVEN_DAYS, DOCENTE)));
        when(alertRepository.existsByCourseIdAndRecipientIdAndEventTypeAndSeverity(
                COURSE, DOCENTE, GovernanceEventType.CURSO_SIN_CALIBRACION, GovernanceSeverity.ADVERTENCIA))
                .thenReturn(true);

        PreventiveScanSummary summary = scanner.scan(NOW);

        verify(alertRepository, never()).save(org.mockito.ArgumentMatchers.argThat(
                alert -> alert != null && DOCENTE.equals(alert.getRecipientId())));
        assertEquals(new PreventiveScanSummary(1, 0, 1), summary);
    }

    @Test
    void alertsNobodyWhenTheCourseHasNoTitular() {
        when(calibrationRepository.findUncalibratedDraftsStartingBefore(any(), any()))
                .thenReturn(List.of(draftStartingAt(STARTS_IN_SEVEN_DAYS, null)));

        PreventiveScanSummary summary = scanner.scan(NOW);

        verify(alertRepository, never()).save(any());
        assertEquals(0, summary.raisedAlerts());
    }

    @Test
    void raisesNothingWhenNoCourseIsInsideTheWindow() {
        when(calibrationRepository.findUncalibratedDraftsStartingBefore(any(), any())).thenReturn(List.of());

        PreventiveScanSummary summary = scanner.scan(NOW);

        verify(alertRepository, never()).save(any());
        assertEquals(new PreventiveScanSummary(0, 0, 0), summary);
    }

    @Test
    void rejectsACriticalWindowWiderThanTheWarningOne() {
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> IaGovernanceProperties.withDefaults(Duration.ofHours(48), Duration.ofDays(7), 5.0));
    }

    @Test
    void appliesTheConfiguredWindowsInsteadOfHardcodedOnes() {
        scanner = new PreventiveCalibrationScanner(
                calibrationRepository,
                alertRepository,
                IaGovernanceProperties.withDefaults(Duration.ofDays(30), Duration.ofDays(10), 5.0),
                new GovernanceRecipientResolver(),
                bellDispatcher);
        when(calibrationRepository.findUncalibratedDraftsStartingBefore(any(), any()))
                .thenReturn(List.of(draftStartingAt(NOW.plus(Duration.ofDays(9)), DOCENTE)));

        scanner.scan(NOW);

        verify(calibrationRepository).findUncalibratedDraftsStartingBefore(
                eq(NOW), eq(Instant.parse("2026-04-07T23:59:59.999999999Z")));
        ArgumentCaptor<IaGovernanceAlert> saved = ArgumentCaptor.forClass(IaGovernanceAlert.class);
        verify(alertRepository).save(saved.capture());
        assertEquals(GovernanceSeverity.CRITICA, saved.getValue().getSeverity());
    }
}
