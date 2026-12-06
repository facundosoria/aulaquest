package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.common.exceptions.ExternalServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.T02CourseCohortDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.T02OrganizationCohortPageDto;
import lombok.extern.slf4j.Slf4j;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Validates T02 organization catalog page envelopes, pagination bounds and
 * per-item organization isolation. Fails closed with 503 on any anomaly.
 */
@Slf4j
final class T02CatalogPageValidator {

    /** Name of the dependency reported in 503 responses. */
    private static final String DEPENDENCY = "course-service";

    /** Maximum page size accepted by T02's organization cohort catalog. */
    static final int PAGE_SIZE = 100;

    /** Safety ceiling preventing unbounded pagination loops. */
    private static final int MAX_PAGES = 500;

    /** Maximum total cohorts accepted across all pages of a catalog read. */
    private static final long MAX_CATALOG_COHORTS = (long) MAX_PAGES * PAGE_SIZE;

    /** Total pages value indicating an empty catalog. */
    private static final int EMPTY_TOTAL_PAGES = 0;

    /** Single-page count allowed when an organization has zero cohorts. */
    private static final int SINGLE_PAGE = 1;

    /** Total elements value indicating an empty catalog. */
    static final long EMPTY_TOTAL_ELEMENTS = 0L;

    /** Safe error detail when the catalog cannot be read reliably. */
    private static final String UNAVAILABLE_MESSAGE = "The courses of the report could not be verified";

    private T02CatalogPageValidator() {
        // Static validation helpers only.
    }

    static int validatePageBounds(final T02OrganizationCohortPageDto page, final int pageIndex,
                                  final Integer expectedTotalPages) {
        final Integer totalPages = page.getTotalPages();
        if (totalPages == null || totalPages < EMPTY_TOTAL_PAGES || totalPages > MAX_PAGES) {
            log.warn("Courses returned invalid total_pages in the organization catalog");
            throw unavailable(null);
        }
        if (page.getPage() == null || page.getPage() != pageIndex) {
            log.warn("Courses returned unexpected page index in the organization catalog");
            throw unavailable(null);
        }
        if (expectedTotalPages != null && !expectedTotalPages.equals(totalPages)) {
            log.warn("Courses changed total_pages mid-pagination in the organization catalog");
            throw unavailable(null);
        }
        return totalPages;
    }

    static long validateTotalElements(final T02OrganizationCohortPageDto page, final boolean hasBaseline,
                                      final long expectedTotalElements) {
        final Long totalElements = page.getTotalElements();
        if (totalElements == null
                || totalElements < EMPTY_TOTAL_ELEMENTS
                || totalElements > MAX_CATALOG_COHORTS) {
            log.warn("Courses returned invalid total_elements in the organization catalog");
            throw unavailable(null);
        }
        final long count = totalElements;
        if (hasBaseline && count != expectedTotalElements) {
            log.warn("Courses changed total_elements mid-pagination in the organization catalog");
            throw unavailable(null);
        }
        return count;
    }

    static void validatePageContent(final int totalPages, final long totalElements,
                                    final List<T02CourseCohortDto> items) {
        if (items == null) {
            log.warn("Courses returned a null content list in the organization catalog");
            throw unavailable(null);
        }
        if (items.size() > PAGE_SIZE) {
            log.warn("Courses returned a catalog page exceeding the maximum page size");
            throw unavailable(null);
        }
        if (hasContradictoryPageMetadata(totalPages, totalElements, items)) {
            log.warn("Courses returned inconsistent page metadata in the organization catalog");
            throw unavailable(null);
        }
    }

    static void collectPageItems(final List<T02CourseCohortDto> items, final UUID organizationId,
                                 final Map<String, T02CourseCohortDto> cohorts) {
        final String expectedOrg = organizationId.toString();
        for (T02CourseCohortDto item : items) {
            final String normalizedId = validateAndNormalizeItem(item, expectedOrg);
            if (cohorts.putIfAbsent(normalizedId, item) != null) {
                log.warn("Courses returned duplicate cohort identifier in the organization catalog");
                throw unavailable(null);
            }
        }
    }

    static ExternalServiceUnavailableException unavailable(final Exception cause) {
        return new ExternalServiceUnavailableException(DEPENDENCY, UNAVAILABLE_MESSAGE, cause);
    }

    private static boolean hasContradictoryPageMetadata(final int totalPages, final long totalElements,
                                                        final List<T02CourseCohortDto> items) {
        final boolean emptyPagesWithData = totalPages == EMPTY_TOTAL_PAGES
                && (!items.isEmpty() || totalElements > EMPTY_TOTAL_ELEMENTS);
        final boolean emptyTotalWithExtraPages = totalElements == EMPTY_TOTAL_ELEMENTS
                && totalPages > SINGLE_PAGE;
        final boolean nonEmptyTotalInvalid = totalElements > EMPTY_TOTAL_ELEMENTS
                && (items.isEmpty() || totalPages > totalElements);
        return emptyPagesWithData || emptyTotalWithExtraPages || nonEmptyTotalInvalid;
    }

    private static String validateAndNormalizeItem(final T02CourseCohortDto item, final String expectedOrg) {
        if (item == null || !CanonicalUuids.isCanonical(item.getId())) {
            log.warn("Courses returned an invalid cohort identifier in the organization catalog");
            throw unavailable(null);
        }
        if (!CanonicalUuids.isCanonical(item.getOrganizationId())
                || !expectedOrg.equalsIgnoreCase(item.getOrganizationId())) {
            log.warn("Courses returned a cohort with mismatched organization_id in the catalog");
            throw unavailable(null);
        }
        final String normalizedId = item.getId().toLowerCase(Locale.ROOT);
        item.setId(normalizedId);
        item.setOrganizationId(expectedOrg);
        return normalizedId;
    }
}
