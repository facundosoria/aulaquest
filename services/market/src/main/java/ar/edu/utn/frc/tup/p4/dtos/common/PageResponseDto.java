package ar.edu.utn.frc.tup.p4.dtos.common;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.springframework.data.domain.Page;

import java.util.List;

/**
 * Page of results with the same JSON shape as Spring Data's {@code PagedModel}
 * ({@code content} plus a {@code page} metadata object), but with explicit
 * snake_case names so the wire does not depend on a global naming strategy.
 *
 * @param content items of the requested page
 * @param page paging metadata
 * @param <T> item type
 */
public record PageResponseDto<T>(List<T> content, PageMetadataDto page) {

    /**
     * Wraps a Spring Data page.
     *
     * @param source the page to expose
     * @param <T> item type
     * @return the equivalent response body
     */
    public static <T> PageResponseDto<T> from(Page<T> source) {
        return new PageResponseDto<>(source.getContent(), new PageMetadataDto(
                source.getSize(), source.getNumber(), source.getTotalElements(), source.getTotalPages()));
    }

    /**
     * Paging metadata.
     *
     * @param size requested page size
     * @param number zero-based page index
     * @param totalElements total items across all pages
     * @param totalPages total number of pages
     */
    public record PageMetadataDto(
            long size,
            long number,
            @JsonProperty("total_elements") long totalElements,
            @JsonProperty("total_pages") long totalPages) {
    }
}
