package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.configs.AiCreditsProperties;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionOfferTypeNotAllowedException;
import ar.edu.utn.frc.tup.p4.exceptions.CatalogValidationException;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Gate policy for AI credits (ai-credits-market T1).
 * When {@code market.ai-credits.enabled} is false, creating or updating an offer
 * of type {@code AI_CREDITS} is rejected.
 * When {@code market.ai-credits.auctions.enabled} is false, auctions with
 * {@code AI_CREDITS} are rejected.
 * When {@code market.ai-credits.chests.enabled} is false, chest prizes with
 * {@code AI_CREDITS} are rejected and a chest order that draws one is rejected
 * before reserving in LLM.
 */
@Component
@RequiredArgsConstructor
public class AiCreditsPolicy {

    /**
     * Field name for catalog offer item type validations.
     */
    public static final String ITEM_TYPE_FIELD = "item_type";

    /**
     * Error message when AI credits are disabled in catalog offers.
     */
    public static final String MSG_AI_CREDITS_UNAVAILABLE = "Los créditos de IA todavía no están disponibles.";

    /**
     * Error message when AI credits are disabled in auctions.
     */
    public static final String MSG_AI_CREDITS_AUCTION_UNAVAILABLE = "Los créditos de IA todavía no pueden subastarse.";

    /**
     * Error message when AI credits are disabled as chest prizes.
     */
    public static final String MSG_AI_CREDITS_CHEST_UNAVAILABLE =
            "Los créditos de IA todavía no pueden ser premio de un cofre.";

    /**
     * AI credits configuration properties.
     */
    private final AiCreditsProperties properties;


    /**
     * Tells whether AI credits offers can be published or updated.
     *
     * @return true if enabled
     */
    public boolean isEnabled() {
        return properties.isEnabled();
    }

    /**
     * Tells whether AI credits can be auctioned.
     *
     * @return true if both master and auctions flags are enabled
     */
    public boolean isAuctionsEnabled() {
        return properties.isEnabled() && properties.isAuctionsEnabled();
    }

    /**
     * Tells whether AI credits can be chest prizes.
     *
     * @return true if both master and chests flags are enabled
     */
    public boolean isChestsEnabled() {
        return properties.isEnabled() && properties.isChestsEnabled();
    }

    /**
     * Rejects publishing or reactivating an AI credits offer while the flag is off.
     *
     * @param itemType offer item type
     * @throws CatalogValidationException
     *         if itemType is AI_CREDITS and feature is disabled
     */
    public void requireOfferPublishable(ItemType itemType) {
        if (itemType == ItemType.AI_CREDITS && !properties.isEnabled()) {
            throw new CatalogValidationException(ITEM_TYPE_FIELD, MSG_AI_CREDITS_UNAVAILABLE);
        }
    }

    /**
     * Rejects an auction lot when it is an AI credits item and auctions are disabled.
     *
     * @param itemType lot item type
     * @param templateId template identifier for error message
     * @throws AuctionOfferTypeNotAllowedException
     *         if itemType is AI_CREDITS and feature is disabled
     */
    public void requireAuctionable(ItemType itemType, String templateId) {
        if (itemType == ItemType.AI_CREDITS && !isAuctionsEnabled()) {
            throw new AuctionOfferTypeNotAllowedException(
                    String.format("La plantilla %s es de créditos de IA y no puede subastarse.", templateId));
        }
    }

    /**
     * Rejects an auction lot when it is an AI credits item and auctions are disabled.
     *
     * @param itemType lot item type
     * @throws AuctionOfferTypeNotAllowedException
     *         if itemType is AI_CREDITS and feature is disabled
     */
    public void requireAuctionable(ItemType itemType) {
        if (itemType == ItemType.AI_CREDITS && !isAuctionsEnabled()) {
            throw new AuctionOfferTypeNotAllowedException(MSG_AI_CREDITS_AUCTION_UNAVAILABLE);
        }
    }
}
