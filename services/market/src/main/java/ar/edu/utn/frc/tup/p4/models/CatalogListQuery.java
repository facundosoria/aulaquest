package ar.edu.utn.frc.tup.p4.models;

import ar.edu.utn.frc.tup.p4.models.enums.ItemType;

/**
 * Filters, ordering and paging of a course catalog listing. Raw request
 * values: the services validate {@code sort}, {@code status}, {@code purpose},
 * {@code page} and {@code size}, so a bad one answers 400.
 *
 * @param itemType only this item type, or {@code null} for all
 * @param search free text over name, description and effect summary,
 *     accent- and case-insensitive; blank means no search
 * @param sort ordering name; null uses the default order
 * @param status management only: {@code ACTIVE}, {@code INACTIVE}, {@code
 *     EXPIRED}
 *     or {@code ALL}; {@code null} means all
 * @param purpose management only: a
 *     {@link ar.edu.utn.frc.tup.p4.models.enums.CatalogPurpose} name, or
 *     {@code null} for every use (tpi-market#353)
 * @param affordableUpTo optional storefront budget
 * @param page zero-based page index
 * @param size requested page size, clamped to 100
 * @param paged false only for legacy HTTP requests without page or size
 */
public record CatalogListQuery(ItemType itemType, String search, String sort, String status, String purpose,
                               Integer affordableUpTo, int page, int size, boolean paged) {

    /** Page size used when the request does not name one. */
    public static final int DEFAULT_SIZE = 20;

    /** Largest page served; a larger request is clamped to it. */
    public static final int MAX_SIZE = 100;

    /**
     * Creates a paginated query without purpose.
     * @param requestedItemType category filter
     * @param requestedSearch text filter
     * @param requestedSort ordering
     * @param requestedStatus publication filter
     * @param requestedAffordableUpTo budget filter
     * @param requestedPage page index
     * @param requestedSize page size
     */
    public CatalogListQuery(ItemType requestedItemType, String requestedSearch, String requestedSort, String requestedStatus,
                            Integer requestedAffordableUpTo, int requestedPage, int requestedSize) {
        this(requestedItemType, requestedSearch, requestedSort, requestedStatus, null,
                requestedAffordableUpTo, requestedPage, requestedSize, true);
    }

    /**
     * Preserves the complete legacy listing and its camelCase category alias.
     * @param legacyItemType old category parameter, used only when item_type
     *     is absent
     * @return unpaged query
     */
    public CatalogListQuery legacy(ItemType legacyItemType) {
        return new CatalogListQuery(itemType == null ? legacyItemType : itemType, search, sort, status, purpose,
                affordableUpTo, 0, size, false);
    }


    /**
     * No filter, default order, first page.
     * @return the unfiltered first page
     */
    public static CatalogListQuery firstPage() {
        return new CatalogListQuery(null, null, null, null, null, 0, DEFAULT_SIZE);
    }
}
