package ar.edu.utn.frc.tup.p4.dtos.accounting;

import ar.edu.utn.frc.tup.p4.models.enums.LifeMovementType;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Payload of {@code LIFE_CREDITED}, published by Accounting on
 * {@code accounting.events} (US-7697 T08).
 *
 * <p>Per contratos-kafka v8, wire representation uses explicit
 * {@link JsonProperty} in {@code snake_case} on every multi-word field.
 * Kafka reads are snake-only.</p>
 *
 * @param studentId student identifier
 * @param courseId course cohort identifier
 * @param livesAwarded actual lives credited, truncated to PAR-12 max
 * @param currentLives current life balance in Accounting after credit
 * @param movementType type of life movement
 * @param sourceReferenceId correlation id matching the orderRef UUID
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record LifeCreditedPayloadDto(
        @JsonProperty("student_id") String studentId,
        @JsonProperty("course_id") String courseId,
        @JsonProperty("lives_awarded") Integer livesAwarded,
        @JsonProperty("current_lives") Integer currentLives,
        @JsonProperty("movement_type") LifeMovementType movementType,
        @JsonProperty("source_reference_id") String sourceReferenceId) {
}
