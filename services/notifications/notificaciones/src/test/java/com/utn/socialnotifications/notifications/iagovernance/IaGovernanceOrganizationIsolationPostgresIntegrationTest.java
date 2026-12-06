package com.utn.socialnotifications.notifications.iagovernance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.utn.socialnotifications.common.web.ApiException;
import com.utn.socialnotifications.notifications.iagovernance.model.CalibrationStatus;
import com.utn.socialnotifications.notifications.iagovernance.model.GovernanceRecipientType;
import com.utn.socialnotifications.notifications.iagovernance.model.GovernanceSeverity;
import com.utn.socialnotifications.notifications.iagovernance.model.IaGovernanceAlert;
import com.utn.socialnotifications.notifications.iagovernance.repository.CourseIaCalibrationRepository;
import com.utn.socialnotifications.notifications.iagovernance.repository.IaGovernanceAlertRepository;
import com.utn.socialnotifications.notifications.iagovernance.service.CourseCalibrationProjectionService;
import com.utn.socialnotifications.support.Organizations;
import com.utn.socialnotifications.support.PostgresIntegrationTest;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;

/**
 * Organization isolation of the AI-governance alerts and of the calibration projection (A4 N-2),
 * proved on a real PostgreSQL with the NOT NULL organization columns and no default.
 */
@DisplayName("AI governance organization isolation on PostgreSQL")
class IaGovernanceOrganizationIsolationPostgresIntegrationTest extends PostgresIntegrationTest {

    private static final Instant NOW = Instant.parse("2026-10-18T12:00:00Z");

    private static final PageRequest PAGE = PageRequest.of(0, 20);

    @Autowired
    private IaGovernanceAlertRepository alerts;

    @Autowired
    private CourseIaCalibrationRepository calibrations;

    @Autowired
    private CourseCalibrationProjectionService projections;

    @AfterEach
    void cleanUp() {
        alerts.deleteAll();
        calibrations.deleteAll();
    }

    @Test
    @DisplayName("An organization lists, finds and marks only its own alerts")
    void anOrganizationSeesOnlyItsOwnAlerts() {
        IaGovernanceAlert tup = alerts.save(alert(UUID.randomUUID()).inOrganization(Organizations.ORG_A));
        IaGovernanceAlert other = alerts.save(alert(UUID.randomUUID()).inOrganization(Organizations.ORG_B));

        assertThat(alerts.findByOrganizationIdOrderByCreatedAtDesc(Organizations.ORG_A, PAGE).getContent())
                .extracting(IaGovernanceAlert::getId).containsExactly(tup.getId());
        assertThat(alerts.findByOrganizationIdOrderByCreatedAtDesc(Organizations.ORG_B, PAGE).getContent())
                .extracting(IaGovernanceAlert::getId).containsExactly(other.getId());
        assertThat(alerts.findByOrganizationIdAndId(Organizations.ORG_B, tup.getId())).isEmpty();
        assertThat(alerts.findByOrganizationIdAndId(Organizations.ORG_A, other.getId())).isEmpty();
        assertThat(alerts.findByOrganizationIdAndCourseIdOrderByCreatedAtDesc(
                Organizations.ORG_B, tup.getCourseId(), PAGE).getContent()).isEmpty();
    }

    @Test
    @DisplayName("A course keeps the organization that first projected it; another one cannot touch it")
    void aCourseNeverChangesOwner() {
        UUID course = UUID.randomUUID();
        projections.recordCalibrationStatus(Organizations.ORG_A, course, CalibrationStatus.EN_PROCESO, null, NOW);

        assertThrows(ApiException.class, () -> projections.recordRecalibrationResult(
                Organizations.ORG_B, course, 9.0, NOW));
        assertThrows(ApiException.class, () -> projections.findByCourseId(Organizations.ORG_B, course));
        assertThat(projections.findByCourseId(Organizations.ORG_A, course).getOrganizationId())
                .isEqualTo(Organizations.ORG_A);
    }

    private static IaGovernanceAlert alert(final UUID course) {
        return IaGovernanceAlert.forMissingCalibration(UUID.randomUUID(), GovernanceRecipientType.DOCENTE, course,
                GovernanceSeverity.ADVERTENCIA, NOW);
    }
}
