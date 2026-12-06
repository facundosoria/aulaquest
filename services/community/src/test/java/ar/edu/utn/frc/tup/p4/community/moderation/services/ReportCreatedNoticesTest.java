package ar.edu.utn.frc.tup.p4.community.moderation.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortModeratorAssignmentJpaRepository;
import ar.edu.utn.frc.tup.p4.community.integration.courses.CourseClient;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.CommunityEventPublisher;
import ar.edu.utn.frc.tup.p4.community.moderation.entities.ContentReportEntity;
import ar.edu.utn.frc.tup.p4.community.moderation.repositories.ContentReportJpaRepository;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ReportCreatedNoticesTest {

    private static final UUID COHORT_ID = UUID.randomUUID();
    private static final UUID ORGANIZATION_ID = UUID.randomUUID();
    private static final UUID STUDENT_MODERATOR_ID = UUID.randomUUID();
    private static final UUID PROFESSOR_ID = UUID.randomUUID();

    private ContentReportJpaRepository reports;
    private CohortModeratorAssignmentJpaRepository assignments;
    private CourseClient courseClient;
    private CommunityEventPublisher publisher;
    private ReportCreatedNotices notices;

    @BeforeEach
    void setUp() {
        reports = mock(ContentReportJpaRepository.class);
        assignments = mock(CohortModeratorAssignmentJpaRepository.class);
        courseClient = mock(CourseClient.class);
        publisher = mock(CommunityEventPublisher.class);
        notices = new ReportCreatedNotices(reports, assignments, courseClient, publisher);
        when(assignments.findActiveStudentUserIds(any(), any())).thenReturn(List.of(STUDENT_MODERATOR_ID));
    }

    @Test
    @DisplayName("El primer reporte pendiente avisa a los alumnos moderadores y al staff de la cohorte")
    void firstPendingReportNotifiesStudentModeratorsAndStaff() {
        when(courseClient.getActiveReportManagers(COHORT_ID, ORGANIZATION_ID)).thenReturn(Set.of(PROFESSOR_ID));

        assertThat(notices.recipientsOfNextReport(COHORT_ID, ORGANIZATION_ID))
                .containsExactlyInAnyOrder(STUDENT_MODERATOR_ID, PROFESSOR_ID);
    }

    @Test
    @DisplayName("Con reportes ya pendientes no avisa a nadie ni consulta tpi-course")
    void queueWithPendingReportsNotifiesNobody() {
        when(reports.existsByCohortIdAndStatus(COHORT_ID, ContentReportEntity.STATUS_PENDING)).thenReturn(true);

        assertThat(notices.recipientsOfNextReport(COHORT_ID, ORGANIZATION_ID)).isEmpty();

        verifyNoInteractions(courseClient, assignments);
    }

    @Test
    @DisplayName("Si tpi-course falla igual avisa a los alumnos moderadores y el reporte no se pierde")
    void courseFailureStillNotifiesStudentModerators() {
        when(courseClient.getActiveReportManagers(COHORT_ID, ORGANIZATION_ID))
                .thenThrow(CommunityException.serviceUnavailable("caido", 30, "courses"));

        assertThat(notices.recipientsOfNextReport(COHORT_ID, ORGANIZATION_ID)).containsExactly(STUDENT_MODERATOR_ID);
    }

    @Test
    @DisplayName("publish registra un evento por destinatario")
    void publishRecordsOneEventPerRecipient() {
        ContentReportEntity report = new ContentReportEntity();

        notices.publish(report, Set.of(STUDENT_MODERATOR_ID, PROFESSOR_ID));

        verify(publisher).reportCreated(report, STUDENT_MODERATOR_ID);
        verify(publisher).reportCreated(report, PROFESSOR_ID);
    }
}
