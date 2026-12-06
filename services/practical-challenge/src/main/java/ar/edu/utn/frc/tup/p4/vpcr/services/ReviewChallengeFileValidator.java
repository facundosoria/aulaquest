package ar.edu.utn.frc.tup.p4.vpcr.services;

import ar.edu.utn.frc.tup.p4.vpcr.diff.ReviewDiffService;
import ar.edu.utn.frc.tup.p4.vpcr.diff.ReviewDiffLimits;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewChallengeRequest;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Validates and normalizes VPCR source-file inputs. */
final class ReviewChallengeFileValidator {
    /** Maximum number of files. */
    private static final int MAX_FILES = ReviewDiffLimits.MAX_FILES;
    /** Maximum UTF-8 file size. */
    private static final int MAX_FILE_BYTES = ReviewDiffLimits.MAX_BYTES;
    /** Maximum input lines per file. */
    private static final int MAX_FILE_LINES = ReviewDiffLimits.MAX_LINES;
    /** Maximum repository-relative path length. */
    private static final int MAX_PATH_LENGTH = 512;
    /** Required validation message. */
    private static final String REQUIRED = "is required";
    /** File field prefix. */
    private static final String FILE_FIELD_PREFIX = "files[";
    /** File collection field name. */
    private static final String FILES_FIELD = "files";
    /** Path validator. */
    private final ReviewDiffService diffService;

    ReviewChallengeFileValidator(ReviewDiffService diffRules) {
        this.diffService = diffRules;
    }

    ReviewChallengeValidationResult validate(ReviewChallengeRequest request, boolean requireDifference) {
        return validate(request, requireDifference, true);
    }

    ReviewChallengeValidationResult validate(ReviewChallengeRequest request, boolean requireDifference,
            boolean requireFiles) {
        List<ReviewChallengeValidationProblem> problems = new ArrayList<>();
        List<ReviewChallengeValidationProblem> warnings = new ArrayList<>();
        if (request != null && request.getFiles() != null && request.getFiles().size() > MAX_FILES) {
            problems.add(problem(null, FILES_FIELD, "must contain at most " + MAX_FILES + " files"));
        }
        List<IndexedFile> files = indexedFiles(request, problems);
        if (requireFiles && files.isEmpty()) {
            problems.add(problem(null, FILES_FIELD, "must contain at least one file"));
        }
        boolean changed = false;
        String language = request != null ? request.getLanguage() : null;
        for (IndexedFile indexed : files) {
            ReviewChallengeRequest.FileInput file = indexed.file();
            validateFile(file, indexed.index(), language, problems, warnings);
            changed |= !sameContent(file.getOriginalContent(), file.getModifiedContent());
        }
        if (requireDifference && !changed) {
            problems.add(problem(null, FILES_FIELD, "at least one file must contain changes"));
        }
        return new ReviewChallengeValidationResult(problems, warnings);
    }

    Map<String, ReviewChallengeRequest.FileInput> normalizedFiles(ReviewChallengeRequest request) {
        Map<String, ReviewChallengeRequest.FileInput> files = new LinkedHashMap<>();
        for (IndexedFile indexed : indexedFiles(request, new ArrayList<>())) {
            files.put(indexed.file().getPath(), indexed.file());
        }
        return files;
    }

    private List<IndexedFile> indexedFiles(ReviewChallengeRequest request,
            List<ReviewChallengeValidationProblem> problems) {
        List<IndexedFile> files = new ArrayList<>();
        if (request == null || request.getFiles() == null) {
            return files;
        }
        Set<String> paths = new HashSet<>();
        for (int index = 0; index < request.getFiles().size(); index++) {
            ReviewChallengeRequest.FileInput file = request.getFiles().get(index);
            String field = FILE_FIELD_PREFIX + index + "].path";
            if (file == null || file.getPath() == null) {
                problems.add(problem(index, field, REQUIRED));
            } else if (!paths.add(file.getPath())) {
                problems.add(problem(index, field, "must be unique"));
            } else {
                files.add(new IndexedFile(index, file));
            }
        }
        return files;
    }

    private void validateFile(ReviewChallengeRequest.FileInput file, int index, String language,
            List<ReviewChallengeValidationProblem> problems,
            List<ReviewChallengeValidationProblem> warnings) {
        String field = FILE_FIELD_PREFIX + index + "]";
        try {
            diffService.safePath(file.getPath());
        } catch (IllegalArgumentException exception) {
            problems.add(problem(index, field + ".path", "is not a safe relative path"));
        }
        if (file.getPath() != null && file.getPath().length() > MAX_PATH_LENGTH) {
            problems.add(problem(index, field + ".path", "must contain at most " + MAX_PATH_LENGTH
                    + " characters"));
        }
        if (file.getPath() != null && language != null
                && !VpcrLanguages.hasSupportedExtension(VpcrLanguages.parse(language).orElse(null),
                        file.getPath())) {
            problems.add(problem(index, field + ".path",
                    "must use an extension supported by " + language));
        }
        if (file.getOriginalContent() == null && file.getModifiedContent() == null) {
            problems.add(problem(index, field, "original_content and modified_content cannot both be null"));
        }
        validateText(file.getOriginalContent(), index, "original_content", problems);
        validateText(file.getModifiedContent(), index, "modified_content", problems);
        if (sameContent(file.getOriginalContent(), file.getModifiedContent())) {
            warnings.add(problem(index, field, "file has no changes"));
        }
    }

    private void validateText(String text, int index, String field,
            List<ReviewChallengeValidationProblem> problems) {
        if (text != null && text.getBytes(StandardCharsets.UTF_8).length > MAX_FILE_BYTES) {
            problems.add(problem(index, FILE_FIELD_PREFIX + index + "]." + field,
                    "exceeds " + MAX_FILE_BYTES + " UTF-8 bytes"));
        }
        if (text != null && normalizedLineCount(text) > MAX_FILE_LINES) {
            problems.add(problem(index, FILE_FIELD_PREFIX + index + "]." + field,
                    "exceeds " + MAX_FILE_LINES + " lines"));
        }
    }

    private int normalizedLineCount(String text) {
        String normalized = text.replace("\r\n", "\n").replace('\r', '\n');
        if (normalized.isEmpty()) {
            return 0;
        }
        int count = normalized.split("\n", -1).length;
        return normalized.endsWith("\n") ? count - 1 : count;
    }

    private boolean sameContent(String original, String modified) {
        return java.util.Objects.equals(normalizeLineEndings(original), normalizeLineEndings(modified));
    }

    private String normalizeLineEndings(String text) {
        return text == null ? null : text.replace("\r\n", "\n").replace('\r', '\n');
    }

    private ReviewChallengeValidationProblem problem(Integer index, String field, String message) {
        return new ReviewChallengeValidationProblem(index, field, message);
    }

    /**
     * A normalized file together with the index of the request element it came from.
     * @param index original files[] index
     * @param file normalized file input
     */
    private record IndexedFile(int index, ReviewChallengeRequest.FileInput file) { }
}
