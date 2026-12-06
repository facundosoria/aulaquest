package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.repositories.AiCreditOrderRepository;
import ar.edu.utn.frc.tup.p4.services.AiCreditOrderService;
import ar.edu.utn.frc.tup.p4.services.impl.ChestOrderPrizes;
import ar.edu.utn.frc.tup.p4.services.impl.LifePurchaseMetrics;
import ar.edu.utn.frc.tup.p4.services.PurchaseNoticeService;
import ar.edu.utn.frc.tup.p4.services.impl.OrderHoldSyncSupport;
import lombok.Getter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Bundles the externalized topic configuration, life purchase metrics and
 * purchase notice service into a single component (US-138 T07 Slice S4,
 * US-1051 T02), keeping {@code OrderConfirmationServiceImpl}'s constructor
 * under Checkstyle's 7-parameter cap.
 */
@Component
@Getter
public class OrderConfirmationPublishSettings {

    /**
     * Shared messaging topic configuration.
     */
    private final MessagingProperties messagingProperties;

    /**
     * Metrics recording skipped life purchase publishes.
     */
    private final LifePurchaseMetrics lifePurchaseMetrics;

    /**
     * Service writing the purchase notice.
     */
    private final PurchaseNoticeService purchaseNoticeService;

    /**
     * Stored draw of a chest order, when the order purchased a chest.
     */
    private final ChestOrderPrizes chestOrderPrizes;

    /**
     * Domain service managing AI credit orders (ai-credits-market T4).
     */
    private final AiCreditOrderService aiCreditOrderService;

    /**
     * Repository managing AI credit orders (ai-credits-market T4).
     */
    private final AiCreditOrderRepository aiCreditOrderRepository;

    /**
     * Support component resolving the optional synchronous order hold client.
     */
    private final OrderHoldSyncSupport syncSupport;

    /**
     * Legacy constructor for existing tests and callers without AI credits.
     *
     * @param properties the shared messaging topic configuration
     * @param metrics metrics recording skipped life purchase publishes
     * @param noticeService service writing the purchase notice
     * @param prizes stored draw of a chest order
     */
    public OrderConfirmationPublishSettings(MessagingProperties properties, LifePurchaseMetrics metrics,
            PurchaseNoticeService noticeService, ChestOrderPrizes prizes) {
        this(properties, metrics, noticeService, prizes, null, null, null);
    }

    /**
     * Constructor without sync client support.
     *
     * @param properties the shared messaging topic configuration
     * @param metrics metrics recording skipped life purchase publishes
     * @param noticeService service writing the purchase notice
     * @param prizes stored draw of a chest order
     * @param aiCreditService domain service managing AI credit orders
     * @param aiCreditRepository repository for AI credit orders
     */
    public OrderConfirmationPublishSettings(MessagingProperties properties, LifePurchaseMetrics metrics,
            PurchaseNoticeService noticeService, ChestOrderPrizes prizes,
            AiCreditOrderService aiCreditService, AiCreditOrderRepository aiCreditRepository) {
        this(properties, metrics, noticeService, prizes, aiCreditService, aiCreditRepository, null);
    }

    /**
     * Builds the complete settings bundle from its collaborators.
     *
     * @param properties the shared messaging topic configuration
     * @param metrics metrics recording skipped life purchase publishes
     * @param noticeService service writing the purchase notice
     * @param prizes stored draw of a chest order
     * @param aiCreditService domain service managing AI credit orders
     * @param aiCreditRepository repository for AI credit orders
     * @param holdSyncSupport support component for synchronous order holds
     */
    @Autowired
    public OrderConfirmationPublishSettings(MessagingProperties properties, LifePurchaseMetrics metrics,
            PurchaseNoticeService noticeService, ChestOrderPrizes prizes,
            AiCreditOrderService aiCreditService,
            AiCreditOrderRepository aiCreditRepository,
            OrderHoldSyncSupport holdSyncSupport) {
        this.messagingProperties = properties;
        this.lifePurchaseMetrics = metrics;
        this.purchaseNoticeService = noticeService;
        this.chestOrderPrizes = prizes;
        this.aiCreditOrderService = aiCreditService;
        this.aiCreditOrderRepository = aiCreditRepository;
        this.syncSupport = holdSyncSupport;
    }
}
