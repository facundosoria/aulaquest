package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.manage.CatalogOfferPublishDto;
import ar.edu.utn.frc.tup.p4.dtos.manage.CatalogOfferUpdateDto;
import ar.edu.utn.frc.tup.p4.entities.BaseTemplateEntity;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.exceptions.CatalogValidationException;
import ar.edu.utn.frc.tup.p4.exceptions.OfferStockConflictException;
import ar.edu.utn.frc.tup.p4.exceptions.OfferUpdateNotAllowedException;
import ar.edu.utn.frc.tup.p4.exceptions.LegacyOfferReadOnlyException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.MarketException;
import ar.edu.utn.frc.tup.p4.models.ItemIcon;
import ar.edu.utn.frc.tup.p4.models.RobotSkins;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderCancellationReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.BaseTemplateRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/** Validates catalog rules inside the caller's locked offer transaction. */
@SuppressWarnings("PMD.GodClass")
@Component
@RequiredArgsConstructor
public class CatalogOfferRules {

    /** Orders that may still confirm and consume one stock unit. */
    private static final Set<OrderStatus> IN_FLIGHT_STATUSES = Set.copyOf(EnumSet.of(
            OrderStatus.CREATED, OrderStatus.HOLD_REQUESTED, OrderStatus.HOLD_GRANTED,
            OrderStatus.ITEM_PROVISION_REQUESTED, OrderStatus.ITEM_PROVISIONED));

    /** Message: a skin offer is never paused. */
    private static final String SKIN_ALWAYS_ACTIVE = "A robot skin offer cannot be paused or unpublished.";

    /** Message: a skin offer never expires. */
    private static final String SKIN_NO_EXPIRY = "A robot skin offer does not expire and has no publication duration of its own.";

    /** Params key of the offer identifier. */
    private static final String OFFER_ID = "offerId";

    /** Active base templates accepted at publication time. */
    private final BaseTemplateRepository templateRepository;

    /** Purchase history needed to guard stock-mode transitions. */
    private final OrderRepository orderRepository;


    /**
     * Rejects edits to historical deleted offers without changing their stored flags.
     *
     * @param entity locked offer being edited
     */
    public void requireMutable(CourseCatalogOfferEntity entity) {
        if (Boolean.TRUE.equals(entity.getDeleted())) {
            throw new LegacyOfferReadOnlyException(entity.getId());
        }
    }

    /**
     * Resolves the requested stock change, enforcing the {@code unitsSold} floor (D5),
     * and recomputes {@code availableStock} on success.
     *
     * @param entity offer being edited
     * @param request edit request
     */
    public void applyStockChange(CourseCatalogOfferEntity entity, CatalogOfferUpdateDto request) {
        if (Boolean.TRUE.equals(request.getUnlimitedStock())) {
            entity.setTotalStock(null);
            entity.setAvailableStock(null);
            return;
        }

        Integer newTotalStock = request.getTotalStock();
        if (newTotalStock == null) {
            return;
        }

        int unitsSold = entity.getUnitsSold() != null ? entity.getUnitsSold() : 0;
        if (entity.getTotalStock() != null && entity.getAvailableStock() == null) {
            throw new OfferStockConflictException("Finite stock requires an available stock counter; reconcile before editing.",
                    MarketErrorCode.MARKET_STOCK_RECONCILE_REQUIRED, MarketException.params(OFFER_ID, entity.getId()));
        }
        if (entity.getTotalStock() == null && orderRepository.countByOfferIdAndStatusIn(
                entity.getId(), IN_FLIGHT_STATUSES) > 0) {
            throw new OfferStockConflictException("Settle in-flight purchases before switching to finite stock.",
                    MarketErrorCode.MARKET_STOCK_PURCHASES_IN_FLIGHT, MarketException.params(OFFER_ID, entity.getId()));
        }
        long reserved = entity.getTotalStock() == null
                ? orderRepository.countByOfferIdAndStatusAndCancellationReason(
                        entity.getId(), OrderStatus.CANCELLED, OrderCancellationReason.HOLD_NOT_SETTLED)
                : entity.getTotalStock().longValue() - entity.getAvailableStock() - unitsSold;
        if (reserved < 0) {
            throw new OfferStockConflictException("Stock counters are inconsistent; reconcile confirmed sales before editing.",
                    MarketErrorCode.MARKET_STOCK_RECONCILE_REQUIRED, MarketException.params(OFFER_ID, entity.getId()));
        }
        if (newTotalStock < unitsSold + reserved) {
            throw new OfferUpdateNotAllowedException(HttpStatus.BAD_REQUEST, MarketErrorCode.MARKET_STOCK_BELOW_COMMITTED,
                    MarketException.params("unitsSold", unitsSold, "reservedUnits", reserved), "totalStock",
                    "Stock must cover sold units (" + unitsSold + ") and reserved units (" + reserved + ").");
        }

        entity.setTotalStock(newTotalStock);
        entity.setAvailableStock((int) (newTotalStock - unitsSold - reserved));
    }

    /**
     * Rejects a stock edit that would let an AI credits offer sell packages its
     * LLM capacity pool cannot back. Only offers already linked to a pool are
     * checked, and only edits that grow the sellable units: switching to
     * unlimited stock, or raising available stock above the packages the pool
     * still has free. Shrinking stock is always allowed.
     *
     * @param entity offer after {@link #applyStockChange}
     * @param previousTotalStock total stock before the edit ({@code null} = unlimited)
     * @param previousAvailableStock available stock before the edit
     * @param poolPackages packages available in the pool, or {@code null} when unknown
     * @throws OfferStockConflictException when the new stock is not backed by the pool
     */
    public void requireAiCreditsStockBacked(CourseCatalogOfferEntity entity, Integer previousTotalStock,
            Integer previousAvailableStock, Integer poolPackages) {
        if (entity.getItemType() != ItemType.AI_CREDITS || entity.getCapacityPoolId() == null) {
            return;
        }
        if (entity.getTotalStock() == null) {
            if (previousTotalStock != null) {
                throw unbacked(entity, poolPackages,
                        "AI credits offers are backed by a finite capacity pool and cannot have unlimited stock.");
            }
            return;
        }
        int newAvailable = entity.getAvailableStock();
        boolean grew = previousAvailableStock == null || newAvailable > previousAvailableStock;
        if (grew && (poolPackages == null || newAvailable > poolPackages)) {
            String poolDesc = poolPackages != null ? poolPackages.toString() : "unknown";
            throw unbacked(entity, poolPackages, "Available stock (" + newAvailable
                    + ") exceeds the packages free in the LLM capacity pool (" + poolDesc + ").");
        }
    }

    private static OfferStockConflictException unbacked(CourseCatalogOfferEntity entity, Integer poolPackages,
            String message) {
        return new OfferStockConflictException(message, MarketErrorCode.MARKET_STOCK_UNBACKED,
                MarketException.params(OFFER_ID, entity.getId(), "packagesAvailable", poolPackages));
    }

    /**
     * Validates the template identity and category before persisting an offer.
     *
     * @param request publication input
     */
    public void validateTemplate(CatalogOfferPublishDto request) {
        BaseTemplateEntity template = templateRepository.findByTemplateIdAndActiveTrueAndDeletedFalse(request.getTemplateId())
                .orElseThrow(() -> new CatalogValidationException("templateId", "Select an existing active base template.",
                        MarketErrorCode.MARKET_TEMPLATE_NOT_FOUND, MarketException.params("templateId", request.getTemplateId())));
        if (template.getItemType() != request.getItemType()) {
            throw new CatalogValidationException("itemType", "The item type must match the selected base template.",
                    MarketErrorCode.MARKET_TEMPLATE_TYPE_MISMATCH,
                    MarketException.params("expected", String.valueOf(template.getItemType()),
                            "actual", String.valueOf(request.getItemType())));
        }
    }

    /**
     * Validates the icon fields of a publish or edit request (DEC-046);
     * absent fields are not checked.
     *
     * @param itemType requested type on publish, stored type on edit
     * @param shape requested shape, null when absent
     * @param variant requested variant id or {@code #rrggbb} tint, or null
     */
    public void validateIcon(ItemType itemType, Integer shape, String variant) {
        ItemIconRules.violations(ItemIcon.maxShape(itemType), shape, variant, true).stream().findFirst().ifPresent(error -> {
            throw new CatalogValidationException(error.getField(), error.getMessage(), error.getCode(),
                    error.getParams());
        });
    }

    /**
     * Validates the fixed terms of a robot skin offer on publication: the template
     * price, unlimited stock, not paused and no own expiry. Does nothing for the
     * other types.
     *
     * @param request publication request
     */
    public void requireFixedSkinTerms(CatalogOfferPublishDto request) {
        if (request.getItemType() != ItemType.ROBOT_SKIN) {
            return;
        }
        requireSkinPrice(request.getTemplateId(), request.getCoinPrice());
        requireSkinTerm(request.getTotalStock() == null, "totalStock", "A robot skin offer has unlimited stock.");
        requireSkinTerm(!Boolean.FALSE.equals(request.getActive()), "active", SKIN_ALWAYS_ACTIVE);
        requireSkinTerm(request.getPublicationDurationMinutes() == null, "publicationDurationMinutes",
                SKIN_NO_EXPIRY);
        requireSkinTerm(isAbsent(request.getPublicationTtlMinutes()) && isAbsent(request.getPublicationExpiresAt()),
                "publicationExpiresAt", SKIN_NO_EXPIRY);
    }

    /**
     * Validates that an edit of a skin offer keeps its fixed terms: the
     * template price, no pause or expiry, no finite stock. Name, description
     * and icon stay editable. Does nothing for the other types.
     *
     * @param entity locked offer being edited
     * @param request edit request
     */
    public void requireFixedSkinTerms(CourseCatalogOfferEntity entity, CatalogOfferUpdateDto request) {
        if (entity.getItemType() != ItemType.ROBOT_SKIN) {
            return;
        }
        if (request.getCoinPrice() != null) {
            requireSkinPrice(entity.getTemplateId(), request.getCoinPrice());
        }
        requireSkinTerm(request.getTotalStock() == null, "totalStock", "A robot skin offer has unlimited stock.");
        requireSkinTerm(!Boolean.FALSE.equals(request.getActive()), "active", SKIN_ALWAYS_ACTIVE);
        requireSkinTerm(request.getPublicationDurationMinutes() == null
                || request.getPublicationDurationMinutes() == 0, "publicationDurationMinutes", SKIN_NO_EXPIRY);
        requireSkinTerm(isAbsent(request.getPublicationTtlMinutes()) && isAbsent(request.getPublicationExpiresAt()),
                "publicationExpiresAt", SKIN_NO_EXPIRY);
    }

    private void requireSkinPrice(String templateId, Integer coinPrice) {
        int expected = templateRepository.findByTemplateIdIn(List.of(templateId)).stream()
                .findFirst().map(BaseTemplateEntity::getDefaultCoinPrice)
                .orElseGet(() -> RobotSkins.ofTemplate(templateId).map(RobotSkins.Skin::defaultPrice).orElse(0));
        if (coinPrice == null || coinPrice != expected) {
            throw new CatalogValidationException("coinPrice",
                    "The price of a robot skin is fixed at " + expected + " coins.", MarketErrorCode.VALIDATION_INVALID_VALUE,
                    MarketException.params("expected", expected));
        }
    }

    private static void requireSkinTerm(boolean holds, String field, String message) {
        if (!holds) {
            throw new CatalogValidationException(field, message);
        }
    }

    private static boolean isAbsent(JsonNode node) {
        return node == null || node.isNull();
    }

}
