package ar.edu.utn.frc.tup.p4.community.moderation.services;

import ar.edu.utn.frc.tup.p4.community.agentnotes.repositories.PostAgentNoteJpaRepository;
import ar.edu.utn.frc.tup.p4.community.integration.users.AuthorSummary;
import ar.edu.utn.frc.tup.p4.community.integration.users.UserDisplayNames;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ReportTargetType;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ReportItemResponse;
import ar.edu.utn.frc.tup.p4.community.moderation.entities.ContentReportEntity;
import ar.edu.utn.frc.tup.p4.community.moderation.repositories.ModerationAuditLogJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.domain.ContentFormat;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostAnswerJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostCommentJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import ar.edu.utn.frc.tup.p4.community.posts.services.PostVisibilityService;
import ar.edu.utn.frc.tup.p4.community.posts.util.HtmlText;
import ar.edu.utn.frc.tup.p4.community.shared.security.UserIdentity;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/**
 * Resolves reported targets and author information for moderation items.
 */
@Service
// The snapshot record documents one @param per component, past the PMD comment size limit.
@SuppressWarnings("PMD.CommentSize")
public class ReportTargetSummaryService {

    /** Collapses any run of whitespace so the excerpt stays on a single line. */
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    /** Longest excerpt of the reported content, in characters. */
    private static final int EXCERPT_MAX_LENGTH = 200;

    /** HTML characters read before their tags are removed; the excerpt keeps only the first 200 of the text. */
    private static final int HTML_PREFIX_LENGTH = 4000;

    /** Suffix appended to an excerpt that had to be cut. */
    private static final String ELLIPSIS = "...";

    /** Separator between the title and the body of a reported post. */
    private static final String TITLE_BODY_SEPARATOR = " - ";

    /** Post repository, used to summarize reported questions. */
    private final PostJpaRepository posts;

    /** Post answer repository, used to summarize reported answers. */
    private final PostAnswerJpaRepository answers;

    /** Post comment repository, used to summarize reported comments. */
    private final PostCommentJpaRepository comments;

    /** Moderation audit log repository, used to date the latest action on a target. */
    private final ModerationAuditLogJpaRepository auditLogs;

    /** Service to resolve user display names. */
    private final UserDisplayNames userDisplayNames;

    /** Agent note repository, used to summarize reported agent notes (D19). */
    private final PostAgentNoteJpaRepository agentNotes;

    /** Read rules of the thread, used to keep unreadable reports out of a student moderator's tray. */
    private final PostVisibilityService visibility;

    /**
     * Constructs the service with its dependencies.
     *
     * @param pPosts post repository
     * @param pAnswers post answer repository
     * @param pComments post comment repository
     * @param pAuditLogs moderation audit log repository
     * @param pUserDisplayNames user display names service
     * @param pAgentNotes agent note repository
     * @param pVisibility read rules of the thread
     */
    public ReportTargetSummaryService(final PostJpaRepository pPosts,
                                      final PostAnswerJpaRepository pAnswers,
                                      final PostCommentJpaRepository pComments,
                                      final ModerationAuditLogJpaRepository pAuditLogs,
                                      final UserDisplayNames pUserDisplayNames,
                                      final PostAgentNoteJpaRepository pAgentNotes,
                                      final PostVisibilityService pVisibility) {
        this.posts = pPosts;
        this.answers = pAnswers;
        this.comments = pComments;
        this.auditLogs = pAuditLogs;
        this.userDisplayNames = pUserDisplayNames;
        this.agentNotes = pAgentNotes;
        this.visibility = pVisibility;
    }

    /**
     * Loads the reported contents of a page in one batched query per content
     * kind, plus one more that dates the latest moderation action on each of
     * them. Agent notes have no author.
     *
     * @param content reports of the page
     * @return summary of every target that still exists, keyed by type and id
     */
    public Map<String, TargetSnapshot> resolveTargets(final List<ContentReportEntity> content) {
        final List<TargetRef> refs = content.stream()
                .map(report -> new TargetRef(report.getTargetType(), report.getTargetId()))
                .toList();
        final Map<String, TargetSnapshot> targets = loadSnapshots(refs, false);
        final Set<UUID> contentIds = refs.stream()
                .filter(ReportTargetSummaryService::isContent)
                .map(TargetRef::targetId)
                .collect(Collectors.toSet());
        return withLastModifications(targets, contentIds);
    }

    /**
     * Loads the author, excerpt and post id of arbitrary (type, id) pairs in one batched query per content
     * kind. It does not date the latest moderation action, so it costs no audit query. Pairs of a type that is
     * not reportable content are ignored, and so is content that was soft-deleted.
     *
     * @param refs targets to resolve
     * @return summary of every live target, keyed by {@link #targetKey(String, UUID)}
     */
    public Map<String, TargetSnapshot> resolveContent(final Collection<TargetRef> refs) {
        return loadSnapshots(refs, true);
    }

    // skipDeleted drops soft-deleted rows: the audit must not show content that no longer exists, the inbox does.
    private Map<String, TargetSnapshot> loadSnapshots(final Collection<TargetRef> refs,
                                                     final boolean skipDeleted) {
        final Set<UUID> postIds = new HashSet<>();
        final Set<UUID> answerIds = new HashSet<>();
        final Set<UUID> commentIds = new HashSet<>();
        final Set<UUID> noteIds = new HashSet<>();
        for (final TargetRef ref : refs) {
            if (isType(ref, ReportTargetType.POST)) {
                postIds.add(ref.targetId());
            } else if (isType(ref, ReportTargetType.ANSWER)) {
                answerIds.add(ref.targetId());
            } else if (isType(ref, ReportTargetType.COMMENT)) {
                commentIds.add(ref.targetId());
            } else if (isType(ref, ReportTargetType.AGENT_NOTE)) {
                noteIds.add(ref.targetId());
            }
        }

        final Map<String, TargetSnapshot> targets = new HashMap<>();
        posts.findAllById(postIds).stream()
                .filter(post -> !skipDeleted || !post.isDeleted())
                .forEach(post -> targets.put(
                targetKey(ReportTargetType.POST.name(), post.getId()),
                new TargetSnapshot(post.getAuthorUserId(),
                        excerptOf(post.getTitle(),
                                plainBody(post.getContentMarkdown(), post.getContentFormat())),
                        post.getId(),
                        PostVisibilityService.STATUS_HIDDEN.equals(post.getStatus()), null)));
        answers.findAllById(answerIds).stream()
                .filter(answer -> !skipDeleted || !answer.isDeleted())
                .forEach(answer -> targets.put(
                targetKey(ReportTargetType.ANSWER.name(), answer.getId()),
                new TargetSnapshot(answer.getAuthorUserId(),
                        excerptOf(plainBody(answer.getContentMarkdown(), answer.getContentFormat())),
                        answer.getPostId(), answer.isHidden(), null)));
        comments.findAllById(commentIds).stream()
                .filter(comment -> !skipDeleted || !comment.isDeleted())
                .forEach(comment -> targets.put(
                targetKey(ReportTargetType.COMMENT.name(), comment.getId()),
                new TargetSnapshot(comment.getAuthorUserId(),
                        excerptOf(plainBody(comment.getContentText(), comment.getContentFormat())),
                        comment.getPostId(), comment.isHidden(), null)));
        agentNotes.findAllById(noteIds).stream()
                .filter(note -> !skipDeleted || !note.isDeleted())
                .forEach(note -> targets.put(
                targetKey(ReportTargetType.AGENT_NOTE.name(), note.getId()),
                new TargetSnapshot(null, excerptOf(note.getReplyMarkdown()),
                        note.getPostId(), note.isHidden(), null)));
        return targets;
    }

    /**
     * Resolves the names a report shows: reporter,
     * reviewer and author of the reported content.
     *
     * @param reportList list of reports
     * @param targets target snapshots
     * @return map of author summaries by user id
     */
    public Map<UUID, AuthorSummary> resolveAuthors(final List<ContentReportEntity> reportList,
                                                   final Map<String, TargetSnapshot> targets) {
        final List<UUID> ids = new ArrayList<>();
        for (final ContentReportEntity report : reportList) {
            ids.add(report.getReporterUserId());
            if (report.getReviewedByUserId() != null) {
                ids.add(report.getReviewedByUserId());
            }
            final TargetSnapshot target = targets.get(targetKey(report.getTargetType(), report.getTargetId()));
            if (target != null && target.authorUserId() != null) {
                ids.add(target.authorUserId());
            }
        }
        return userDisplayNames.resolve(ids);
    }

    /**
     * Builds a report item response.
     *
     * @param report content report
     * @param target target snapshot
     * @param authors author summaries
     * @return report item response
     */
    public ReportItemResponse toItem(final ContentReportEntity report, final TargetSnapshot target,
                                     final Map<UUID, AuthorSummary> authors) {
        final AuthorSummary reporter = report.getReporterUserId() == null ? null : authors.get(report.getReporterUserId());
        final AuthorSummary reviewer = report.getReviewedByUserId() == null
                ? null : authors.get(report.getReviewedByUserId());
        final UUID targetAuthorId = target == null ? null : target.authorUserId();
        final AuthorSummary targetAuthor = targetAuthorId == null ? null : authors.get(targetAuthorId);
        final UUID targetPostId = target == null ? null : target.postId();
        return new ReportItemResponse(
                report.getId(),
                report.getCohortId(),
                report.getTargetType(),
                report.getTargetId(),
                targetPostId,
                report.getReason(),
                report.getDescription(),
                report.getStatus(),
                report.getReporterUserId(),
                reporter == null ? null : reporter.displayName(),
                reporter == null ? null : reporter.avatarUrl(),
                report.getCreatedAt(),
                report.getReviewedByUserId(),
                reviewer == null ? null : reviewer.displayName(),
                report.getReviewedAt(),
                report.getResolutionNotes(),
                target == null ? null : target.lastModifiedAt(),
                targetAuthorId,
                targetAuthor == null ? null : targetAuthor.displayName(),
                targetAuthor == null ? null : targetAuthor.avatarUrl(),
                target == null ? null : target.excerpt(),
                target == null ? null : target.hidden());
    }

    /**
     * Keeps the reports whose post the viewer can open, in the same order. A challenge resolution stays
     * closed to students until its release (D18), so its reports wait for a teacher. A report whose content
     * no longer exists stays.
     *
     * @param reports reports of the tray
     * @param targets snapshots of the reported content, keyed by type and id
     * @param viewer moderator, enriched with the effective cohort role
     * @return the reports the viewer may see
     */
    public List<ContentReportEntity> readableBy(final List<ContentReportEntity> reports,
                                                final Map<String, TargetSnapshot> targets,
                                                final UserIdentity viewer) {
        final Set<UUID> postIds = targets.values().stream()
                .map(TargetSnapshot::postId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        final Set<UUID> closed = postIds.isEmpty() ? Set.of() : posts.findAllById(postIds).stream()
                .filter(post -> !visibility.canViewPostThread(post, viewer))
                .map(PostEntity::getId)
                .collect(Collectors.toSet());
        return reports.stream()
                .filter(report -> {
                    final TargetSnapshot target = targets.get(
                            targetKey(report.getTargetType(), report.getTargetId()));
                    return target == null || !closed.contains(target.postId());
                })
                .toList();
    }

    /**
     * Builds a target key.
     *
     * @param targetType target type
     * @param targetId target id
     * @return target key
     */
    public static String targetKey(final String targetType, final UUID targetId) {
        return targetType + ":" + targetId;
    }

    private Map<String, TargetSnapshot> withLastModifications(final Map<String, TargetSnapshot> targets,
                                                              final Set<UUID> ids) {
        if (ids.isEmpty()) {
            return targets;
        }
        final Map<String, Instant> latest = new HashMap<>();
        auditLogs.findLastModifications(ids).forEach(row -> latest.put(
                targetKey(row.getTargetType(), row.getTargetId()), row.getLastModifiedAt()));
        targets.replaceAll((key, snapshot) -> snapshot.withLastModifiedAt(latest.get(key)));
        return targets;
    }

    private static boolean isContent(final TargetRef ref) {
        return Arrays.stream(ReportTargetType.values()).anyMatch(type -> isType(ref, type));
    }

    private static boolean isType(final TargetRef ref, final ReportTargetType type) {
        return type.name().equals(ref.targetType());
    }

    // Only HTML is converted; Markdown and text keep the raw cut they always had. The prefix bounds the
    // work and leaves at most one tag open, which the conversion drops.
    private static String plainBody(final String content, final String format) {
        if (content == null || !ContentFormat.isHtml(format)) {
            return content;
        }
        return HtmlText.toPlain(content.length() > HTML_PREFIX_LENGTH
                ? content.substring(0, HTML_PREFIX_LENGTH) : content);
    }

    private static String excerptOf(final String... parts) {
        final StringBuilder text = new StringBuilder();
        for (final String part : parts) {
            if (part != null && !part.isBlank()) {
                if (text.length() > 0) {
                    text.append(TITLE_BODY_SEPARATOR);
                }
                text.append(part.strip());
            }
        }
        final String flat = WHITESPACE.matcher(text).replaceAll(" ").strip();
        if (flat.isEmpty()) {
            return null;
        }
        return flat.length() <= EXCERPT_MAX_LENGTH
                ? flat
                : flat.substring(0, EXCERPT_MAX_LENGTH) + ELLIPSIS;
    }

    /**
     * Type and id of a piece of content to resolve.
     *
     * @param targetType content type, as stored (for example {@code ANSWER}); an unknown type resolves to nothing
     * @param targetId content identifier
     */
    public record TargetRef(String targetType, UUID targetId) {
    }

    /**
     * Author, excerpt, post id and hidden state of a reported target, resolved for display.
     *
     * @param authorUserId author user id
     * @param excerpt excerpt
     * @param postId post id
     * @param hidden whether moderation hides the target right now
     * @param lastModifiedAt instant of the latest moderation action on the target, or null when there is none
     */
    public record TargetSnapshot(UUID authorUserId, String excerpt, UUID postId, boolean hidden,
                                 Instant lastModifiedAt) {

        TargetSnapshot withLastModifiedAt(final Instant instant) {
            return new TargetSnapshot(authorUserId, excerpt, postId, hidden, instant);
        }
    }
}
