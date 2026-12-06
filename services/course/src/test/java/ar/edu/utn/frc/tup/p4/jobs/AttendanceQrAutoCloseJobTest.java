package ar.edu.utn.frc.tup.p4.jobs;

import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceQrAutoCloseService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Duration;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The scheduled entry point: it closes what passed the limit and a failed run never stops the next. */
@ExtendWith(MockitoExtension.class)
class AttendanceQrAutoCloseJobTest {

    @Mock
    private AttendanceQrAutoCloseService autoCloseService;

    @Test
    void closesTheClassesOpenedBeforeTheMaximum() {
        LocalDateTime before = LocalDateTime.now();

        new AttendanceQrAutoCloseJob(autoCloseService, 240).run();

        ArgumentCaptor<LocalDateTime> limit = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(autoCloseService).closeOpenedBefore(limit.capture());
        assertThat(Duration.between(limit.getValue(), before).toMinutes()).isBetween(239L, 240L);
    }

    @Test
    void aFailedRunIsLoggedNotThrown() {
        when(autoCloseService.closeOpenedBefore(any())).thenThrow(new IllegalStateException("boom"));

        assertDoesNotThrow(() -> new AttendanceQrAutoCloseJob(autoCloseService, 240).run());
    }
}
