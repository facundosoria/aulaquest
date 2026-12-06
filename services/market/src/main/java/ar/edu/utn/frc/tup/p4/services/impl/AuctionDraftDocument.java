package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.models.ItemIcon;
import ar.edu.utn.frc.tup.p4.models.enums.BoostMode;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import java.util.Iterator;
import java.util.Map;

/**
 * Launch-shaped JSON view of a prepared auction (US-8394 T02). The view lets
 * drafts reuse the direct-launch parser for validation, completeness checks
 * and JSON Merge Patch (RFC 7396) edition.
 */
public final class AuctionDraftDocument {

    /** Wire key of the embedded lot. */
    static final String LOT_FIELD = "lot";
    /** Wire key of the lot template. */
    static final String TEMPLATE_FIELD = "template_id";
    /** Wire key of the lot delivery overrides. */
    private static final String CONFIGURATION_FIELD = "configuration";
    /** Wire key of the challenge scope of a shield or a boost. */
    private static final String SCOPE_FIELD = "applicable_challenges";
    /** Wire key of the exam eligibility of a shield or a boost. */
    private static final String EXAMS_FIELD = "usable_in_exams";
    /** Node factory for the reconstructed documents. */
    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    private AuctionDraftDocument() {
    }

    /**
     * Builds the launch body that would recreate the auction's current
     * preparation; absent values are omitted.
     * @param auction prepared auction
     * @return launch-shaped JSON object
     */
    public static ObjectNode of(AuctionEntity auction) {
        ObjectNode document = NODES.objectNode();
        if (auction.getMode() != null) {
            document.put("mode", auction.getMode().name());
        }
        if (auction.getItemSnapshot() != null) {
            // An offer lot is rebuilt from the offer on each patch (#450).
            document.set(LOT_FIELD, auction.getSourceOfferId() == null
                    ? lotOf(auction.getItemSnapshot())
                    : AuctionLotSource.offerLot(auction.getSourceOfferId(), auction.getItemSnapshot()));
        }
        putIfPresent(document, "duration_minutes", auction.getDurationMinutes());
        putIfPresent(document, "final_phase_minutes", auction.getFinalPhaseMinutes());
        if (auction.getMinIncrement() != null) {
            document.put("min_increment", auction.getMinIncrement());
        }
        if (auction.getBaseAmount() != null) {
            document.put("base_amount", auction.getBaseAmount());
        }
        if (auction.isLosingBidsPay()) {
            document.put("losing_bids_pay", true);
        }
        if (auction.isAllowRebidAfterWithdrawal()) {
            document.put("allow_rebid_after_withdrawal", true);
        }
        return document;
    }

    /**
     * Applies a JSON Merge Patch to the auction's launch document. When the
     * patch selects another template or another source offer, the previous lot
     * overrides belong to a different item and are dropped before merging.
     * @param auction prepared auction
     * @param patch merge patch limited to launch fields
     * @return merged launch-shaped document
     */
    public static JsonNode applyPatch(AuctionEntity auction, JsonNode patch) {
        ObjectNode document = of(auction);
        JsonNode lotPatch = patch.get(LOT_FIELD);
        if (lotPatch != null && lotPatch.isObject() && AuctionLotSource.changes(document.get(LOT_FIELD), lotPatch)) {
            document.remove(LOT_FIELD);
        }
        return merge(document, patch);
    }

    /**
     * Merges a patch into a target as defined by the module team
     * keeps its value, {@code null} removes it and any other value replaces it,
     * recursively for objects.
     * @param target current document, may be null
     * @param patch merge patch
     * @return a new merged document; the inputs are not modified
     */
    public static JsonNode merge(JsonNode target, JsonNode patch) {
        if (patch == null || !patch.isObject()) {
            return patch;
        }
        ObjectNode result = target != null && target.isObject() ? (ObjectNode) target.deepCopy() : NODES.objectNode();
        Iterator<Map.Entry<String, JsonNode>> members = patch.properties().iterator();
        while (members.hasNext()) {
            Map.Entry<String, JsonNode> member = members.next();
            if (member.getValue().isNull()) {
                result.remove(member.getKey());
            } else {
                result.set(member.getKey(), merge(result.get(member.getKey()), member.getValue()));
            }
        }
        return result;
    }

    private static ObjectNode lotOf(AuctionItemSnapshot item) {
        ObjectNode lot = NODES.objectNode();
        if (item.getTemplateId() != null) {
            lot.put(TEMPLATE_FIELD, item.getTemplateId());
        }
        if (item.getItemName() != null) {
            lot.put("name", item.getItemName());
        }
        if (item.getItemDescription() != null) {
            lot.put("description", item.getItemDescription());
        }
        ObjectNode configuration = configurationOf(item);
        if (!configuration.isEmpty()) {
            lot.set(CONFIGURATION_FIELD, configuration);
        }
        putPickedIcon(lot, item);
        return lot;
    }

    /**
     * Keeps the icon the professor picked (DEC-046) so that re-resolving the
     * lot does not reset it. Only what differs from the derived icon is
     * written back: a derived shape keeps following the configuration.
     * @param lot lot document being built
     * @param item stored lot
     */
    private static void putPickedIcon(ObjectNode lot, AuctionItemSnapshot item) {
        if (item.getItemType() == null) {
            return;
        }
        Integer shape = item.getIconShape();
        if (shape != null && shape != ItemIcon.derivedShape(item.getItemType(), item.getCharges(),
                item.getLivesGranted(), item.getMultiplier())) {
            lot.put(ItemIconRules.FIELD_SHAPE, shape);
        }
        String variant = item.getIconVariant();
        if (variant != null && !ItemIcon.DEFAULT_VARIANT.equals(variant)) {
            lot.put(ItemIconRules.FIELD_VARIANT, variant);
        }
    }

    private static ObjectNode configurationOf(AuctionItemSnapshot item) {
        ObjectNode configuration = NODES.objectNode();
        if (item.getItemType() == ItemType.SHIELD) {
            putIfPresent(configuration, "charges", item.getCharges());
            putIfPresent(configuration, SCOPE_FIELD, item.getApplicableChallenges());
            configuration.put(EXAMS_FIELD, Boolean.TRUE.equals(item.getUsableInExams()));
        } else if (item.getItemType() == ItemType.BOOST_XP || item.getItemType() == ItemType.BOOST_COINS) {
            putBoost(configuration, item);
        } else if (item.getItemType() == ItemType.AI_CREDITS) {
            putIfPresent(configuration, "credits_quantity", item.getCreditsQuantity());
        }
        return configuration;
    }

    private static void putBoost(ObjectNode configuration, AuctionItemSnapshot item) {
        if (item.getMultiplier() != null) {
            configuration.put("multiplier", item.getMultiplier());
        }
        putIfPresent(configuration, "boost_mode", item.getBoostMode());
        putIfPresent(configuration, SCOPE_FIELD, item.getApplicableChallenges());
        if (item.getUsableInExams() != null) {
            configuration.put(EXAMS_FIELD, item.getUsableInExams());
        }
        if (item.getBoostMode() == BoostMode.TTL) {
            putIfPresent(configuration, "duration_minutes", item.getDurationMinutes());
        } else if (item.getBoostMode() == BoostMode.PER_EXAM) {
            putIfPresent(configuration, "attempts", item.getAttempts());
            putIfPresent(configuration, "consumption_rule", item.getConsumptionRule());
        }
    }

    private static void putIfPresent(ObjectNode node, String field, Integer value) {
        if (value != null) {
            node.put(field, value);
        }
    }

    private static void putIfPresent(ObjectNode node, String field, Enum<?> value) {
        if (value != null) {
            node.put(field, value.name());
        }
    }
}
