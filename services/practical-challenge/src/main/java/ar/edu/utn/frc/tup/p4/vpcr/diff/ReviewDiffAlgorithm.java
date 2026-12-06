package ar.edu.utn.frc.tup.p4.vpcr.diff;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/** Internal implementation of the structured unified-diff algorithm. */
final class ReviewDiffAlgorithm {
    /** Number of context lines in each hunk. */
    private static final int DEFAULT_CONTEXT = 3;
    /** Number of context lines. */
    private final int context;
    /** Hunk builder. */
    private final ReviewDiffHunkBuilder hunkBuilder;

    ReviewDiffAlgorithm() {
        this.context = DEFAULT_CONTEXT;
        this.hunkBuilder = new ReviewDiffHunkBuilder(context);
    }

    FileDiff diff(DiffInput input) {
        Objects.requireNonNull(input, "input");
        String path = ReviewDiffService.safePath(input.path());
        if (input.original() == null && input.modified() == null) {
            throw new IllegalArgumentException("original and modified cannot both be null");
        }
        String oldText = normalize(input.original());
        String newText = normalize(input.modified());
        List<String> oldLines = lines(oldText);
        List<String> newLines = lines(newText);
        validateText(oldText, oldLines, "original");
        validateText(newText, newLines, "modified");
        DiffStatus status = status(input, oldText, newText);
        List<String> warnings = warnings(input, oldLines, newLines);
        List<Hunk> hunks = status == DiffStatus.UNCHANGED ? List.of()
                : hunkBuilder.build(oldLines, newLines, hasFinalNewline(input.original()),
                        hasFinalNewline(input.modified()));
        return new FileDiff(path, status, hunks, warnings, oldLines.size(), newLines.size());
    }

    List<FileDiff> diff(List<DiffInput> inputs) {
        Objects.requireNonNull(inputs, "inputs");
        if (inputs.size() > ReviewDiffService.MAX_FILES) {
            throw new IllegalArgumentException("at most 10 files are supported");
        }
        List<FileDiff> result = new ArrayList<>();
        for (DiffInput input : inputs) {
            result.add(diff(input));
        }
        result.sort(Comparator.comparing(FileDiff::path));
        rejectDuplicatePaths(result);
        return List.copyOf(result);
    }

    private DiffStatus status(DiffInput input, String oldText, String newText) {
        if (input.original() == null) {
            return DiffStatus.ADDED;
        }
        if (input.modified() == null) {
            return DiffStatus.DELETED;
        }
        return oldText.equals(newText) ? DiffStatus.UNCHANGED : DiffStatus.MODIFIED;
    }

    private List<String> warnings(DiffInput input, List<String> oldLines, List<String> newLines) {
        List<String> result = new ArrayList<>();
        if (!hasFinalNewline(input.original()) && !oldLines.isEmpty()) {
            result.add("original_has_no_final_newline");
        }
        if (!hasFinalNewline(input.modified()) && !newLines.isEmpty()) {
            result.add("modified_has_no_final_newline");
        }
        return result;
    }

    private void rejectDuplicatePaths(List<FileDiff> result) {
        for (int index = 1; index < result.size(); index++) {
            if (result.get(index - 1).path().equals(result.get(index).path())) {
                throw new IllegalArgumentException("duplicate path");
            }
        }
    }

    private static String normalize(String text) {
        return text == null ? "" : text.replace("\r\n", "\n").replace('\r', '\n');
    }

    private static boolean hasFinalNewline(String text) {
        return text != null && text.endsWith("\n");
    }

    private static List<String> lines(String text) {
        if (text.isEmpty()) {
            return List.of();
        }
        String body = hasFinalNewline(text) ? text.substring(0, text.length() - 1) : text;
        return List.of(body.split("\n", -1));
    }

    private static void validateText(String text, List<String> lines, String side) {
        if (text.getBytes(StandardCharsets.UTF_8).length > ReviewDiffService.MAX_BYTES) {
            throw new IllegalArgumentException(side + " exceeds 128 KiB");
        }
        if (lines.size() > ReviewDiffService.MAX_LINES) {
            throw new IllegalArgumentException(side + " exceeds 1000 lines");
        }
    }

}
