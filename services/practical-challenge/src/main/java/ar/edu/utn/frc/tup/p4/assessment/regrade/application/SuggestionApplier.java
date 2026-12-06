package ar.edu.utn.frc.tup.p4.assessment.regrade.application;

import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.exception.RegradeConflictException;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.CodeComment;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Applies the suggestions of one published review to a copy of the frozen submission.
 *
 * <p>Each suggestion replaces the lines {@code startLine..endLine} (1-based, both inclusive) of its
 * file with the suggested text; an empty suggestion removes those lines. Suggestions of the same
 * file are applied from the bottom up so that the line numbers of the others stay valid. The line
 * ending and the final newline of every file are kept. The input list is not changed.
 */
@SuppressWarnings("PMD.CommentSize")
public final class SuggestionApplier {

    /** Message of a request without suggestions to apply. */
    public static final String NOTHING_TO_REGRADE = "The review has no suggestions to apply: nothing to regrade.";

    /** Line ending of a file that uses CRLF. */
    private static final String CRLF = "\r\n";

    /** Line ending of a file that uses LF. */
    private static final String LF = "\n";

    /** Carriage return that closes a CRLF line. */
    private static final char CARRIAGE_RETURN = '\r';

    /** Line feed that closes every line. */
    private static final char LINE_FEED = '\n';

    /**
     * Utility class: no instances.
     */
    private SuggestionApplier() {
    }

    /**
     * Applies the suggestions of a review to the files of the frozen submission.
     * @param files the files of the frozen submission, untouched
     * @param comments the comments of one published review; only those with a suggestion count
     * @return a new list with the same files, the suggested ones rewritten
     * @throws RegradeConflictException if there is no suggestion, a path is not in the submission,
     *     two suggestions of a file overlap, or a range goes past the end of its file
     */
    public static List<SourceFile> apply(List<SourceFile> files, List<CodeComment> comments) {
        List<CodeComment> suggested = comments.stream().filter(comment -> comment.suggestion() != null).toList();
        if (suggested.isEmpty()) {
            throw new RegradeConflictException(NOTHING_TO_REGRADE);
        }
        Map<String, List<CodeComment>> byPath = suggested.stream().collect(
                Collectors.groupingBy(CodeComment::path, LinkedHashMap::new, Collectors.toList()));
        List<SourceFile> result = new ArrayList<>(files);
        for (Map.Entry<String, List<CodeComment>> entry : byPath.entrySet()) {
            int index = indexOf(files, entry.getKey());
            SourceFile original = files.get(index);
            result.set(index, SourceFile.builder().path(original.getPath())
                    .content(rewrite(original.getContent(), entry.getValue())).build());
        }
        return List.copyOf(result);
    }

    private static int indexOf(List<SourceFile> files, String path) {
        for (int index = 0; index < files.size(); index++) {
            if (files.get(index).getPath().equals(path)) {
                return index;
            }
        }
        throw new RegradeConflictException("The file " + path + " is no longer part of the submission.");
    }

    private static String rewrite(String content, List<CodeComment> suggestions) {
        String lineEnding = content.contains(CRLF) ? CRLF : LF;
        boolean finalNewline = content.endsWith(LF);
        List<String> lines = splitLines(content);
        List<CodeComment> ordered = suggestions.stream()
                .sorted(Comparator.comparingInt(CodeComment::startLine).thenComparingInt(CodeComment::endLine))
                .toList();
        checkRanges(ordered, lines.size());
        for (int position = ordered.size() - 1; position >= 0; position--) {
            CodeComment suggestion = ordered.get(position);
            List<String> replacement = splitSuggestion(suggestion.suggestion());
            lines.subList(suggestion.startLine() - 1, suggestion.endLine()).clear();
            lines.addAll(suggestion.startLine() - 1, replacement);
        }
        if (lines.isEmpty()) {
            return "";
        }
        return String.join(lineEnding, lines) + (finalNewline ? lineEnding : "");
    }

    private static void checkRanges(List<CodeComment> ordered, int lineCount) {
        for (int position = 0; position < ordered.size(); position++) {
            CodeComment current = ordered.get(position);
            if (current.endLine() > lineCount) {
                throw new RegradeConflictException("The comment " + current.commentId()
                        + " points past the end of " + current.path() + ": the submission has changed.");
            }
            if (position > 0 && current.startLine() <= ordered.get(position - 1).endLine()) {
                CodeComment previous = ordered.get(position - 1);
                throw new RegradeConflictException("The comments " + previous.commentId() + " and "
                        + current.commentId() + " overlap on " + current.path() + ".");
            }
        }
    }

    private static List<String> splitLines(String content) {
        List<String> lines = new ArrayList<>();
        if (content.isEmpty()) {
            return lines;
        }
        String[] parts = content.split(String.valueOf(LINE_FEED), -1);
        int count = content.endsWith(String.valueOf(LINE_FEED)) ? parts.length - 1 : parts.length;
        for (int index = 0; index < count; index++) {
            lines.add(withoutCarriageReturn(parts[index]));
        }
        return lines;
    }

    private static List<String> splitSuggestion(String suggestion) {
        if (suggestion.isEmpty()) {
            return List.of();
        }
        return splitLines(suggestion.replace(CRLF, LF));
    }

    private static String withoutCarriageReturn(String line) {
        return line.endsWith(String.valueOf(CARRIAGE_RETURN))
                ? line.substring(0, line.length() - 1) : line;
    }
}
