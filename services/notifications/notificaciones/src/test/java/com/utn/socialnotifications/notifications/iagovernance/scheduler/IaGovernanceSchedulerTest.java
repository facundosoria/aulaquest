package com.utn.socialnotifications.notifications.iagovernance.scheduler;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.notifications.iagovernance.service.PreventiveCalibrationScanner;
import com.utn.socialnotifications.notifications.iagovernance.service.PreventiveScanSummary;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class IaGovernanceSchedulerTest {

    @Mock
    private PreventiveCalibrationScanner scanner;

    @Test
    void runsThePreventiveScan() {
        when(scanner.scan(any())).thenReturn(new PreventiveScanSummary(2, 3, 0));

        new IaGovernanceScheduler(scanner).runPreventiveScan();

        verify(scanner).scan(any());
    }

    @Test
    void swallowsAFailureSoTheScheduleSurvives() {
        doThrow(new IllegalStateException("database down")).when(scanner).scan(any());

        Assertions.assertDoesNotThrow(() -> new IaGovernanceScheduler(scanner).runPreventiveScan());
    }
}
