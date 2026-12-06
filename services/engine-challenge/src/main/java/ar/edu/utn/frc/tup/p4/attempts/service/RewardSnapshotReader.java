package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.shared.domain.model.AttemptRewardParametersSnapshot;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Reads the frozen reward parameters stored with an attempt. */
@Component
@RequiredArgsConstructor
public class RewardSnapshotReader {
    /** Jackson mapper for the frozen snapshot representation. */
    private final ObjectMapper mapper;

    /** Decodes a stored reward snapshot. Missing, blank, malformed and old-shape
     * snapshots are rejected: the engine never substitutes current or fixed values
     * for data that was not frozen with the attempt.
     * @param serialized persisted snapshot JSON
     * @return decoded snapshot
     */
    public AttemptRewardParametersSnapshot decode(String serialized) {
        if (serialized == null || serialized.isBlank()) {
            throw invalid(null);
        }
        try {
            AttemptRewardParametersSnapshot decoded = mapper.readerFor(AttemptRewardParametersSnapshot.class)
                    // @JsonProperty(required = true) enforces required fields;
                    // the penalty fields are absent from older snapshots.
                    .with(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
                    .without(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
                    .readValue(serialized);
            if (decoded == null) {
                throw invalid(null);
            }
            return decoded;
        } catch (JsonProcessingException | IllegalArgumentException exception) {
            throw invalid(exception);
        }
    }

    private static IllegalStateException invalid(Throwable cause) {
        return new IllegalStateException("Attempt reward parameters are invalid", cause);
    }
}
