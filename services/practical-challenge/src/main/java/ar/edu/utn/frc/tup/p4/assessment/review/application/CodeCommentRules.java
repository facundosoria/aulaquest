package ar.edu.utn.frc.tup.p4.assessment.review.application;

import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.CodeReviewValidationException;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.FieldIssue;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The checks a code comment and a publication pass before anything is written.
 *
 * <p>Each rule names its field as it travels on the wire, so the answer's {@code errors[]} points
 * the professor at the value to fix. Lines are 1-based and a range may span at most
 * {@value #MAX_RANGE_LINES} lines of the submitted file.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
final class CodeCommentRules {

    /** Longest comment body accepted, after trimming. */
    static final int MAX_BODY_LENGTH = 5000;

    /** Longest replacement accepted for a range. */
    static final int MAX_SUGGESTION_LENGTH = 5000;

    /** Longest closing summary accepted. */
    static final int MAX_SUMMARY_LENGTH = 5000;

    /** Longest summary title accepted, after trimming. */
    static final int MAX_SUMMARY_TITLE_LENGTH = 120;

    /** Most comments a single summary may group. */
    static final int MAX_SUMMARY_COMMENTS = 50;

    /** Most lines one comment may cover. */
    static final int MAX_RANGE_LINES = 200;

    /** First line of a file. */
    static final int FIRST_LINE = 1;

    /** First version of a summary. */
    static final int FIRST_VERSION = 1;

    /** Line count used when the commented file is unknown, which skips the bounds check. */
    static final int UNKNOWN_LINE_COUNT = -1;

    /** Wire name of the path field. */
    static final String PATH = "path";

    /** Wire name of the first line field. */
    static final String START_LINE = "start_line";

    /** Wire name of the last line field. */
    static final String END_LINE = "end_line";

    /** Wire name of the body field. */
    static final String BODY = "body";

    /** Wire name of the suggestion field. */
    static final String SUGGESTION = "suggestion";

    /** Wire name of the summary field. */
    static final String SUMMARY = "summary";

    /** Wire name of the optimistic concurrency revision field. */
    static final String EXPECTED_REVISION = "expected_revision";

    /** Wire name of the summary title field. */
    static final String TITLE = "title";

    /** Wire name of the summary comment_ids field. */
    static final String COMMENT_IDS = "comment_ids";

    /** Wire name of the summary optimistic concurrency version field. */
    static final String EXPECTED_VERSION = "expected_version";

    /** Key of the limit in the field parameters. */
    private static final String MAX_KEY = "max";

    /** Key of the lower bound in the field parameters. */
    private static final String MIN_KEY = "min";

    private CodeCommentRules() {
    }

    /**
     * Checks the path of a new comment.
     * @param path the path the professor sent, possibly null
     * @param safe whether the configured policy allows the path
     * @param known whether the frozen submission contains the path
     * @return the rejected fields, empty when the path is valid
     */
    static List<FieldIssue> pathIssues(String path, boolean safe, boolean known) {
        List<FieldIssue> issues = new ArrayList<>();
        if (path == null || path.isBlank()) {
            issues.add(new FieldIssue(PATH, PracticalErrorCode.VALIDATION_REQUIRED, Map.of()));
        } else if (!safe || !known) {
            issues.add(new FieldIssue(PATH, PracticalErrorCode.VALIDATION_INVALID_VALUE, Map.of()));
        }
        return issues;
    }

    /**
     * Checks the commented line range against the file.
     * @param startLine the first line, possibly null
     * @param endLine the last line, possibly null
     * @param lineCount the lines of the file, or {@link #UNKNOWN_LINE_COUNT}
     * @return the rejected fields, empty when the range is valid
     */
    static List<FieldIssue> rangeIssues(Integer startLine, Integer endLine, int lineCount) {
        List<FieldIssue> issues = new ArrayList<>();
        if (startLine == null) {
            issues.add(new FieldIssue(START_LINE, PracticalErrorCode.VALIDATION_REQUIRED, Map.of()));
        }
        if (endLine == null) {
            issues.add(new FieldIssue(END_LINE, PracticalErrorCode.VALIDATION_REQUIRED, Map.of()));
        }
        if (!issues.isEmpty()) {
            return issues;
        }
        boolean bounded = lineCount != UNKNOWN_LINE_COUNT;
        if (startLine < FIRST_LINE || bounded && startLine > lineCount) {
            issues.add(new FieldIssue(START_LINE, PracticalErrorCode.VALIDATION_OUT_OF_RANGE, bounds(lineCount)));
        }
        if (endLine < startLine || bounded && endLine > lineCount) {
            issues.add(new FieldIssue(END_LINE, PracticalErrorCode.VALIDATION_OUT_OF_RANGE, bounds(lineCount)));
        }
        if (issues.isEmpty() && endLine - startLine + 1 > MAX_RANGE_LINES) {
            issues.add(new FieldIssue(END_LINE, PracticalErrorCode.VALIDATION_TOO_LONG,
                    Map.of(MAX_KEY, MAX_RANGE_LINES)));
        }
        return issues;
    }

    /**
     * Checks the body and the optional replacement. An empty replacement is valid: it removes the range.
     * @param body the trimmed body, possibly null
     * @param suggestion the replacement, possibly null
     * @return the rejected fields, empty when both are valid
     */
    static List<FieldIssue> textIssues(String body, String suggestion) {
        List<FieldIssue> issues = new ArrayList<>();
        if (body == null || body.isEmpty()) {
            issues.add(new FieldIssue(BODY, PracticalErrorCode.VALIDATION_REQUIRED, Map.of()));
        } else if (body.length() > MAX_BODY_LENGTH) {
            issues.add(new FieldIssue(BODY, PracticalErrorCode.VALIDATION_TOO_LONG, Map.of(MAX_KEY, MAX_BODY_LENGTH)));
        }
        if (suggestion != null && suggestion.length() > MAX_SUGGESTION_LENGTH) {
            issues.add(new FieldIssue(SUGGESTION, PracticalErrorCode.VALIDATION_TOO_LONG,
                    Map.of(MAX_KEY, MAX_SUGGESTION_LENGTH)));
        }
        return issues;
    }

    /**
     * Checks the closing summary of a publication.
     * @param summary the trimmed summary, or null
     * @return the rejected fields, empty when the summary is valid
     */
    static List<FieldIssue> summaryIssues(String summary) {
        List<FieldIssue> issues = new ArrayList<>();
        if (summary != null && summary.length() > MAX_SUMMARY_LENGTH) {
            issues.add(new FieldIssue(SUMMARY, PracticalErrorCode.VALIDATION_TOO_LONG,
                    Map.of(MAX_KEY, MAX_SUMMARY_LENGTH)));
        }
        return issues;
    }

    /**
     * Checks the optimistic concurrency revision supplied on a published comment change.
     * @param expectedRevision the supplied revision, possibly null
     * @return the rejected fields, empty when valid
     */
    static List<FieldIssue> expectedRevisionIssues(Integer expectedRevision) {
        List<FieldIssue> issues = new ArrayList<>();
        if (expectedRevision == null) {
            issues.add(new FieldIssue(EXPECTED_REVISION, PracticalErrorCode.VALIDATION_REQUIRED, Map.of()));
        } else if (expectedRevision < 0) {
            issues.add(new FieldIssue(EXPECTED_REVISION, PracticalErrorCode.VALIDATION_OUT_OF_RANGE,
                    Map.of(MIN_KEY, 0)));
        }
        return issues;
    }

    /**
     * Checks the title, body and comment_ids of a summary before checking database state.
     * @param title the trimmed title, or null
     * @param body the trimmed body, possibly null
     * @param commentIds the ordered comment identifiers, possibly null
     * @return the rejected fields, empty when valid
     */
    static List<FieldIssue> summaryGroupIssues(String title, String body, List<UUID> commentIds) {
        List<FieldIssue> issues = new ArrayList<>();
        if (title != null && title.length() > MAX_SUMMARY_TITLE_LENGTH) {
            issues.add(new FieldIssue(TITLE, PracticalErrorCode.VALIDATION_TOO_LONG,
                    Map.of(MAX_KEY, MAX_SUMMARY_TITLE_LENGTH)));
        }
        if (body == null || body.isEmpty()) {
            issues.add(new FieldIssue(BODY, PracticalErrorCode.VALIDATION_REQUIRED, Map.of()));
        } else if (body.length() > MAX_BODY_LENGTH) {
            issues.add(new FieldIssue(BODY, PracticalErrorCode.VALIDATION_TOO_LONG, Map.of(MAX_KEY, MAX_BODY_LENGTH)));
        }
        issues.addAll(commentIdsIssues(commentIds));
        return issues;
    }

    private static List<FieldIssue> commentIdsIssues(List<UUID> commentIds) {
        List<FieldIssue> issues = new ArrayList<>();
        if (commentIds == null || commentIds.isEmpty()) {
            issues.add(new FieldIssue(COMMENT_IDS, PracticalErrorCode.VALIDATION_REQUIRED, Map.of()));
            return issues;
        }
        if (commentIds.size() > MAX_SUMMARY_COMMENTS) {
            issues.add(new FieldIssue(COMMENT_IDS, PracticalErrorCode.VALIDATION_TOO_LONG,
                    Map.of(MAX_KEY, MAX_SUMMARY_COMMENTS)));
            return issues;
        }
        Set<UUID> seen = new HashSet<>();
        boolean hasNull = false;
        boolean hasDuplicate = false;
        for (UUID commentId : commentIds) {
            if (commentId == null) {
                hasNull = true;
            } else if (!seen.add(commentId)) {
                hasDuplicate = true;
            }
        }
        if (hasNull) {
            issues.add(new FieldIssue(COMMENT_IDS, PracticalErrorCode.VALIDATION_INVALID_VALUE, Map.of()));
        }
        if (hasDuplicate) {
            issues.add(new FieldIssue(COMMENT_IDS, PracticalErrorCode.VALIDATION_DUPLICATE, Map.of()));
        }
        return issues;
    }

    /**
     * Checks the optimistic concurrency version supplied on a summary mutation.
     * @param expectedVersion the supplied version, possibly null
     * @return the rejected fields, empty when valid
     */
    static List<FieldIssue> expectedVersionIssues(Integer expectedVersion) {
        List<FieldIssue> issues = new ArrayList<>();
        if (expectedVersion == null) {
            issues.add(new FieldIssue(EXPECTED_VERSION, PracticalErrorCode.VALIDATION_REQUIRED, Map.of()));
        } else if (expectedVersion < FIRST_VERSION) {
            issues.add(new FieldIssue(EXPECTED_VERSION, PracticalErrorCode.VALIDATION_OUT_OF_RANGE,
                    Map.of(MIN_KEY, FIRST_VERSION)));
        }
        return issues;
    }

    /**
     * Throws when any rule failed, listing every rejected field.
     * @param issues the rejected fields
     */
    static void ensureValid(List<FieldIssue> issues) {
        if (!issues.isEmpty()) {
            throw new CodeReviewValidationException(issues);
        }
    }

    /**
     * Counts the lines a text file has, the way an editor shows them.
     * @param content the file text
     * @return the number of lines, zero for an empty file
     */
    static int lineCount(String content) {
        if (content.isEmpty()) {
            return 0;
        }
        int newlines = (int) content.chars().filter(character -> character == '\n').count();
        return content.endsWith("\n") ? newlines : newlines + 1;
    }

    private static Map<String, Object> bounds(int lineCount) {
        return lineCount == UNKNOWN_LINE_COUNT
                ? Map.of(MIN_KEY, FIRST_LINE)
                : Map.of(MIN_KEY, FIRST_LINE, MAX_KEY, lineCount);
    }
}
