package ar.edu.utn.frc.tup.p4.dtos.events;

import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import com.fasterxml.jackson.annotation.JsonFormat;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import java.time.Instant;

/**
 * Domain payload shared by {@code CATALOG_OFFER_PUBLISHED} and
 * {@code CATALOG_OFFER_REACTIVATED} (US-1052 T02, DEC-018). Addressed to the
 * course, not to a list of students: Notificaciones resolves the recipients
 * from {@code courseId}. It never carries stock.
 *
 * @param offerId identifier of the catalog offer, as a string on the wire
 * @param courseId course cohort the offer belongs to
 * @param templateId base template of the item
 * @param offerName offer name shown to students ({@code customName})
 * @param itemType item type of the offer
 * @param price price in coins ({@code coinPrice})
 * @param publishedAt instant the offer became available: its creation
 *                    or reactivation
 */
@JsonPropertyOrder({"offer_id", "course_id", "template_id", "offer_name", "item_type", "price", "published_at"})
public record CatalogOfferNoticePayloadDto(
        @JsonProperty("offer_id")
        String offerId,
        @JsonProperty("course_id")
        String courseId,
        @JsonProperty("template_id")
        String templateId,
        @JsonProperty("offer_name")
        String offerName,
        @JsonProperty("item_type")
        ItemType itemType,
        Integer price,
        @JsonProperty("published_at")
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant publishedAt
) {
}
