package ar.edu.utn.frc.tup.p4.llm.score;

import com.fasterxml.jackson.databind.JsonNode;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.experimental.Accessors;

import java.time.Instant;
import java.util.UUID;

/** Internal event data after envelope validation; never an owned HTTP DTO. */
@Getter
@RequiredArgsConstructor
@Accessors(fluent = true)
final class LlmParsedScoreEvent {
    /** Owned result event type. */
    private final String type;
    /** Event idempotency identity. */
    private final UUID eventId;
    /** Producer event time. */
    private final Instant timestamp;
    /** Attempt aggregate identity. */
    private final UUID attemptId;
    /** Cohort asserted by T07. */
    private final UUID courseCohortId;
    /** Learner asserted by T07. */
    private final UUID learnerId;
    /** External payload awaiting type-specific validation. */
    private final JsonNode payload;
    /** Envelope or header organization; null on events without it. */
    private final UUID organizationId;
}
