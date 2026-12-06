package ar.edu.utn.frc.tup.p4.community.posts.dtos;

import ar.edu.utn.frc.tup.p4.community.shared.validation.NoNulCharacters;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.BindParam;

/**
 * Query parameters of the feed, bound from the URL; absent ones take defaults.
 * @param forumId optional forum ({@code forum_id})
 * @param tab popular, recent, unanswered, answered, featured or resolutions
 * @param tag optional tag names (repeat the param, up to 5), normalized like new tags; a post must have all
 * @param q optional Spanish full-text query; blank means no text filter
 * @param page zero-based page index
 * @param size page size, 1 to 50
 * @param authorScope optional author narrowing ({@code author_scope}); only {@code students}
 */
// One @param per record component exceeds the PMD comment size limit.
@SuppressWarnings("PMD.CommentSize")
public record FeedRequest(
        @BindParam("forum_id") @Parameter(name = "forum_id") UUID forumId,
        @Pattern(regexp = "popular|recent|unanswered|answered|featured|resolutions",
                message = "tab must be one of popular, recent, unanswered, answered, featured, resolutions")
        String tab,
        @Size(max = FeedRequest.MAX_TAGS, message = "at most 5 tags are allowed")
        List<@NoNulCharacters @Size(max = FeedRequest.MAX_TAG_LENGTH,
                message = "tag must contain at most 50 characters") String> tag,
        @NoNulCharacters
        @Size(max = FeedRequest.MAX_QUERY_LENGTH, message = "q must contain at most 200 characters")
        String q,
        @Min(value = 0, message = "page must be greater than or equal to 0")
        Integer page,
        @Min(value = 1, message = "size must be greater than or equal to 1")
        @Max(value = FeedRequest.MAX_SIZE, message = "size must be less than or equal to 50")
        Integer size,
        @BindParam("author_scope")
        @Parameter(name = "author_scope", description = "Narrows the posts by author: students keeps those "
                + "published by students and student moderators (and legacy posts with no stored role) and "
                + "leaves out admin, manager and professor posts. Absent lists every author.",
                schema = @Schema(allowableValues = "students"))
        @Pattern(regexp = "students", message = "author_scope must be students")
        String authorScope
) {

    /** Largest page size. */
    public static final int MAX_SIZE = 50;

    /** Page size when none is requested. */
    public static final int DEFAULT_SIZE = 20;

    /** Longest full-text query (HU-C2.3-T2). */
    public static final int MAX_QUERY_LENGTH = 200;

    /** Most tags a feed request may combine; a post must carry all of them. */
    public static final int MAX_TAGS = 5;

    /** Longest tag name, as stored in tags.normalized_name. */
    public static final int MAX_TAG_LENGTH = 50;

    /** Tab when none is requested. */
    public static final String DEFAULT_TAB = "recent";

    /** Applies the defaults before validation runs. */
    // PMD flags compact-constructor reassignments; they are the canonical idiom.
    @SuppressWarnings("PMD.UnusedAssignment")
    public FeedRequest {
        tab = tab == null ? DEFAULT_TAB : tab;
        page = page == null ? 0 : page;
        size = size == null ? DEFAULT_SIZE : size;
    }
}
