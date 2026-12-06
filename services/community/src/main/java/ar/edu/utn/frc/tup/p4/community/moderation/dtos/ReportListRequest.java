package ar.edu.utn.frc.tup.p4.community.moderation.dtos;

import ar.edu.utn.frc.tup.p4.community.moderation.domain.ReportStatus;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

/**
 * Query parameters of the moderation tray, bound from the URL; absent ones take defaults.
 * @param status report status to filter; {@code PENDING} by default
 * @param page zero-based page index
 * @param size page size, 1 to 50
 * @param search free-text term to filter the tray; no minimum length, so a short term
 *     confirmed in the front searches too
 */
// One @param per record component exceeds the PMD comment size limit.
@SuppressWarnings("PMD.CommentSize")
public record ReportListRequest(
        @Parameter(name = "status") ReportStatus status,
        @Min(value = 0, message = "page must be greater than or equal to 0")
        Integer page,
        @Min(value = 1, message = "size must be greater than or equal to 1")
        @Max(value = ReportListRequest.MAX_SIZE, message = "size must be less than or equal to 50")
        Integer size,
        @Size(max = ReportListRequest.MAX_SEARCH_LENGTH,
                message = "search must contain at most 200 characters")
        @Parameter(name = "search") String search
) {

    /** Largest page size. */
    public static final int MAX_SIZE = 50;

    /** Longest search term accepted. */
    public static final int MAX_SEARCH_LENGTH = 200;

    /** Page size when none is requested. */
    public static final int DEFAULT_SIZE = 20;

    /** Status filter when none is requested. */
    public static final ReportStatus DEFAULT_STATUS = ReportStatus.PENDING;

    /** Applies the defaults before validation runs. */
    // PMD flags compact-constructor reassignments; they are the canonical idiom.
    @SuppressWarnings("PMD.UnusedAssignment")
    public ReportListRequest {
        status = status == null ? DEFAULT_STATUS : status;
        page = page == null ? 0 : page;
        size = size == null ? DEFAULT_SIZE : size;
    }

    /**
     * @return the search term as typed, stripped, or an empty string when the tray is not searching
     */
    public String searchTerm() {
        return search == null ? "" : search.strip();
    }
}
