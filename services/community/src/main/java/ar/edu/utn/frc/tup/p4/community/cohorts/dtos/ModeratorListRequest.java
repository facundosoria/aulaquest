package ar.edu.utn.frc.tup.p4.community.cohorts.dtos;

import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

/**
 * Query parameters of the moderators history, bound from the URL; absent ones take defaults.
 * @param status assignment status to keep; every status when absent
 * @param page zero-based page index
 * @param size page size, 1 to 50
 * @param search free-text term; no minimum length, so a short term confirmed in the front searches too
 * @param sort column the history is ordered by; the assignment date when absent
 * @param direction order of that column; newest or largest first when absent
 */
// One @param per record component exceeds the PMD comment size limit.
@SuppressWarnings("PMD.CommentSize")
public record ModeratorListRequest(
        @Parameter(name = "status") Status status,
        @Min(value = 0, message = "page must be greater than or equal to 0")
        Integer page,
        @Min(value = 1, message = "size must be greater than or equal to 1")
        @Max(value = ModeratorListRequest.MAX_SIZE, message = "size must be less than or equal to 50")
        Integer size,
        @Size(max = ModeratorListRequest.MAX_SEARCH_LENGTH,
                message = "search must contain at most 200 characters")
        @Parameter(name = "search") String search,
        @Parameter(name = "sort") Sort sort,
        @Parameter(name = "direction") Direction direction
) {

    /** Largest page size. */
    public static final int MAX_SIZE = 50;

    /** Longest search term accepted. */
    public static final int MAX_SEARCH_LENGTH = 200;

    /** Page size when none is requested, the one the front shows. */
    public static final int DEFAULT_SIZE = 10;

    /** Applies the defaults before validation runs. */
    // PMD flags compact-constructor reassignments; they are the canonical idiom.
    @SuppressWarnings("PMD.UnusedAssignment")
    public ModeratorListRequest {
        page = page == null ? 0 : page;
        size = size == null ? DEFAULT_SIZE : size;
        sort = sort == null ? Sort.ASSIGNED_AT : sort;
        direction = direction == null ? Direction.DESC : direction;
    }

    /**
     * @return the search term as typed, stripped, or an empty string when the history is not searching
     */
    public String searchTerm() {
        return search == null ? "" : search.strip();
    }

    /** Status of an assignment at the time of the request. */
    public enum Status {
        /** Valid now: not revoked and not expired. */
        ACTIVE("activo vigente"),
        /** Ended by a teacher or an admin. */
        REVOKED("revocado"),
        /** Its expiration passed. */
        EXPIRED("vencido");

        /** Words the front shows for the status, so a search for them finds it. */
        private final String label;

        Status(final String pLabel) {
            this.label = pLabel;
        }

        /**
         * @return the words a search matches for this status, lower case
         */
        public String searchWords() {
            return label;
        }
    }

    /** Columns the history can be ordered by, the ones the front table shows. */
    public enum Sort {
        /** Designation time. */
        ASSIGNED_AT,
        /** Name of the student. */
        STUDENT,
        /** Name of who designated the student. */
        ASSIGNED_BY,
        /** Status of the assignment. */
        STATUS,
        /** Expiration; assignments without one go last. */
        EXPIRES_AT,
        /** Reason of the designation. */
        REASON
    }

    /** Order of the sorted column. */
    public enum Direction {
        /** Smallest, oldest or A first. */
        ASC,
        /** Largest, newest or Z first. */
        DESC
    }
}
