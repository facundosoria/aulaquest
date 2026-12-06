package ar.edu.utn.frc.tup.p4.community.posts.repositories;

import ar.edu.utn.frc.tup.p4.community.forums.dtos.TagResponse;
import ar.edu.utn.frc.tup.p4.community.posts.domain.FeedAuthorScope;
import ar.edu.utn.frc.tup.p4.community.posts.domain.FeedFilter;
import ar.edu.utn.frc.tup.p4.community.posts.domain.FeedTab;
import ar.edu.utn.frc.tup.p4.community.posts.domain.PostViewer;
import ar.edu.utn.frc.tup.p4.community.posts.domain.PrefixSearch;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.FeedAttachmentResponse;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.FeedItemResponse;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.PostAuthorResponse;
import ar.edu.utn.frc.tup.p4.community.posts.util.MarkdownExcerpt;
import ar.edu.utn.frc.tup.p4.community.storage.AttachmentPreviewUrls;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Feed and search queries. Every filter is built from fixed SQL fragments and
 * bound parameters; visibility comes only from {@link PostVisibilitySql}.
 */
@Repository
public class FeedRepository {

    /** Item columns; an accepted answer that was deleted does not count. */
    private static final String COLUMNS = """
            SELECT p.id, p.forum_id, p.author_user_id, p.post_type, p.title, p.status, p.score,
                   p.answers_count, p.is_featured, p.is_teacher_validated, p.created_at,
                   left(p.content_markdown, 1000) AS content_head, p.content_format,
                   EXISTS (SELECT 1 FROM post_answers a
                           WHERE a.post_id = p.id AND a.is_accepted AND NOT a.is_deleted) AS has_accepted_answer,
                   COALESCE((SELECT v.vote_value FROM post_votes v WHERE v.post_id = p.id AND v.user_id = :viewer_user_id), 0) AS my_vote
            """;

    /** The Spanish query is parsed once and referenced as {@code query}. */
    private static final String TEXT_QUERY = ", websearch_to_tsquery('spanish', :q) query";

    /**
     * Search-as-you-type: the plain query OR the text before the last word with
     * that word as a prefix. The first operand is the previous query, so the
     * prefix part can only add results.
     */
    private static final String PREFIX_TEXT_QUERY = ", (SELECT websearch_to_tsquery('spanish', :q) || "
            + "(websearch_to_tsquery('spanish', :head) && to_tsquery('spanish', :prefix)) AS query) text_query";

    /** Canonical tag of the same cohort (uq_cohort_tag); one per requested tag. */
    private static final String TAG_FILTER = """
            EXISTS (SELECT 1 FROM post_tags pt JOIN tags t ON t.id = pt.tag_id
                    WHERE pt.post_id = p.id AND t.cohort_id = p.cohort_id AND t.normalized_name = :tag%d)""";

    /** Students and moderators; NULL (legacy posts, role unknown) is kept. */
    private static final String STUDENTS_ONLY =
            "(p.author_role IS NULL OR p.author_role IN ('STUDENT', 'STUDENT_MODERATOR'))";

    /** Named-parameter access bound to the caller's transaction, if any. */
    private final NamedParameterJdbcTemplate jdbc;

    /** Signs the image previews; the page is already filtered by visibility. */
    private final AttachmentPreviewUrls previewUrls;

    /**
     * Creates the repository.
     * @param template named-parameter JDBC access
     * @param attachmentPreviewUrls attachment preview signer
     */
    public FeedRepository(final NamedParameterJdbcTemplate template,
                          final AttachmentPreviewUrls attachmentPreviewUrls) {
        this.jdbc = template;
        this.previewUrls = attachmentPreviewUrls;
    }

    /**
     * Checks that the cohort community is provisioned locally.
     * @param cohortId cohort identifier
     * @return whether the community exists
     */
    public boolean communityExists(final UUID cohortId) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM cohort_communities WHERE cohort_id = :cohort_id)",
                Map.of("cohort_id", cohortId), Boolean.class));
    }

    /**
     * Counts the visible posts matching every filter.
     * @param filter normalized criteria
     * @param viewer resolved caller
     * @return total for the pagination metadata
     */
    public long count(final FeedFilter filter, final PostViewer viewer) {
        final Long total = jdbc.queryForObject(
                "SELECT count(*)" + from(filter) + where(filter, PostVisibilitySql.PREDICATE),
                parameters(filter, viewer), Long.class);
        return total == null ? 0 : total;
    }

    /**
     * Counts, per challenge, the resolutions matching the filters that the viewer
     * cannot see yet because their challenge is not released (D18).
     * @param filter normalized criteria
     * @param viewer resolved caller
     * @return locked resolutions by challenge id, empty when none is locked
     */
    public Map<UUID, Long> lockedResolutions(final FeedFilter filter, final PostViewer viewer) {
        final Map<UUID, Long> locked = new LinkedHashMap<>();
        jdbc.query("SELECT p.challenge_id, count(*) AS locked" + from(filter)
                        + where(filter, PostVisibilitySql.LOCKED_RESOLUTION) + " GROUP BY p.challenge_id",
                parameters(filter, viewer), row -> {
                    locked.put(row.getObject("challenge_id", UUID.class), row.getLong("locked"));
                });
        return locked;
    }

    /**
     * Challenges with a live resolution in the cohort that are not released yet.
     * Read-only cohorts are skipped: the rule already shows everything there.
     * @param cohortId cohort identifier
     * @return distinct challenge ids, possibly empty
     */
    public List<UUID> unreleasedResolutionChallenges(final UUID cohortId) {
        return jdbc.queryForList("""
                SELECT DISTINCT p.challenge_id FROM posts p
                WHERE p.cohort_id = :cohort_id AND p.post_type = 'CHALLENGE_RESOLUTION'
                  AND NOT p.is_deleted AND p.challenge_id IS NOT NULL
                  AND NOT EXISTS (SELECT 1 FROM challenge_releases cr
                                  WHERE cr.cohort_id = p.cohort_id AND cr.challenge_id = p.challenge_id)
                  AND NOT EXISTS (SELECT 1 FROM cohort_communities cc
                                  WHERE cc.cohort_id = p.cohort_id AND cc.status = 'READ_ONLY')
                """, Map.of("cohort_id", cohortId), UUID.class);
    }

    /**
     * Reads one page of visible posts, then its tags and attachments,
     * one query each.
     * @param filter normalized criteria
     * @param viewer resolved caller
     * @return the page, in feed order
     */
    public List<FeedItemResponse> page(final FeedFilter filter, final PostViewer viewer) {
        final MapSqlParameterSource params = parameters(filter, viewer)
                .addValue("limit", filter.size())
                .addValue("offset", filter.offset());
        final List<FeedItemResponse> items = jdbc.query(
                COLUMNS + from(filter) + where(filter, PostVisibilitySql.PREDICATE) + orderBy(filter)
                        + " LIMIT :limit OFFSET :offset",
                params, (row, index) -> {
                    final String excerpt = MarkdownExcerpt.of(
                            row.getString("content_head"), row.getString("content_format"));
                    return new FeedItemResponse(
                            row.getObject("id", UUID.class), row.getObject("forum_id", UUID.class),
                            row.getString("post_type"), row.getString("title"), row.getString("status"),
                            new PostAuthorResponse(row.getObject("author_user_id", UUID.class)), List.of(),
                            row.getInt("score"), row.getInt("answers_count"), row.getBoolean("is_featured"),
                            row.getBoolean("has_accepted_answer"), row.getBoolean("is_teacher_validated"),
                            row.getTimestamp("created_at").toInstant(),
                            row.getInt("my_vote"),
                            excerpt, List.of());
                });
        final List<UUID> postIds = items.stream().map(FeedItemResponse::id).toList();
        final Map<UUID, List<TagResponse>> tags = tagsOf(postIds);
        final Map<UUID, List<FeedAttachmentResponse>> attachments = attachmentsOf(postIds);
        return items.stream().map(item -> item.withTags(tags.getOrDefault(item.id(), List.of()))
                .withAttachments(attachments.getOrDefault(item.id(), List.of()))).toList();
    }

    @SuppressWarnings("PMD.UnusedPrivateMethod")
    private Map<UUID, List<FeedAttachmentResponse>> attachmentsOf(final List<UUID> postIds) {
        if (postIds.isEmpty()) {
            return Map.of();
        }
        return jdbc.query("""
                SELECT a.post_id, a.id, a.filename, a.file_size, a.s3_object_key
                FROM post_attachments a
                WHERE a.post_id IN (:post_ids) AND a.answer_id IS NULL AND a.comment_id IS NULL ORDER BY a.created_at, a.id
                """, Map.of("post_ids", postIds), (row, index) -> Map.entry(row.getObject("post_id", UUID.class),
                        new FeedAttachmentResponse(row.getObject("id", UUID.class), row.getString("filename"),
                                row.getLong("file_size"),
                                previewUrls.image(row.getString("s3_object_key"), row.getString("filename")))))
                .stream().collect(Collectors.groupingBy(Map.Entry::getKey,
                        Collectors.mapping(Map.Entry::getValue, Collectors.toList())));
    }

    @SuppressWarnings("PMD.UnusedPrivateMethod")
    private Map<UUID, List<TagResponse>> tagsOf(final List<UUID> postIds) {
        if (postIds.isEmpty()) {
            return Map.of();
        }
        return jdbc.query("""
                SELECT pt.post_id, t.id, t.name, t.normalized_name, t.usage_count
                FROM post_tags pt JOIN tags t ON t.id = pt.tag_id
                WHERE pt.post_id IN (:post_ids) ORDER BY t.normalized_name
                """, Map.of("post_ids", postIds), (row, index) -> Map.entry(row.getObject("post_id", UUID.class),
                        new TagResponse(row.getObject("id", UUID.class), row.getString("name"),
                                row.getString("normalized_name"), row.getInt("usage_count"))))
                .stream().collect(Collectors.groupingBy(Map.Entry::getKey,
                        Collectors.mapping(Map.Entry::getValue, Collectors.toList())));
    }

    private static MapSqlParameterSource parameters(final FeedFilter filter, final PostViewer viewer) {
        final MapSqlParameterSource params = new MapSqlParameterSource("cohort_id", filter.cohortId())
                .addValue("forum_id", filter.forumId())
                .addValue("q", filter.query())
                .addValue("viewer_user_id", viewer.userId());
        for (int i = 0; i < filter.tags().size(); i++) {
            params.addValue("tag" + i, filter.tags().get(i));
        }
        PrefixSearch.of(filter.query()).ifPresent(search -> params
                .addValue("head", search.head())
                .addValue("prefix", search.tsquery()));
        return PostVisibilitySql.bind(params, viewer);
    }

    private static String from(final FeedFilter filter) {
        return " FROM posts p" + (filter.query() == null ? "" : textQuery(filter));
    }

    private static String textQuery(final FeedFilter filter) {
        return PrefixSearch.of(filter.query()).isPresent() ? PREFIX_TEXT_QUERY : TEXT_QUERY;
    }

    // Soft-deleted posts never reach a listing;
    // the thread (GET /posts/{id}) still shows them.
    private static String where(final FeedFilter filter, final String visibility) {
        final List<String> conditions = new ArrayList<>(List.of(
                "p.cohort_id = :cohort_id", "NOT p.is_deleted", visibility));
        if (filter.forumId() != null) {
            conditions.add("p.forum_id = :forum_id");
        }
        for (int i = 0; i < filter.tags().size(); i++) {
            conditions.add(TAG_FILTER.formatted(i));
        }
        if (filter.query() != null) {
            conditions.add("p.search_vector @@ query");
        }
        if (filter.authorScope() == FeedAuthorScope.STUDENTS) {
            conditions.add(STUDENTS_ONLY);
        }
        switch (filter.tab()) {
            case UNANSWERED -> conditions.add("p.answers_count = 0");
            case ANSWERED -> conditions.add("p.answers_count > 0");
            case FEATURED -> conditions.add("p.is_featured");
            case RESOLUTIONS -> conditions.add("p.post_type = 'CHALLENGE_RESOLUTION'");
            default -> {
                // POPULAR and RECENT only change the order.
            }
        }
        return " WHERE " + String.join(" AND ", conditions);
    }

    // Featured first inside a forum (T1), then relevance (T2),
    // then the tab order; the id keeps pages stable.
    private static String orderBy(final FeedFilter filter) {
        final List<String> keys = new ArrayList<>();
        if (filter.forumId() != null) {
            keys.add("p.is_featured DESC");
        }
        if (filter.query() != null) {
            keys.add("ts_rank(p.search_vector, query) DESC");
        }
        if (filter.tab() == FeedTab.POPULAR) {
            keys.add("p.score DESC");
        }
        keys.add("p.created_at DESC");
        keys.add("p.id");
        return " ORDER BY " + String.join(", ", keys);
    }
}

