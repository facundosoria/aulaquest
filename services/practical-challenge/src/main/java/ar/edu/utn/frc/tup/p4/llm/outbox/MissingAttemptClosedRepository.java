package ar.edu.utn.frc.tup.p4.llm.outbox;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

import java.util.List;

/** Bounded discovery of frozen attempts with no durable evaluation request. */
public interface MissingAttemptClosedRepository extends Repository<AttemptEntity, String> {
    /**
     * Walks missing requests without letting one failed attempt block later ids.
     * @param afterId exclusive cursor, empty at the beginning
     * @param page bounded batch
     * @return attempt identifiers in stable order
     */
    @Query("select a.id from AttemptEntity a where a.submissionDatetime is not null and a.id > :afterId "
            + "and a.llmAllowed = true "
            + "and not exists (select e.id from LlmOutboxEventEntity e "
            + "where e.aggregateId = a.id and e.eventType = 'ATTEMPT_CLOSED') order by a.id")
    List<String> findMissing(String afterId, Pageable page);
}
