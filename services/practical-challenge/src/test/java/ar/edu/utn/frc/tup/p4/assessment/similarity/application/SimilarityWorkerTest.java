package ar.edu.utn.frc.tup.p4.assessment.similarity.application;

import org.junit.jupiter.api.Test;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The scheduled entry point never lets a failure stop the schedule. */
class SimilarityWorkerTest {

    private final SimilarityJobService service = mock(SimilarityJobService.class);
    private final SimilarityWorker worker = new SimilarityWorker(service);

    @Test
    void runsOnePassOverTheQueue() {
        worker.runQueued();

        verify(service).runOnce();
    }

    @Test
    void aFailingPassIsSwallowedSoTheNextOneRuns() {
        when(service.runOnce()).thenThrow(new IllegalStateException("boom"));

        worker.runQueued();

        verify(service).runOnce();
    }
}
