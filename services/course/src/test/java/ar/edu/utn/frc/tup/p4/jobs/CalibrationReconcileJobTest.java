package ar.edu.utn.frc.tup.p4.jobs;

import ar.edu.utn.frc.tup.p4.clients.ActiveCalibration;
import ar.edu.utn.frc.tup.p4.clients.ActiveCalibrationClient;
import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.entities.CalibrationStatus;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CalibrationProjectionService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.data.domain.Pageable;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CalibrationReconcileJobTest {

    @Mock
    private CourseCohortRepository cohortRepository;

    @Mock
    private ActiveCalibrationClient activeCalibrationClient;

    @Mock
    private CalibrationProjectionService projection;

    @Test
    void reconcilesEveryCohortOfThePage() {
        CourseCohort cohort = new CourseCohort();
        cohort.setCourseBase(TestOrganization.courseBase(new Institution("UTN", true), "Course"));
        UUID cohortId = UUID.randomUUID();
        cohort.setId(cohortId);
        when(cohortRepository.findForCalibrationReconcileAfter(any(), any(), any(), any(), any(Pageable.class)))
                .thenReturn(List.of(cohort));
        ActiveCalibration active = new ActiveCalibration(cohortId, UUID.randomUUID(), Instant.now());
        when(activeCalibrationClient.findActive(cohortId, TestOrganization.ID)).thenReturn(Optional.of(active));

        new CalibrationReconcileJob(cohortRepository, activeCalibrationClient, projection, true, 200, 30).run();

        verify(projection).reconcile(eq(cohortId), eq(Optional.of(active)), any());
    }

    @Test
    void readsCalibrationWithTheOrganizationOwnedByEachCohort() {
        UUID organizationA = TestOrganization.ID;
        UUID organizationB = UUID.fromString("00000000-0000-4000-8000-0000000000b2");
        Institution institution = new Institution("Multi-organization", true);
        CourseCohort cohortA = new CourseCohort();
        cohortA.setCourseBase(new CourseBase(institution, "A", "Course A", null, null, null, organizationA));
        cohortA.setId(UUID.randomUUID());
        CourseCohort cohortB = new CourseCohort();
        cohortB.setCourseBase(new CourseBase(institution, "B", "Course B", null, null, null, organizationB));
        cohortB.setId(UUID.randomUUID());
        when(cohortRepository.findForCalibrationReconcileAfter(any(), any(), any(), any(), any(Pageable.class)))
                .thenReturn(List.of(cohortA, cohortB));
        when(activeCalibrationClient.findActive(cohortA.getId(), organizationA)).thenReturn(Optional.empty());
        when(activeCalibrationClient.findActive(cohortB.getId(), organizationB)).thenReturn(Optional.empty());

        new CalibrationReconcileJob(cohortRepository, activeCalibrationClient, projection, true, 200, 30).run();

        verify(activeCalibrationClient).findActive(cohortA.getId(), organizationA);
        verify(activeCalibrationClient).findActive(cohortB.getId(), organizationB);
        verify(projection).reconcile(eq(cohortA.getId()), eq(Optional.empty()), any());
        verify(projection).reconcile(eq(cohortB.getId()), eq(Optional.empty()), any());
    }

    @Test
    void reconcilesEveryBatchUsingTheIdCursor() {
        CourseCohort first = new CourseCohort();
        first.setCourseBase(TestOrganization.courseBase(new Institution("UTN", true), "Course"));
        first.setId(UUID.randomUUID());
        CourseCohort second = new CourseCohort();
        second.setCourseBase(TestOrganization.courseBase(new Institution("UTN", true), "Course"));
        second.setId(UUID.randomUUID());
        when(cohortRepository.findForCalibrationReconcileAfter(any(), any(), any(), any(), any(Pageable.class)))
                .thenReturn(List.of(first))
                .thenReturn(List.of(second))
                .thenReturn(List.of());
        when(activeCalibrationClient.findActive(any(), any())).thenReturn(Optional.empty());

        new CalibrationReconcileJob(cohortRepository, activeCalibrationClient, projection, true, 1, 30).run();

        verify(projection).reconcile(eq(first.getId()), any(), any());
        verify(projection).reconcile(eq(second.getId()), any(), any());
    }

    @Test
    void passesCutoffAndPendingStatusToRepository() {
        when(cohortRepository.findForCalibrationReconcileAfter(any(), any(), any(), any(), any(Pageable.class)))
                .thenReturn(List.of());
        Instant beforeRun = Instant.now().minus(Duration.ofMinutes(30));

        new CalibrationReconcileJob(cohortRepository, activeCalibrationClient, projection, true, 50, 30).run();

        ArgumentCaptor<CohortStatus> statusCaptor = ArgumentCaptor.forClass(CohortStatus.class);
        ArgumentCaptor<CalibrationStatus> pendingCaptor = ArgumentCaptor.forClass(CalibrationStatus.class);
        ArgumentCaptor<Instant> cutoffCaptor = ArgumentCaptor.forClass(Instant.class);

        verify(cohortRepository).findForCalibrationReconcileAfter(
                statusCaptor.capture(), pendingCaptor.capture(), cutoffCaptor.capture(), any(), any());

        assertThat(statusCaptor.getValue()).isEqualTo(CohortStatus.ARCHIVED);
        assertThat(pendingCaptor.getValue()).isEqualTo(CalibrationStatus.PENDING);
        assertThat(cutoffCaptor.getValue()).isAfterOrEqualTo(beforeRun.minusSeconds(2));
        assertThat(cutoffCaptor.getValue()).isBeforeOrEqualTo(Instant.now().minus(Duration.ofMinutes(30)).plusSeconds(2));
    }

    @Test
    void minIntervalLowerThan30IsClampedTo30Minutes() {
        when(cohortRepository.findForCalibrationReconcileAfter(any(), any(), any(), any(), any(Pageable.class)))
                .thenReturn(List.of());
        Instant beforeRun = Instant.now().minus(Duration.ofMinutes(30));

        // Pass 5 minutes: should be clamped to MIN_ALLOWED_INTERVAL_MINUTES (30)
        new CalibrationReconcileJob(cohortRepository, activeCalibrationClient, projection, true, 50, 5).run();

        ArgumentCaptor<Instant> cutoffCaptor = ArgumentCaptor.forClass(Instant.class);
        verify(cohortRepository).findForCalibrationReconcileAfter(any(), any(), cutoffCaptor.capture(), any(), any());

        assertThat(cutoffCaptor.getValue()).isAfterOrEqualTo(beforeRun.minusSeconds(2));
        assertThat(cutoffCaptor.getValue()).isBeforeOrEqualTo(Instant.now().minus(Duration.ofMinutes(30)).plusSeconds(2));
    }

    @Test
    void customMinIntervalIsHonoured() {
        when(cohortRepository.findForCalibrationReconcileAfter(any(), any(), any(), any(), any(Pageable.class)))
                .thenReturn(List.of());
        Instant beforeRun = Instant.now().minus(Duration.ofMinutes(45));

        new CalibrationReconcileJob(cohortRepository, activeCalibrationClient, projection, true, 50, 45).run();

        ArgumentCaptor<Instant> cutoffCaptor = ArgumentCaptor.forClass(Instant.class);
        verify(cohortRepository).findForCalibrationReconcileAfter(any(), any(), cutoffCaptor.capture(), any(), any());

        assertThat(cutoffCaptor.getValue()).isAfterOrEqualTo(beforeRun.minusSeconds(2));
        assertThat(cutoffCaptor.getValue()).isBeforeOrEqualTo(Instant.now().minus(Duration.ofMinutes(45)).plusSeconds(2));
    }

    @Test
    void aFailingCohortDoesNotStopThePass() {
        CourseCohort failing = new CourseCohort();
        failing.setCourseBase(TestOrganization.courseBase(new Institution("UTN", true), "Course"));
        failing.setId(UUID.randomUUID());
        CourseCohort healthy = new CourseCohort();
        healthy.setCourseBase(TestOrganization.courseBase(new Institution("UTN", true), "Course"));
        healthy.setId(UUID.randomUUID());
        when(cohortRepository.findForCalibrationReconcileAfter(any(), any(), any(), any(), any(Pageable.class)))
                .thenReturn(List.of(failing, healthy));
        when(activeCalibrationClient.findActive(failing.getId(), TestOrganization.ID))
                .thenThrow(new IllegalStateException("boom"));
        when(activeCalibrationClient.findActive(healthy.getId(), TestOrganization.ID)).thenReturn(Optional.empty());

        new CalibrationReconcileJob(cohortRepository, activeCalibrationClient, projection, true, 200, 30).run();

        verify(projection, never()).reconcile(eq(failing.getId()), any(), any());
        verify(projection).reconcile(eq(healthy.getId()), eq(Optional.empty()), any());
    }

    @Test
    void aDisabledJobDoesNotTouchTheDatabase() {
        new CalibrationReconcileJob(cohortRepository, activeCalibrationClient, projection, false, 200, 30).run();

        verify(cohortRepository, never()).findForCalibrationReconcileAfter(any(), any(), any(), any(), any());
    }

    @Test
    void theMockClientDoesNotRegisterTheJob() {
        new ApplicationContextRunner()
                .withPropertyValues("app.llm.active-calibration-client=mock")
                .withUserConfiguration(CalibrationReconcileJob.class)
                .run(context -> assertThat(context).doesNotHaveBean(CalibrationReconcileJob.class));
    }
}
