package ar.edu.utn.frc.tup.p4.dtos.auction;

/**
 * Paging and filter of the staff listing of draft and scheduled auctions, as
 * the client sent them: the service validates every value.
 *
 * @param page zero-based page index
 * @param size requested page size, clamped to the maximum
 * @param sort wire name of the ordering, or {@code null} for the schedule order
 * @param status {@code DRAFT} or {@code SCHEDULED}, or {@code null} for both
 */
public record AuctionDraftQuery(int page, int size, String sort, String status) {
}
