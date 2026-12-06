package ar.edu.utn.frc.tup.p4.common.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.domain.Page;

import java.util.List;
import java.util.function.Function;

/**
 * Envelope of one page of a list endpoint. The LLM lists always answer it.
 * The parameter catalog and history answer it when page or size arrives;
 * without both they still answer the transitional bare array.
 *
 * @param <T> element type on the page
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class PageDto<T> {

    /** Elements of the page, empty when none matches. */
    private List<T> content = List.of();

    /** Zero-based index of the effective page. */
    private int page;

    /** Effective page size, after the endpoint default was applied. */
    private int size;

    /** Elements across every page, after tenant resolution and exclusions. */
    @JsonProperty("total_elements")
    private long totalElements;

    /** Pages needed to hold every element; 0 when there are none. */
    @JsonProperty("total_pages")
    private int totalPages;

    /**
     * @param content elements of the page, null is treated as empty
     * @param page zero-based page index
     * @param size effective page size
     * @param totalElements elements across every page (known total)
     * @param <T> element type
     * @return the page; total_pages is ceil(total / size), 0 if size < 1
     */
    public static <T> PageDto<T> of(List<T> content, int page, int size, long totalElements) {
        List<T> safeContent = content == null ? List.of() : content;
        int totalPages = 0;
        if (size > 0) {
            totalPages = (int) ((totalElements + size - 1) / size);
        }
        return new PageDto<>(safeContent, page, size, totalElements, totalPages);
    }

    /**
     * Slices an ordered list; rejects page &lt; 0 and size &lt; 1.
     * @param all the whole ordered list, null is treated as empty
     * @param page zero-based page index, already validated by the caller
     * @param size effective page size, already validated by the caller
     * @param <T> element type
     * @return the slice with the real totals; past the end, empty content
     */
    public static <T> PageDto<T> of(List<T> all, int page, int size) {
        if (page < 0) {
            throw new IllegalArgumentException("page must be greater than or equal to 0");
        }
        if (size <= 0) {
            throw new IllegalArgumentException("size must be greater than or equal to 1");
        }
        if (all == null || all.isEmpty()) {
            return of(List.of(), page, size, 0L);
        }
        long total = all.size();
        long from = Math.min((long) page * size, total);
        long to = Math.min(from + size, total);
        List<T> slice = List.copyOf(all.subList((int) from, (int) to));
        return of(slice, page, size, total);
    }

    /**
     * Builds the envelope from a Spring Data page, mapping each element.
     * @param source page read from the repository
     * @param mapper element to DTO mapping
     * @param <E> entity type
     * @param <T> DTO type
     * @return the page
     */
    public static <E, T> PageDto<T> from(Page<E> source, Function<E, T> mapper) {
        List<T> mapped = source.getContent().stream().map(mapper).toList();
        return of(mapped, source.getNumber(), source.getSize(), source.getTotalElements());
    }
}
