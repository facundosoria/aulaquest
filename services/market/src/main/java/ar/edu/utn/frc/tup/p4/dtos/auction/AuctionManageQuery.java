package ar.edu.utn.frc.tup.p4.dtos.auction;

/**
 * Paging and filters of the staff list of every auction of a course, as the
 * client sent them: the service validates every value.
 *
 * @param page zero-based page index
 * @param size requested page size, clamped to the maximum
 * @param sort {@code schedule}, {@code updated_desc} or {@code created_desc},
 *     or {@code null} for the schedule order
 * @param status state group ({@code OPEN}, {@code SCHEDULED}, {@code DRAFT},
 *     {@code ENDED} or {@code CANCELLED}), or {@code null} for all
 * @param mode {@code VISIBLE} or {@code BLIND}, or {@code null} for both
 * @param q lot name search, or {@code null}
 */
public record AuctionManageQuery(int page, int size, String sort, String status, String mode, String q) {
}
