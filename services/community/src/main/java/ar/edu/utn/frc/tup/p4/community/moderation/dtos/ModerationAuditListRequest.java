package ar.edu.utn.frc.tup.p4.community.moderation.dtos;

import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.UUID;
import org.springframework.web.bind.annotation.BindParam;

/**
 * Query parameters of the moderation history, bound from the URL; all optional.
 * @param action action code to filter, for example {@code HIDE_CONTENT}
 * @param targetType POST, ANSWER, COMMENT or AGENT_NOTE ({@code target_type})
 * @param moderatorUserId author of the actions ({@code moderator_user_id})
 * @param from earliest instant, inclusive, ISO-8601
 * @param to latest instant, inclusive, ISO-8601
 * @param page zero-based page index
 * @param size page size, 1 to 50
 * @param search free-text term matched against the moderator, action, role, target,
 *     reason and date as the front shows them; no minimum length
 */
// One @param per record component exceeds the PMD comment size limit.
@SuppressWarnings("PMD.CommentSize")
public record ModerationAuditListRequest(
        @Pattern(regexp = "[A-Z_]{1,50}", message = "action must be an upper-case action code")
        String action,
        @BindParam("target_type") @Parameter(name = "target_type")
        @Pattern(regexp = "POST|ANSWER|COMMENT|AGENT_NOTE",
                message = "target_type must be POST, ANSWER, COMMENT or AGENT_NOTE")
        String targetType,
        @BindParam("moderator_user_id") @Parameter(name = "moderator_user_id") UUID moderatorUserId,
        Instant from,
        Instant to,
        @Min(value = 0, message = "page must be greater than or equal to 0")
        Integer page,
        @Min(value = 1, message = "size must be greater than or equal to 1")
        @Max(value = ModerationAuditListRequest.MAX_SIZE, message = "size must be less than or equal to 50")
        Integer size,
        @Size(max = ModerationAuditListRequest.MAX_SEARCH_LENGTH,
                message = "search must contain at most 200 characters")
        @Parameter(name = "search") String search
) {

    /** Largest page size. */
    public static final int MAX_SIZE = 50;

    /** Longest search term; the audit search reads every entry of the cohort. */
    public static final int MAX_SEARCH_LENGTH = 200;

    /** Page size when none is requested. */
    public static final int DEFAULT_SIZE = 20;

    /** Applies the defaults before validation runs. */
    // PMD flags compact-constructor reassignments; they are the canonical idiom.
    @SuppressWarnings("PMD.UnusedAssignment")
    public ModerationAuditListRequest {
        page = page == null ? 0 : page;
        size = size == null ? DEFAULT_SIZE : size;
    }

    /**
     * @return the search term as typed, stripped, or an empty string when not searching
     */
    public String searchTerm() {
        return search == null ? "" : search.strip();
    }
}
