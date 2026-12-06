package ar.edu.utn.frc.tup.p4.dtos.accounting;

import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Payload of {@code ITEM_CREDITED}, published by Accounting on
 * {@code accounting.events} when an item is credited (DEC-009, US-5193 T06).
 *
 * <p>It does not carry {@code correlationId}; correlation with the order
 * is done through {@code sourceReferenceId}.</p>
 *
 * @param studentId student the credited item belongs to
 * @param courseId course cohort identifier
 * @param itemInstanceId credited item instance identifier
 * @param itemName display name of the item
 * @param itemType catalog item type
 * @param sourceReferenceId order identifier matching the order
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ItemCreditedPayloadDto(
        @JsonProperty("student_id")
        String studentId,
        @JsonProperty("course_id")
        String courseId,
        @JsonProperty("item_instance_id")
        String itemInstanceId,
        @JsonProperty("item_name")
        String itemName,
        @JsonProperty("item_type")
        ItemType itemType,
        @JsonProperty("source_reference_id")
        String sourceReferenceId) {
}
