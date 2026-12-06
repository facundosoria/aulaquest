package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionStateConflictException;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidRequestException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import java.util.Map;
import java.util.Objects;

/**
 * Where the lot of an auction comes from: a base template, or a course offer
 * ({@code lot.source_offer_id}). The lot decides; the legacy root
 * {@code source_offer_id}, when it carries a value, must agree with it. Only a
 * draft may move its lot to another source (tpi-market#450).
 */
final class AuctionLotSource {

    /** Wire key of the source offer, in the lot and at the root. */
    static final String SOURCE_OFFER_ID = "source_offer_id";
    /** Wire path of the source offer of the lot. */
    static final String LOT_SOURCE_OFFER_ID = "lot." + SOURCE_OFFER_ID;

    private AuctionLotSource() {
    }

    /**
     * Reads the source offer of a lot.
     * @param lot client lot object, possibly absent
     * @return the offer the lot copies, or null for a template lot
     */
    static Long of(JsonNode lot) {
        if (lot == null || !lot.hasNonNull(SOURCE_OFFER_ID)) {
            return null;
        }
        return lot.get(SOURCE_OFFER_ID).asLong();
    }

    /**
     * Reads the source of a new auction from its lot, checking the root.
     * @param lot client lot object
     * @param root root {@code source_offer_id} sent by the client, or null
     * @return the offer the lot copies, or null for a template lot
     * @throws InvalidRequestException when the root names another offer
     */
    static Long ofNew(JsonNode lot, Long root) {
        Long source = of(lot);
        requireRootAgrees(root, source);
        return source;
    }

    /**
     * Rejects a root {@code source_offer_id} that names another offer than the
     * lot; a null or absent root says nothing and is accepted.
     * @param root root value sent by the client, or null
     * @param lotSource the offer the lot copies, or null for a template lot
     * @throws InvalidRequestException when both disagree
     */
    static void requireRootAgrees(Long root, Long lotSource) {
        if (root != null && !root.equals(lotSource)) {
            throw new InvalidRequestException(SOURCE_OFFER_ID,
                    "El origen de la subasta se indica en lot.source_offer_id y no coincide con source_offer_id.",
                    MarketErrorCode.VALIDATION_INVALID_VALUE, Map.of());
        }
    }

    /**
     * Rejects moving the lot to another source unless the auction is a draft.
     * @param status current status of the auction
     * @param current offer the lot copies today, or null
     * @param next offer the lot would copy after the edition, or null
     * @throws AuctionStateConflictException when a non-draft changes source
     */
    static void requireChangeAllowed(AuctionStatus status, Long current, Long next) {
        if (status != AuctionStatus.DRAFT && !Objects.equals(current, next)) {
            throw new AuctionStateConflictException(status, LOT_SOURCE_OFFER_ID,
                    "Solo un borrador puede cambiar el origen del lote entre una plantilla y una oferta.");
        }
    }

    /**
     * Tells whether a lot patch picks another template or another offer, so
     * the overrides of the current lot belong to a different item.
     * @param currentLot stored lot, possibly absent
     * @param lotPatch lot of the merge patch
     * @return true when the patch moves the lot to another item
     */
    static boolean changes(JsonNode currentLot, JsonNode lotPatch) {
        if (currentLot == null) {
            return false;
        }
        JsonNode template = lotPatch.get(AuctionDraftDocument.TEMPLATE_FIELD);
        JsonNode offer = lotPatch.get(SOURCE_OFFER_ID);
        // An offer lot has no template, so any template replaces it.
        JsonNode currentTemplate = currentLot.get(AuctionDraftDocument.TEMPLATE_FIELD);
        boolean otherTemplate = template != null && template.isTextual()
                && (currentTemplate == null || !template.asText().equals(currentTemplate.asText()));
        // By value: the patch brings an IntNode and the stored lot a LongNode.
        JsonNode currentOffer = currentLot.get(SOURCE_OFFER_ID);
        boolean otherOffer = offer != null && offer.isNumber()
                && (currentOffer == null || !currentOffer.isNumber() || offer.asLong() != currentOffer.asLong());
        return otherTemplate || otherOffer;
    }

    /**
     * Rebuilds the lot of an offer-sourced auction for a patch: the offer
     * plus its name and description; template, mechanics and icon come from
     * the offer again.
     * @param sourceOfferId offer the lot copies
     * @param item stored delivery values
     * @return launch-shaped lot
     */
    static ObjectNode offerLot(Long sourceOfferId, AuctionItemSnapshot item) {
        ObjectNode lot = JsonNodeFactory.instance.objectNode();
        lot.put(SOURCE_OFFER_ID, sourceOfferId);
        if (item.getItemName() != null) {
            lot.put("name", item.getItemName());
        }
        if (item.getItemDescription() != null) {
            lot.put("description", item.getItemDescription());
        }
        return lot;
    }
}
