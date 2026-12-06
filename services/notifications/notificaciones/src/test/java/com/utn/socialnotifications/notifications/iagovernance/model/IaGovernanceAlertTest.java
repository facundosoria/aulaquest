package com.utn.socialnotifications.notifications.iagovernance.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class IaGovernanceAlertTest {

    private static final UUID RECIPIENT = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID COURSE = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final Instant WHEN = Instant.parse("2026-03-08T04:00:00Z");

    @Test
    void deviationMetricIsMandatoryForDeviationAlerts() {
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> new IaGovernanceAlert(AlertRecipient.docente(RECIPIENT),
                        GovernanceEventType.DESVIO_RECALIBRACION, COURSE, null,
                        GovernanceSeverity.CRITICA, WHEN, WHEN));
        assertTrue(error.getMessage().contains("deviationMetric"));
    }

    @Test
    void deviationMetricMustNotBeNegative() {
        assertThrows(IllegalArgumentException.class,
                () -> IaGovernanceAlert.forDeviation(RECIPIENT, GovernanceRecipientType.ADMIN, COURSE, -0.1, WHEN));
    }

    @Test
    void preventiveAlertCarriesNoDeviationMetric() {
        IaGovernanceAlert alert = IaGovernanceAlert.forMissingCalibration(
                RECIPIENT, GovernanceRecipientType.DOCENTE, COURSE, GovernanceSeverity.ADVERTENCIA, WHEN);

        assertEquals(GovernanceEventType.CURSO_SIN_CALIBRACION, alert.getEventType());
        assertNull(alert.getDeviationMetric());
        assertEquals(GovernanceSeverity.ADVERTENCIA, alert.getSeverity());
    }

    @Test
    void deviationAlertKeepsTheReportedPercentageAndIsCritical() {
        IaGovernanceAlert alert = IaGovernanceAlert.forDeviation(
                RECIPIENT, GovernanceRecipientType.ADMIN, COURSE, 8.2, WHEN);

        assertEquals(8.2, alert.getDeviationMetric());
        assertEquals(GovernanceSeverity.CRITICA, alert.getSeverity());
        assertEquals(GovernanceEventType.DESVIO_RECALIBRACION, alert.getEventType());
    }

    @Test
    void targetUrlAlwaysPointsAtTheCourseCalibrationConsole() {
        IaGovernanceAlert alert = IaGovernanceAlert.forDeviation(
                RECIPIENT, GovernanceRecipientType.DOCENTE, COURSE, 5.5, WHEN);

        assertEquals("/admin/ia-governance/calibration/" + COURSE, alert.getTargetUrl());
    }

    @Test
    void rejectsMissingMandatoryFields() {
        assertThrows(NullPointerException.class, () -> IaGovernanceAlert.forMissingCalibration(
                null, GovernanceRecipientType.DOCENTE, COURSE, GovernanceSeverity.ADVERTENCIA, WHEN));
        assertThrows(NullPointerException.class, () -> IaGovernanceAlert.forMissingCalibration(
                RECIPIENT, null, COURSE, GovernanceSeverity.ADVERTENCIA, WHEN));
        assertThrows(NullPointerException.class, () -> IaGovernanceAlert.forMissingCalibration(
                RECIPIENT, GovernanceRecipientType.DOCENTE, null, GovernanceSeverity.ADVERTENCIA, WHEN));
        assertThrows(NullPointerException.class, () -> IaGovernanceAlert.forMissingCalibration(
                RECIPIENT, GovernanceRecipientType.DOCENTE, COURSE, null, WHEN));
        assertThrows(NullPointerException.class, () -> IaGovernanceAlert.forMissingCalibration(
                RECIPIENT, GovernanceRecipientType.DOCENTE, COURSE, GovernanceSeverity.ADVERTENCIA, null));
    }

    @Test
    void newAlertStartsUnread() {
        IaGovernanceAlert alert = IaGovernanceAlert.forMissingCalibration(
                RECIPIENT, GovernanceRecipientType.DOCENTE, COURSE, GovernanceSeverity.ADVERTENCIA, WHEN);

        assertFalse(alert.isRead());
        assertNull(alert.getReadAt());
    }

    @Test
    void markReadKeepsTheFirstTimestamp() {
        IaGovernanceAlert alert = IaGovernanceAlert.forMissingCalibration(
                RECIPIENT, GovernanceRecipientType.DOCENTE, COURSE, GovernanceSeverity.ADVERTENCIA, WHEN);
        Instant firstRead = Instant.parse("2026-03-08T12:00:00Z");

        alert.markRead(firstRead);
        alert.markRead(Instant.parse("2026-03-09T12:00:00Z"));

        assertTrue(alert.isRead());
        assertEquals(firstRead, alert.getReadAt());
    }
}
