package ar.edu.utn.frc.tup.p4.jobs;

import ar.edu.utn.frc.tup.p4.configs.InvitationProperties;
import ar.edu.utn.frc.tup.p4.services.invitation.InvitationAlertService;
import ar.edu.utn.frc.tup.p4.services.invitation.InvitationRetryService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The scheduled entry points: the alert is off by default and a failed run never stops the next. */
@ExtendWith(MockitoExtension.class)
class InvitationJobsTest {

    @Mock
    private InvitationAlertService alertService;

    @Mock
    private InvitationRetryService retryService;

    private InvitationAlertJob alertJob(boolean enabled) {
        InvitationProperties properties = new InvitationProperties();
        properties.setAlertEnabled(enabled);
        return new InvitationAlertJob(alertService, properties);
    }

    @Test
    void theAlertIsOffUnlessSomebodySwitchesItOn() {
        alertJob(new InvitationProperties().isAlertEnabled()).run();

        verify(alertService, never()).alertUnfinished(any());
    }

    @Test
    void theAlertRunsWhenItIsSwitchedOn() {
        alertJob(true).run();

        verify(alertService).alertUnfinished(any(Instant.class));
    }

    @Test
    void aFailedAlertRunIsLoggedNotThrown() {
        when(alertService.alertUnfinished(any())).thenThrow(new IllegalStateException("boom"));

        assertDoesNotThrow(() -> alertJob(true).run());
    }

    @Test
    void theRetryJobRunsThePassAndSurvivesAFailure() {
        InvitationRetryJob job = new InvitationRetryJob(retryService);

        job.run();
        verify(retryService).retryStalled(any(Instant.class));

        when(retryService.retryStalled(any())).thenThrow(new IllegalStateException("boom"));
        assertDoesNotThrow(job::run);
    }
}
