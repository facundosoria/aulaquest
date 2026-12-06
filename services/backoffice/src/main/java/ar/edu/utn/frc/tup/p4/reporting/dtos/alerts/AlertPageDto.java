package ar.edu.utn.frc.tup.p4.reporting.dtos.alerts;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.Collections;
import java.util.List;

/**
 * Paginated response wrapper for alert items.
 * Contains history content and the legacy items alias.
 *
 * @param <T> element type on the page
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AlertPageDto<T> {

    /** Current page content items. */
    @Builder.Default
    @JsonProperty("content")
    private List<T> content = Collections.emptyList();

    /** Legacy items alias for backward compatibility. */
    @Builder.Default
    @JsonProperty("items")
    private List<T> items = Collections.emptyList();

    /** Current zero-based page number. */
    private int page;

    /** Requested page size. */
    private int size;

    /** Total elements matching query across all pages. */
    @JsonProperty("total_elements")
    private long totalElements;

    /** Total pages calculated from total elements and page size. */
    @JsonProperty("total_pages")
    private int totalPages;

    /**
     * Canonical constructor for page projections.
     *
     * @param pageContent requested window
     * @param pageIndex zero-based page index
     * @param pageSize requested page size
     * @param matchingElements total matching elements
     */
    public AlertPageDto(final List<T> pageContent, final int pageIndex,
                        final int pageSize, final long matchingElements) {
        this(pageContent != null ? pageContent : Collections.emptyList(),
                pageContent != null ? pageContent : Collections.emptyList(),
                pageIndex, pageSize, matchingElements,
                pageSize > 0 ? (int) Math.ceil((double) matchingElements / pageSize) : 0);
    }

    /**
     * Gets content items, falling back to items if content is empty.
     *
     * @return list of items
     */
    public List<T> getContent() {
        return content != null && !content.isEmpty() ? content : items;
    }

    /**
     * Gets items, falling back to content if items is empty.
     *
     * @return list of items
     */
    public List<T> getItems() {
        return items != null && !items.isEmpty() ? items : content;
    }
}
