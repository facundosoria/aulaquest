package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.shared.domain.model.AttemptRewardParametersSnapshot;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParameters;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParametersProvider;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Objects;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Captures the cohort-effective Courses reward values frozen on a new attempt. */
@Component
@RequiredArgsConstructor
public class RewardSnapshotCapture {
    /** Courses parameter provider. */
    private final CourseParametersProvider parameters;
    /** Shared Jackson mapper used by the persisted snapshot representation. */
    private final ObjectMapper mapper;
    /** Retry XP penalty policy resolution. */
    private final XpPenaltyPolicyResolver penaltyPolicies;

    /** Captures the current cohort reward parameters for persistence.
     * @param courseId cohort whose effective parameters are frozen
     * @param organizationId organization that owns the cohort
     * @return serialized snapshot and its retry ceiling
     */
    public CapturedParameters capture(UUID courseId, UUID organizationId) {
        Objects.requireNonNull(courseId, "courseId");
        CourseParameters current = parameters.forCourse(courseId, organizationId);
        if (current == null) {
            throw new IllegalStateException("Courses returned no parameters for cohort " + courseId);
        }
        AttemptRewardParametersSnapshot snapshot = AttemptRewardParametersSnapshot.from(
                current, penaltyPolicies.resolve(current, courseId));
        try {
            return new CapturedParameters(mapper.writeValueAsString(snapshot), snapshot.maxRetries(), snapshot);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Attempt reward parameters could not be serialized", exception);
        }
    }

    /**
     * Facts the opening transaction needs from one cohort parameter read.
     *
     * @param serialized validated snapshot persisted with the attempt
     * @param maxRetries PAR-13 ceiling used to freeze the attempt series allowance
     * @param snapshot validated snapshot instance, or null when only the wire form is available
     */
    @SuppressWarnings("PMD.CommentSize")
    public record CapturedParameters(
            String serialized,
            int maxRetries,
            AttemptRewardParametersSnapshot snapshot) {

        /**
         * Backward-compatible constructor without the parsed snapshot instance.
         *
         * @param serializedValue validated snapshot persisted with the attempt
         * @param maxRetriesValue PAR-13 ceiling used to freeze the attempt series allowance
         */
        public CapturedParameters(String serializedValue, int maxRetriesValue) {
            this(serializedValue, maxRetriesValue, null);
        }

        /** Validates the handoff before it reaches persistence. */
        public CapturedParameters {
            if (serialized == null || serialized.isBlank()) {
                throw new IllegalArgumentException("serialized snapshot is required");
            }
            if (maxRetries <= 0) {
                throw new IllegalArgumentException("maxRetries must be positive, came " + maxRetries);
            }
        }
    }
}
