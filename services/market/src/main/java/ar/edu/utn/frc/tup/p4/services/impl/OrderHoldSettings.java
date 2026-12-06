package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.services.AiCreditOrderService;
import ar.edu.utn.frc.tup.p4.services.OrderItemProvisionService;
import ar.edu.utn.frc.tup.p4.services.PurchaseRollbackService;
import lombok.Getter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.Objects;

/**
 * Bundles collaborators for {@link OrderHoldServiceImpl} into a single component,
 * keeping the service under Checkstyle's 7-parameter cap while supporting both
 * synchronous and Kafka transports.
 */
@Component
@Getter
@SuppressWarnings("PMD.CommentSize")
public class OrderHoldSettings {

    /**
     * Effects of an unsuccessful order closure (stock release and failed notice).
     */
    private final OrderClosureEffects orderClosureEffects;

    /**
     * Atomic compensation service for active item purchases.
     */
    private final PurchaseRollbackService purchaseRollbackService;

    /**
     * Repository used to identify legacy LIFE purchases without an item snapshot.
     */
    private final CourseCatalogOfferRepository offerRepository;

    /**
     * Domain service managing AI credit orders.
     */
    private final AiCreditOrderService aiCreditOrderService;

    /**
     * Support component resolving the optional synchronous order hold client.
     */
    private final OrderHoldSyncSupport syncSupport;

    /**
     * Orchestrator for item provisioning after a hold is granted.
     */
    private final OrderItemProvisionService orderItemProvisionService;

    /**
     * Runs the provisioning hop of a sync grant off the request thread.
     */
    private final OrderProvisionTrigger orderProvisionTrigger;

    /**
     * Legacy constructor for existing tests without sync client
     * and provisioning orchestrator.
     *
     * @param closureEffects effects for unsuccessful order closure
     * @param rollbackService atomic purchase rollback service
     * @param catalogOfferRepository repository for course catalog offers
     * @param aiCreditService domain service for AI credits
     */
    public OrderHoldSettings(OrderClosureEffects closureEffects,
                             PurchaseRollbackService rollbackService,
                             CourseCatalogOfferRepository catalogOfferRepository,
                             AiCreditOrderService aiCreditService) {
        this(closureEffects, rollbackService, catalogOfferRepository, aiCreditService, null, null, null);
    }

    /**
     * Full constructor injecting all collaborators.
     *
     * @param closureEffects effects for unsuccessful order closure
     * @param rollbackService atomic purchase rollback service
     * @param catalogOfferRepository repository for course catalog offers
     * @param aiCreditService domain service for AI credits
     * @param holdSyncSupport support component for synchronous order holds
     * @param provisionService orchestrator for item provisioning
     * @param provisionTrigger runs the sync-grant provisioning hop off the request thread
     */
    @Autowired
    public OrderHoldSettings(OrderClosureEffects closureEffects,
                             PurchaseRollbackService rollbackService,
                             CourseCatalogOfferRepository catalogOfferRepository,
                             AiCreditOrderService aiCreditService,
                             OrderHoldSyncSupport holdSyncSupport,
                             OrderItemProvisionService provisionService,
                             OrderProvisionTrigger provisionTrigger) {
        this.orderClosureEffects = Objects.requireNonNull(closureEffects, "closureEffects");
        this.purchaseRollbackService = Objects.requireNonNull(rollbackService, "rollbackService");
        this.offerRepository = Objects.requireNonNull(catalogOfferRepository, "catalogOfferRepository");
        this.aiCreditOrderService = aiCreditService;
        this.syncSupport = holdSyncSupport;
        this.orderItemProvisionService = provisionService;
        this.orderProvisionTrigger = provisionTrigger;
    }
}
