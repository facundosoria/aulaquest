package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.ChestOrderDrawEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.clients.OrderEventPublisher;
import ar.edu.utn.frc.tup.p4.configs.MessagingProperties;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.dtos.events.ItemConfirmedPayloadDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import org.springframework.stereotype.Component;

/**
 * Dispatches the item step of the purchase saga (US-5193 T05, US-7697 T01).
 *
 * <p>Publishes {@code ITEM_CONFIRMED} to {@code market.events} through the
 * outbox, carrying Accounting's canonical fields plus the offer mechanics
 * (DEC-020). Accounting answers with {@code ITEM_CREDITED}, which moves the
 * order to {@code ITEM_PROVISIONED} and requests the hold confirmation.</p>
 */
@Component
public class ItemProvisionDispatcher {

    /**
     * Event type for item confirmed publications.
     */
    public static final String ITEM_CONFIRMED_EVENT_TYPE = "ITEM_CONFIRMED";

    /**
     * Accounting placeholder template identifier prefix.
     */
    private static final String PLACEHOLDER_PREFIX = "ITEM-PLACEHOLDER-";

    /**
     * Order event publisher port (outbox-backed).
     */
    private final OrderEventPublisher orderEventPublisher;

    /**
     * Messaging configuration holding topics and default producer.
     */
    private final MessagingProperties messagingProperties;

    /**
     * Adds the order's icon copy while its property is on (US-13382 T04).
     */
    private final ItemConfirmedIconPolicy iconPolicy;

    /**
     * Constructs the dispatcher with its dependencies.
     *
     * @param publisher publisher for outbox events
     * @param properties messaging properties configuration
     * @param policy gate for the icon in {@code ITEM_CONFIRMED}
     */
    public ItemProvisionDispatcher(OrderEventPublisher publisher, MessagingProperties properties,
            ItemConfirmedIconPolicy policy) {
        this.orderEventPublisher = publisher;
        this.messagingProperties = properties;
        this.iconPolicy = policy;
    }

    /**
     * Dispatches the item step for an order and its offer.
     *
     * @param order the order transitioning to provision requested
     * @param offer the purchased catalog offer
     * @throws IllegalStateException if the item is not a shield or a boost, or
     *     the order and the offer belong to different organizations
     */
    public void dispatch(OrderEntity order, CourseCatalogOfferEntity offer) {
        OrderOfferGuard.requireSameOrganization(order, offer);
        publishItemConfirmed(order, offer);
    }

    /**
     * Publishes {@code ITEM_CONFIRMED} to {@code market.events}, with the
     * mechanics the teacher configured on the offer (DEC-020). A shield
     * sends its charges and scope. A boost sends its multiplier, duration
     * and consumption rule; its {@code maxCharges} is the number of
     * attempts in {@code PER_EXAM} mode and {@code null} in {@code TTL}
     * mode, which Accounting does not support yet (G12-HU88). Mercado never
     * invents a default value. Any other type (a life confirms its hold
     * directly) has no mechanics here and fails fast. The icon is the
     * order's copy, never the offer's current one. The builder is a
     * local {@code var} so no signature names the Lombok-generated type,
     * which the Javadoc tool cannot resolve.
     *
     * @param order the order being provisioned
     * @param offer the purchased offer
     * @throws IllegalStateException if the item is not a shield or a boost
     */
    private void publishItemConfirmed(OrderEntity order, CourseCatalogOfferEntity offer) {
        ItemConfirmedPayloadDto identity = identity(order, resolveCatalogItemId(offer), offer.getCustomName(),
                offer.getItemType());
        publish(order, iconPolicy.withIcon(
                ItemConfirmedMechanics.withMechanics(identity, AuctionItemSnapshot.fromOffer(offer)),
                order.getIconShape(), order.getIconVariant()));
    }

    /**
     * Dispatches the item step of a chest order of equipment (US-12004 T04,
     * DEC-025): {@code ITEM_CONFIRMED} with the stored copy of the drawn
     * prize, its template id as {@code catalogItemId} (as an auction lot)
     * and the copy's icon. No offer is read.
     *
     * @param order the chest order transitioning to provision requested
     * @param draw its stored draw
     * @throws IllegalStateException if the prize is not a shield or a boost
     */
    public void dispatchChestPrize(OrderEntity order, ChestOrderDrawEntity draw) {
        AuctionItemSnapshot copy = draw.getItemSnapshot();
        ItemConfirmedPayloadDto identity = identity(order, copy.getTemplateId(), copy.getItemName(),
                copy.getItemType());
        publish(order, iconPolicy.withIcon(ItemConfirmedMechanics.withMechanics(identity, copy),
                copy.getIconShape(), copy.getIconVariant()));
    }

    /**
     * Identity fields of an {@code ITEM_CONFIRMED}.
     *
     * @param order the order being provisioned
     * @param catalogItemId wire identifier of the item
     * @param itemName name of the item
     * @param itemType type of the item
     * @return the payload without mechanics nor icon
     */
    private static ItemConfirmedPayloadDto identity(OrderEntity order, String catalogItemId, String itemName,
                                                    ItemType itemType) {
        return ItemConfirmedPayloadDto.builder()
                .studentId(order.getStudentId())
                .courseId(order.getCourseId())
                .orderId(order.bankOrderId())
                .catalogItemId(catalogItemId)
                .itemName(itemName)
                .itemType(itemType)
                .effect(ItemConfirmedPayloadDto.effectCodeFor(itemType))
                .aggregateOrderId(order.getId())
                .build();
    }

    /**
     * Publishes the payload to {@code market.events} through the outbox.
     *
     * @param order the order being provisioned, which carries the organization
     * @param payload the complete payload
     */
    private void publish(OrderEntity order, ItemConfirmedPayloadDto payload) {
        EventEnvelope<ItemConfirmedPayloadDto> envelope =
                EventEnvelope.of(ITEM_CONFIRMED_EVENT_TYPE, messagingProperties.getProducer(), payload);
        orderEventPublisher.publishForOrder(messagingProperties.getTopics().getMarketEvents(),
                order.getOrganizationId(), envelope);
    }

    /**
     * Resolves the wire {@code catalogItemId} string for Accounting.
     *
     * @param offer the catalog offer
     * @return catalog item identifier string
     */
    private String resolveCatalogItemId(CourseCatalogOfferEntity offer) {
        if (offer.getTemplateId() != null && offer.getTemplateId().startsWith(PLACEHOLDER_PREFIX)) {
            return offer.getTemplateId();
        }
        if (offer.getId() != null) {
            return String.valueOf(offer.getId());
        }
        return offer.getTemplateId();
    }
}
