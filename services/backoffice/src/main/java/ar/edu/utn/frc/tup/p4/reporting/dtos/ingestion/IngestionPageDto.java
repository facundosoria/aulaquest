package ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.domain.Page;

import java.util.List;
import java.util.function.Function;

/**
 * One page of an ingestion monitor list (failures, history).
 *
 * @param <T> element type on the page
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class IngestionPageDto<T> {

    /** Elements of the page, empty when none matches. */
    private List<T> content = List.of();

    /** Zero-based page index. */
    private int page;

    /** Requested page size. */
    private int size;

    /** Elements matching the filter across every page. */
    @JsonProperty("total_elements")
    private long totalElements;

    /** Pages matching the filter. */
    @JsonProperty("total_pages")
    private int totalPages;

    /**
     * Builds the page from a Spring Data page, mapping each element.
     * @param source page read from the repository
     * @param mapper element to DTO mapping
     * @param <E> entity type
     * @param <T> DTO type
     * @return the page
     */
    public static <E, T> IngestionPageDto<T> of(Page<E> source, Function<E, T> mapper) {
        return new IngestionPageDto<>(source.getContent().stream().map(mapper).toList(),
                source.getNumber(), source.getSize(), source.getTotalElements(), source.getTotalPages());
    }
}
