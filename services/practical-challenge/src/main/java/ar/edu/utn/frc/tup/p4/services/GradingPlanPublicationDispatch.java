package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.repositories.GradingPlanRunJpaRepository;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.UUID;

/**
 * Publishes the original plans whose criteria are all accepted.
 *
 * <p>It only acts on runs the coordinator already left {@code READY_TO_PUBLISH}: nothing is
 * calculated, accepted or reserved here. A failing run is isolated so the rest of the batch still
 * publishes, and a replay is safe because the publication and its Motor fact are idempotent.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class GradingPlanPublicationDispatch {

    /** Original global owner and its durable Motor handoff. */
    private final GradingPlanPublicationService publication;
    /** Runs already resolved by the coordinator. */
    private final GradingPlanRunJpaRepository runs;

    /**
     * Publishes one bounded batch of ready runs.
     * @param now publication instant
     * @param batch maximum runs per pass
     * @return runs published or replayed in this pass
     */
    public int dispatch(Instant now, int batch) {
        int published = 0;
        for (UUID runId : runs.findReadyToPublish(PageRequest.of(0, batch))) {
            try {
                if (publication.publish(runId).isPresent()) {
                    published++;
                }
            } catch (RuntimeException failure) {
                log.warn("GRADING_PLAN_PUBLICATION_FAILED runId={} ({})", runId, failure.getClass().getSimpleName());
            }
        }
        return published;
    }
}
