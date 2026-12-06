package com.utn.socialnotifications.notifications.iagovernance.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.support.Organizations;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;

@DataJpaTest
class IaGovernanceJpaTest {

    private static final Instant WHEN = Instant.parse("2026-03-08T04:00:00Z");

    @PersistenceContext
    private EntityManager entityManager;

    @Test
    void savesAndLoadsAPreventiveAlertRoundTrip() {
        UUID recipient = UUID.randomUUID();
        UUID course = UUID.randomUUID();
        IaGovernanceAlert alert = IaGovernanceAlert.forMissingCalibration(
                recipient, GovernanceRecipientType.DOCENTE, course, GovernanceSeverity.ADVERTENCIA, WHEN).inOrganization(Organizations.ORG_A);
        entityManager.persist(alert);
        entityManager.flush();
        entityManager.clear();

        IaGovernanceAlert loaded = entityManager.find(IaGovernanceAlert.class, alert.getId());
        assertNotNull(loaded);
        assertEquals(recipient, loaded.getRecipientId());
        assertEquals(GovernanceRecipientType.DOCENTE, loaded.getRecipientType());
        assertEquals(GovernanceEventType.CURSO_SIN_CALIBRACION, loaded.getEventType());
        assertEquals(course, loaded.getCourseId());
        assertNull(loaded.getDeviationMetric());
        assertEquals(GovernanceSeverity.ADVERTENCIA, loaded.getSeverity());
        assertEquals("/admin/ia-governance/calibration/" + course, loaded.getTargetUrl());
        assertEquals(WHEN, loaded.getEventDate());
        assertFalse(loaded.isRead());
    }

    @Test
    void savesAndLoadsADeviationAlertRoundTrip() {
        IaGovernanceAlert alert = IaGovernanceAlert.forDeviation(
                UUID.randomUUID(), GovernanceRecipientType.ADMIN, UUID.randomUUID(), 8.2, WHEN).inOrganization(Organizations.ORG_A);
        entityManager.persist(alert);
        entityManager.flush();
        entityManager.clear();

        IaGovernanceAlert loaded = entityManager.find(IaGovernanceAlert.class, alert.getId());
        assertEquals(8.2, loaded.getDeviationMetric());
        assertEquals(GovernanceRecipientType.ADMIN, loaded.getRecipientType());
        assertEquals(GovernanceSeverity.CRITICA, loaded.getSeverity());
    }

    @Test
    void persistsTheReadTransition() {
        IaGovernanceAlert alert = IaGovernanceAlert.forDeviation(
                UUID.randomUUID(), GovernanceRecipientType.DOCENTE, UUID.randomUUID(), 6.0, WHEN).inOrganization(Organizations.ORG_A);
        entityManager.persist(alert);
        entityManager.flush();

        Instant readAt = Instant.parse("2026-03-08T13:30:00Z");
        entityManager.find(IaGovernanceAlert.class, alert.getId()).markRead(readAt);
        entityManager.flush();
        entityManager.clear();

        IaGovernanceAlert loaded = entityManager.find(IaGovernanceAlert.class, alert.getId());
        assertTrue(loaded.isRead());
        assertEquals(readAt, loaded.getReadAt());
    }

    @Test
    void savesAndLoadsTheCalibrationProjectionRoundTrip() {
        UUID course = UUID.randomUUID();
        UUID docente = UUID.randomUUID();
        Instant startsAt = Instant.parse("2026-03-15T09:00:00Z");
        entityManager.persist(new CourseIaCalibration(Organizations.ORG_A, course, CalibrationStatus.NO_CALIBRADA, null, null,
                new CourseProjection(ProjectedCourseStatus.DRAFT, startsAt, docente), WHEN));
        entityManager.flush();
        entityManager.clear();

        CourseIaCalibration loaded = entityManager.find(CourseIaCalibration.class, course);
        assertNotNull(loaded);
        assertEquals(CalibrationStatus.NO_CALIBRADA, loaded.getStatus());
        assertEquals(ProjectedCourseStatus.DRAFT, loaded.getCourseStatus());
        assertEquals(startsAt, loaded.getStartsAt());
        assertEquals(docente, loaded.getTitularDocenteId());
        assertTrue(loaded.isDraft());
        assertFalse(loaded.isApproved());
    }

    @Test
    void persistsTheApprovalTransition() {
        UUID course = UUID.randomUUID();
        UUID docente = UUID.randomUUID();
        entityManager.persist(new CourseIaCalibration(Organizations.ORG_A, course, CalibrationStatus.EN_PROCESO, null, null,
                new CourseProjection(ProjectedCourseStatus.DRAFT, Instant.parse("2026-03-15T09:00:00Z"), docente),
                WHEN));
        entityManager.flush();

        Instant approvedAt = Instant.parse("2026-03-07T11:00:00Z");
        entityManager.find(CourseIaCalibration.class, course).approve(docente, approvedAt);
        entityManager.flush();
        entityManager.clear();

        CourseIaCalibration loaded = entityManager.find(CourseIaCalibration.class, course);
        assertTrue(loaded.isApproved());
        assertEquals(docente, loaded.getApprovedByDocenteId());
        assertEquals(approvedAt, loaded.getApprovedAt());
    }
}
