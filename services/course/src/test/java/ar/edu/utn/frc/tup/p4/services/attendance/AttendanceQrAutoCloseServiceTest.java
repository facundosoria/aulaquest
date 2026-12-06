package ar.edu.utn.frc.tup.p4.services.attendance;

import ar.edu.utn.frc.tup.p4.entities.AttendanceClassStatus;
import ar.edu.utn.frc.tup.p4.entities.AttendanceMethod;
import ar.edu.utn.frc.tup.p4.entities.ClassSession;
import ar.edu.utn.frc.tup.p4.repositories.ClassSessionRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AttendanceQrAutoCloseServiceTest {

    private static final LocalDateTime LIMIT = LocalDateTime.of(2026, 10, 23, 10, 0);

    @Mock
    private ClassSessionRepository classRepository;

    @Mock
    private AttendanceSettingsService settingsService;

    private ClassSession openClass(UUID cohortId) {
        ClassSession session = new ClassSession();
        session.setCourseCohortId(cohortId);
        session.setMethod(AttendanceMethod.QR);
        session.setStatus(AttendanceClassStatus.OPEN);
        session.markUpdatedBy(UUID.randomUUID());
        return session;
    }

    @Test
    void closesTheClassesLeftOpenAndAsksForOneAlertCheckPerCohort() {
        UUID cohortId = UUID.randomUUID();
        UUID otherCohortId = UUID.randomUUID();
        ClassSession first = openClass(cohortId);
        ClassSession second = openClass(cohortId);
        ClassSession third = openClass(otherCohortId);
        when(classRepository.findByMethodAndStatusAndLastUpdatedDatetimeBefore(
                AttendanceMethod.QR, AttendanceClassStatus.OPEN, LIMIT))
                .thenReturn(List.of(first, second, third));
        when(classRepository.findByMethodAndStatusAndLastUpdatedDatetimeBefore(
                AttendanceMethod.QR_EXIT, AttendanceClassStatus.OPEN, LIMIT)).thenReturn(List.of());

        int closed = new AttendanceQrAutoCloseService(classRepository, settingsService).closeOpenedBefore(LIMIT);

        assertThat(closed).isEqualTo(3);
        assertThat(List.of(first, second, third))
                .allSatisfy(session -> {
                    assertThat(session.getStatus()).isEqualTo(AttendanceClassStatus.CLOSED);
                    assertThat(session.getLastUpdatedUser()).isNull();
                });
        verify(classRepository).saveAll(List.of(first, second, third));
        verify(settingsService).requestAbsenceAlertCheck(cohortId);
        verify(settingsService).requestAbsenceAlertCheck(otherCohortId);
    }

    @Test
    void doesNothingWhenNoClassWasLeftOpen() {
        when(classRepository.findByMethodAndStatusAndLastUpdatedDatetimeBefore(
                AttendanceMethod.QR, AttendanceClassStatus.OPEN, LIMIT)).thenReturn(List.of());
        when(classRepository.findByMethodAndStatusAndLastUpdatedDatetimeBefore(
                AttendanceMethod.QR_EXIT, AttendanceClassStatus.OPEN, LIMIT)).thenReturn(List.of());

        int closed = new AttendanceQrAutoCloseService(classRepository, settingsService).closeOpenedBefore(LIMIT);

        assertThat(closed).isZero();
        verify(settingsService, never()).requestAbsenceAlertCheck(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void closesTheExitClassesLeftOpenToo() {
        UUID cohortId = UUID.randomUUID();
        ClassSession exit = openClass(cohortId);
        exit.setMethod(AttendanceMethod.QR_EXIT);
        when(classRepository.findByMethodAndStatusAndLastUpdatedDatetimeBefore(
                AttendanceMethod.QR, AttendanceClassStatus.OPEN, LIMIT)).thenReturn(List.of());
        when(classRepository.findByMethodAndStatusAndLastUpdatedDatetimeBefore(
                AttendanceMethod.QR_EXIT, AttendanceClassStatus.OPEN, LIMIT)).thenReturn(List.of(exit));

        int closed = new AttendanceQrAutoCloseService(classRepository, settingsService).closeOpenedBefore(LIMIT);

        assertThat(closed).isEqualTo(1);
        assertThat(exit.getStatus()).isEqualTo(AttendanceClassStatus.CLOSED);
        verify(settingsService).requestAbsenceAlertCheck(cohortId);
    }
}
