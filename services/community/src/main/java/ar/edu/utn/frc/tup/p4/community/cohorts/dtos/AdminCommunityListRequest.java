package ar.edu.utn.frc.tup.p4.community.cohorts.dtos;

import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.springframework.web.bind.annotation.BindParam;

/**
 * Query parameters for admin listing of cohort communities.
 *
 * @param status status filter (ACTIVE, READ_ONLY)
 * @param organizationId optional organization filter
 * @param search free-text search term
 * @param page zero-based page index
 * @param size page size, 1 to 50
 * @param sort sort attribute (CREATED_AT, NAME, STATUS)
 * @param direction sort direction (ASC, DESC)
 */
@SuppressWarnings("PMD.CommentSize")
public record AdminCommunityListRequest(
        @Parameter(name = "status", description = "Filter by community status (ACTIVE, READ_ONLY)")
        Status status,

        @BindParam("organization_id")
        @Parameter(name = "organization_id", description = "Filter by organization UUID")
        UUID organizationId,

        @Size(max = AdminCommunityListRequest.MAX_SEARCH_LENGTH,
                message = "search must contain at most 200 characters")
        @Parameter(name = "search", description = "Search query for name or cohort id")
        String search,

        @Min(value = 0, message = "page must be greater than or equal to 0")
        Integer page,

        @Min(value = 1, message = "size must be greater than or equal to 1")
        @Max(value = AdminCommunityListRequest.MAX_SIZE, message = "size must be less than or equal to 50")
        Integer size,

        @Parameter(name = "sort", description = "Sort field")
        Sort sort,

        @Parameter(name = "direction", description = "Sort direction")
        Direction direction
) {

    /** Maximum allowed page size. */
    public static final int MAX_SIZE = 50;

    /** Maximum allowed search length. */
    public static final int MAX_SEARCH_LENGTH = 200;

    /** Default page size. */
    public static final int DEFAULT_SIZE = 10;

    /** Applies the defaults before validation runs. */
    @SuppressWarnings("PMD.UnusedAssignment")
    public AdminCommunityListRequest {
        page = page == null ? 0 : page;
        size = size == null ? DEFAULT_SIZE : size;
        sort = sort == null ? Sort.CREATED_AT : sort;
        direction = direction == null ? Direction.DESC : direction;
    }

    /**
     * Returns the cleaned search term.
     *
     * @return the search term stripped, or empty string if null
     */
    public String searchTerm() {
        return search == null ? "" : search.strip();
    }

    /** Allowed statuses. */
    public enum Status {
        /** Active community. */
        ACTIVE,
        /** Read-only community. */
        READ_ONLY
    }

    /** Sort fields. */
    public enum Sort {
        /** Order by creation date. */
        CREATED_AT,
        /** Order by name. */
        NAME,
        /** Order by status. */
        STATUS
    }

    /** Sort directions. */
    public enum Direction {
        /** Ascending. */
        ASC,
        /** Descending. */
        DESC
    }
}
