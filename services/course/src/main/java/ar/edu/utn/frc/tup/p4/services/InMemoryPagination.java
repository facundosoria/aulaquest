package ar.edu.utn.frc.tup.p4.services;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

import java.util.List;

/**
 * Utility for safe in-memory pagination of collections.
 */
@SuppressWarnings("PMD.CommentSize")
public final class InMemoryPagination {

    private InMemoryPagination() {
    }

    /**
     * Extracts a paged slice of an in-memory list without throwing on large page indexes.
     *
     * @param items list of elements
     * @param pageable pagination parameters
     * @param <T> item type
     * @return slice of items corresponding to the pageable
     */
    public static <T> List<T> slice(List<T> items, Pageable pageable) {
        if (items == null || items.isEmpty() || pageable == null || pageable.isUnpaged()) {
            return items == null ? List.of() : items;
        }
        int totalElements = items.size();
        long offset = pageable.getOffset();
        if (offset < 0 || offset >= totalElements) {
            return List.of();
        }
        int fromIndex = (int) offset;
        int toIndex = (int) Math.min(offset + pageable.getPageSize(), totalElements);
        return items.subList(fromIndex, toIndex);
    }

    /**
     * Wraps a list of elements into a Spring Data {@link Page} using safe slicing.
     *
     * @param items list of elements
     * @param pageable pagination parameters
     * @param <T> item type
     * @return {@link Page} slice of items
     */
    public static <T> Page<T> paginate(List<T> items, Pageable pageable) {
        if (items == null) {
            return new PageImpl<>(List.of(), pageable, 0);
        }
        List<T> paged = slice(items, pageable);
        return new PageImpl<>(paged, pageable, items.size());
    }

    /**
     * Calculates the total number of pages for the given total elements and page size.
     *
     * @param totalElements total number of items
     * @param pageSize size of each page
     * @return total pages (0 if totalElements is 0 or pageSize &lt;= 0)
     */
    public static int calculateTotalPages(long totalElements, int pageSize) {
        if (pageSize <= 0 || totalElements <= 0) {
            return 0;
        }
        return (int) Math.ceil((double) totalElements / pageSize);
    }
}
