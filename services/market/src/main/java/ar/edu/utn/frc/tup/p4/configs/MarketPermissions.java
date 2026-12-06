package ar.edu.utn.frc.tup.p4.configs;

import java.util.List;

/**
 * The permission codes Mercado asks Users for ({@code segment.entity.action},
 * all {@code market.*}), as constants so a typo in an annotation does not
 * compile. They are the ones declared for {@code market-service} in the
 * platform registry; a new route needs one of them or a new code agreed with
 * Identity first (docs/identity-questions.md).
 */
public final class MarketPermissions {

    /**
     * View the active offers of a cohort in the store.
     */
    public static final String STORE_READ = "market.store.read";

    /**
     * View the detail of an offer.
     */
    public static final String OFFER_READ = "market.offer.read";

    /**
     * View the offers and the summary used to manage a course.
     */
    public static final String CATALOG_MANAGEMENT_READ = "market.catalog-management.read";

    /**
     * Create, edit and change the status of the offers of a course.
     */
    public static final String OFFER_WRITE = "market.offer.write";

    /**
     * Use the shared base templates to configure offers.
     */
    public static final String TEMPLATE_READ = "market.template.read";

    /**
     * Create a purchase order in a course.
     */
    public static final String ORDER_PURCHASE = "market.order.purchase";

    /**
     * View the orders of the caller.
     */
    public static final String ORDER_READ = "market.order.read";

    /**
     * Cancel an order of the caller.
     */
    public static final String ORDER_CANCEL = "market.order.cancel";

    /**
     * Follow the status of an order through its stream.
     */
    public static final String ORDER_STREAM = "market.order.stream";

    /**
     * View the auctions of a course.
     */
    public static final String AUCTION_READ = "market.auction.read";

    /**
     * Create, edit, schedule and cancel the auctions of a course.
     */
    public static final String AUCTION_WRITE = "market.auction.write";

    /**
     * Bid in an auction of a course.
     */
    public static final String AUCTION_BID = "market.auction.bid";

    /**
     * View the drafts, the scheduled auctions and the detail of any auction of a
     * course, as staff.
     */
    public static final String AUCTION_MANAGEMENT_READ = "market.auction-management.read";

    /**
     * Retry or cancel the failed settlement of an auction of the organization, as an
     * administrator.
     */
    public static final String AUCTION_SETTLEMENT_WRITE = "market.auction-settlement.write";

    /**
     * View the chests of a course.
     */
    public static final String CHEST_READ = "market.chest.read";

    /**
     * Create, edit, publish, deactivate and discard the chests of a course.
     */
    public static final String CHEST_WRITE = "market.chest.write";

    /**
     * View the collective goals of a course.
     */
    public static final String GOAL_READ = "market.goal.read";

    /**
     * View the contributors of a collective goal.
     */
    public static final String GOAL_CONTRIBUTORS_READ = "market.goal-contributors.read";

    /**
     * Create, edit, publish, cancel and discard a collective goal.
     */
    public static final String GOAL_WRITE = "market.goal.write";

    /**
     * Contribute to a collective goal.
     */
    public static final String GOAL_CONTRIBUTE = "market.goal.contribute";

    /**
     * View the sales summary of a cohort.
     */
    public static final String SALES_READ = "market.sales.read";

    /** View sales aggregated across the caller's organization, for ADMIN and GESTOR. */
    public static final String PLATFORM_SALES_READ = "market.platform-sales.read";

    /**
     * Every code above, in declaration order.
     */
    public static final List<String> ALL = List.of(STORE_READ, OFFER_READ,
            CATALOG_MANAGEMENT_READ, OFFER_WRITE, TEMPLATE_READ, ORDER_PURCHASE, ORDER_READ,
            ORDER_CANCEL, ORDER_STREAM, AUCTION_READ, AUCTION_WRITE, GOAL_READ, GOAL_CONTRIBUTORS_READ, GOAL_WRITE,
            GOAL_CONTRIBUTE, SALES_READ, PLATFORM_SALES_READ, AUCTION_BID, AUCTION_MANAGEMENT_READ, CHEST_READ, CHEST_WRITE,
            AUCTION_SETTLEMENT_WRITE);

    /**
     * Utility class, not instantiable.
     */
    private MarketPermissions() {
    }
}
