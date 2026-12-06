package ar.edu.utn.frc.tup.p4.assessment.similarity.application;

import lombok.extern.slf4j.Slf4j;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Runs the similarity jobs that are due, a few at a time, outside any request. */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "app.assessment.similarity", name = "enabled", havingValue = "true",
        matchIfMissing = true)
@SuppressWarnings("PMD.CommentSize")
public class SimilarityWorker {

    /** Registers and compares the jobs. */
    private final SimilarityJobService service;

    /**
     * Creates the worker.
     * @param similarityJobService the service that runs the jobs
     */
    public SimilarityWorker(SimilarityJobService similarityJobService) {
        this.service = similarityJobService;
    }

    /** Runs one pass over the queue. A failure never stops the schedule. */
    @Scheduled(initialDelayString = "${app.assessment.similarity.initial-delay:PT30S}",
            fixedDelayString = "${app.assessment.similarity.interval:PT15S}")
    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    public void runQueued() {
        try {
            service.runOnce();
        } catch (RuntimeException failure) {
            log.error("Similarity pass failed: {}", failure.getClass().getSimpleName());
        }
    }
}
