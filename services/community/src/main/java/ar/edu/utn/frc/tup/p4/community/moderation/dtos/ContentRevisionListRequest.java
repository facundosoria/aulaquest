package ar.edu.utn.frc.tup.p4.community.moderation.dtos;

import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.util.UUID;
import org.springframework.web.bind.annotation.BindParam;

/**
 * Query parameters of the revision history: which content, and the page.
 * @param targetType POST, ANSWER or COMMENT ({@code target_type}), mandatory
 * @param targetId identifier of the content ({@code target_id}), mandatory
 * @param page zero-based page index
 * @param size page size, 1 to 50
 */
// One @param per record component exceeds the PMD comment size limit.
@SuppressWarnings("PMD.CommentSize")
public record ContentRevisionListRequest(
        @BindParam("target_type") @Parameter(name = "target_type")
        @NotNull(message = "target_type is required")
        @Pattern(regexp = "POST|ANSWER|COMMENT", message = "target_type must be POST, ANSWER or COMMENT")
        String targetType,
        @BindParam("target_id") @Parameter(name = "target_id")
        @NotNull(message = "target_id is required")
        UUID targetId,
        @Min(value = 0, message = "page must be greater than or equal to 0")
        Integer page,
        @Min(value = 1, message = "size must be greater than or equal to 1")
        @Max(value = ContentRevisionListRequest.MAX_SIZE, message = "size must be less than or equal to 50")
        Integer size
) {

    /** Largest page size. */
    public static final int MAX_SIZE = 50;

    /** Page size when none is requested. */
    public static final int DEFAULT_SIZE = 20;

    /** Applies the defaults before validation runs. */
    // PMD flags compact-constructor reassignments; they are the canonical idiom.
    @SuppressWarnings("PMD.UnusedAssignment")
    public ContentRevisionListRequest {
        page = page == null ? 0 : page;
        size = size == null ? DEFAULT_SIZE : size;
    }
}
