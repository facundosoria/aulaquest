package ar.edu.utn.frc.tup.p4.common.dtos;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Page and size query parameters shared by the paginated list endpoints
 * (camelCase on the wire, like every query parameter). The size default
 * depends on the endpoint, so it is resolved by the caller with
 * {@link #resolvedSize(int)}.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PageQueryDto {

    /** Largest page size. */
    public static final int MAX_SIZE = 100;

    /** Largest page index, so page * size always fits an int offset. */
    public static final int MAX_PAGE = 1_000_000;

    /** Zero-based page index. */
    @Min(value = 0, message = "page must be greater than or equal to 0")
    @Max(value = MAX_PAGE, message = "page must be between 0 and 1000000")
    @Builder.Default
    @Schema(description = "Zero-based page index (0 to 1000000)", defaultValue = "0")
    private Integer page = 0;

    /** Items per page; the endpoint default applies when omitted. */
    @Min(value = 1, message = "size must be between 1 and 100")
    @Max(value = MAX_SIZE, message = "size must be between 1 and 100")
    @Schema(description = "Items per page (1 to 100); the default depends on the endpoint")
    private Integer size;

    /**
     * Effective page index.
     *
     * @return the requested page, 0 when omitted
     */
    public int resolvedPage() {
        if (page == null) {
            return 0;
        }
        return page;
    }

    /**
     * Effective page size.
     *
     * @param defaultSize size of the endpoint when the caller did not send one
     * @return the requested size, or the default when omitted
     */
    public int resolvedSize(int defaultSize) {
        if (size == null) {
            return defaultSize;
        }
        return size;
    }
}
