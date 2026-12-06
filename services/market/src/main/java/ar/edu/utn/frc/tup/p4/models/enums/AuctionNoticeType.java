package ar.edu.utn.frc.tup.p4.models.enums;

/**
 * Auction notices Mercado proposes to publish to Notificaciones on
 * {@code market.events} (US-8395 / Task-11471). The names follow the
 * {@code COLLECTIVE_GOAL_*} family and are pending agreement with
 * Notificaciones (T11).
 */
public enum AuctionNoticeType {

    /**
     * An auction became {@code OPEN}, launched directly or by the scheduled
     * opening. Addressed to the active students of the course.
     */
    AUCTION_OPENED,

    /**
     * A confirmed bid stopped leading because another confirmed bid became
     * the best one, only while the visible phase reveals comparisons.
     * Addressed to the displaced bidders.
     */
    AUCTION_OUTBID,

    /**
     * The auction reached its final result: deserted, or {@code CLOSED} once
     * every charge, delivery and release is confirmed. Addressed to the
     * bidders.
     */
    AUCTION_CLOSED,

    /**
     * An auction that had opened was cancelled. Addressed to the bidders.
     */
    AUCTION_CANCELLED
}
