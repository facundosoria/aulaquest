package ar.edu.utn.frc.tup.p4.llm.outbox;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageRequest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import java.time.Duration;
import java.util.List;

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.times;
import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith({MockitoExtension.class, OutputCaptureExtension.class})
class AttemptClosedRecoveryJobTest {
    @Mock private MissingAttemptClosedRepository missing;
    @Mock private AttemptClosedRecoveryService recovery;

    @Test
    void failureDoesNotBlockOtherCandidatesAndCursorWrapRetriesIt(CapturedOutput output) {
        var properties = new AttemptClosedRecoveryProperties(true, Duration.ofSeconds(1), Duration.ofSeconds(1), 2, 1);
        var job = new AttemptClosedRecoveryJob(missing, recovery, properties);
        var page = PageRequest.of(0, 2);
        when(missing.findMissing("", page)).thenReturn(List.of("bad", "good"));
        when(missing.findMissing("good", page)).thenReturn(List.of("later"));
        when(missing.findMissing("later", page)).thenReturn(List.of());
        doThrow(new IllegalStateException("private content must never be logged")).when(recovery).recover("bad");
        job.recoverMissing();
        job.recoverMissing();
        job.recoverMissing();
        job.recoverMissing();
        verify(recovery, times(2)).recover("bad");
        verify(recovery, times(2)).recover("good");
        verify(recovery).recover("later");
        verify(missing, times(2)).findMissing("", page);
        assertThat(output).contains("LLM outbox recovery failed").doesNotContain("private content must never be logged");
    }

    @Test
    void processesNoMoreThanTheConfiguredBatchBudget() {
        var properties = new AttemptClosedRecoveryProperties(true, Duration.ofSeconds(1), Duration.ofSeconds(1), 1, 2);
        var job = new AttemptClosedRecoveryJob(missing, recovery, properties);
        var page = PageRequest.of(0, 1);
        when(missing.findMissing("", page)).thenReturn(List.of("first"));
        when(missing.findMissing("first", page)).thenReturn(List.of("second"));
        job.recoverMissing();
        verify(recovery).recover("first");
        verify(recovery).recover("second");
    }

    @Test
    void discoveryFailureIsSafeAndDoesNotLoseTheCursor(CapturedOutput output) {
        var properties = new AttemptClosedRecoveryProperties(true, Duration.ofSeconds(1), Duration.ofSeconds(1), 1, 1);
        var job = new AttemptClosedRecoveryJob(missing, recovery, properties);
        var page = PageRequest.of(0, 1);
        when(missing.findMissing("", page)).thenReturn(List.of("first"));
        when(missing.findMissing("first", page)).thenThrow(new IllegalStateException("private SQL content"))
                .thenReturn(List.of("second"));
        job.recoverMissing();
        job.recoverMissing();
        job.recoverMissing();
        verify(recovery).recover("second");
        assertThat(output).contains("LLM outbox recovery scan failed").doesNotContain("private SQL content");
    }
}
