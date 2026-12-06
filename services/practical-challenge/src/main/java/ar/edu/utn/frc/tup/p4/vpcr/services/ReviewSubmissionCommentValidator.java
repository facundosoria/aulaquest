package ar.edu.utn.frc.tup.p4.vpcr.services;

import ar.edu.utn.frc.tup.p4.vpcr.diff.DiffLineType;
import ar.edu.utn.frc.tup.p4.vpcr.diff.FileDiff;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewCommentInput;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Validates the target-specific rules of one VPCR review comment. */
@SuppressWarnings("PMD.GodClass")
final class ReviewSubmissionCommentValidator {
    /** Maximum comment length. */
    private static final int COMMENT_LENGTH = 2000;
    /** Maximum file path length. */
    private static final int FILE_PATH_LENGTH = 512;
    /** First valid one-based line. */
    private static final int FIRST_LINE = 1;
    /** Allowed severities. */
    private static final Set<String> SEVERITIES = Set.of("BLOCKER", "MAJOR", "MINOR", "SUGGESTION");
    /** Allowed file sides. */
    private static final Set<String> SIDES = Set.of("OLD", "NEW");
    /** Allowed pull-request parts. */
    private static final Set<String> PR_PARTS = Set.of("TITLE", "DESCRIPTION", "BRANCH", "GENERAL");
    /** Allowed branch roles. */
    private static final Set<String> BRANCH_ROLES = Set.of("SOURCE", "TARGET");
    /** Required validation message. */
    private static final String REQUIRED = "is required";
    /** File-path field suffix. */
    private static final String FILE_PATH_FIELD = ".file_path";
    /** PR-message null-field message. */
    private static final String PR_MESSAGE_NULL = "must be null for PR_MESSAGE comments";
    /** Original diff side. */
    private static final String OLD_SIDE = "OLD";
    /** Branch pull-request part. */
    private static final String BRANCH_PART = "BRANCH";
    /** Branch role field name. */
    private static final String BRANCH_ROLE_FIELD = ".branch_role";
    /** File target value. */
    private final String fileTarget;

    ReviewSubmissionCommentValidator(String target) {
        this.fileTarget = target;
    }

    void validate(ReviewCommentInput comment, int index, Map<String, FileDiff> files,
            List<ReviewChallengeValidationProblem> problems) {
        String field = "comments[" + index + "]";
        if (comment == null) {
            problems.add(problem(index, field, REQUIRED));
            return;
        }
        validateText(comment, index, field, problems);
        String target = defaultTarget(comment.getTargetType());
        if (!fileTarget.equals(target) && !"PR_MESSAGE".equals(target)) {
            problems.add(problem(index, field + ".target_type", "must be FILE or PR_MESSAGE"));
            return;
        }
        if (comment.getSeverity() == null) {
            problems.add(problem(index, field + ".severity", REQUIRED));
            return;
        } else if (!SEVERITIES.contains(comment.getSeverity())) {
            problems.add(problem(index, field + ".severity", "is invalid"));
        }
        if (fileTarget.equals(target)) {
            validateFileComment(comment, index, field, files, problems);
        } else {
            validatePrComment(comment, index, field, problems);
        }
    }

    String defaultTarget(String targetType) {
        return targetType == null ? fileTarget : targetType;
    }

    private void validateText(ReviewCommentInput comment, int index, String field,
            List<ReviewChallengeValidationProblem> problems) {
        if (comment.getBody() == null || comment.getBody().isBlank()) {
            problems.add(problem(index, field + ".body", REQUIRED));
        } else if (comment.getBody().length() > COMMENT_LENGTH) {
            problems.add(problem(index, field + ".body", "must contain at most 2000 characters"));
        }
        if (comment.getSuggestedFix() != null && comment.getSuggestedFix().length() > COMMENT_LENGTH) {
            problems.add(problem(index, field + ".suggested_fix", "must contain at most 2000 characters"));
        }
        if (comment.getFilePath() != null && comment.getFilePath().length() > FILE_PATH_LENGTH) {
            problems.add(problem(index, field + FILE_PATH_FIELD, "must contain at most 512 characters"));
        }
    }

    @SuppressWarnings("PMD.CognitiveComplexity")
    private void validateFileComment(ReviewCommentInput comment, int index, String field,
            Map<String, FileDiff> files, List<ReviewChallengeValidationProblem> problems) {
        boolean validPath = comment.getFilePath() != null && !comment.getFilePath().isBlank()
                && !comment.getFilePath().contains("..") && comment.getFilePath().length() <= FILE_PATH_LENGTH;
        boolean validStart = comment.getStartLine() != null && comment.getStartLine() >= 1;
        boolean validEnd = comment.getEndLine() != null && comment.getStartLine() != null
                && comment.getEndLine() >= comment.getStartLine();
        boolean validSide = comment.getSide() != null && SIDES.contains(comment.getSide());
        if (!validPath) {
            problems.add(problem(index, field + FILE_PATH_FIELD, "must be a safe relative path"));
        }
        if (comment.getStartLine() == null) {
            problems.add(problem(index, field + ".start_line", REQUIRED));
        } else if (comment.getStartLine() < FIRST_LINE) {
            problems.add(problem(index, field + ".start_line", "must be positive"));
        }
        if (comment.getEndLine() == null) {
            problems.add(problem(index, field + ".end_line", REQUIRED));
        } else if (!validEnd) {
            problems.add(problem(index, field + ".end_line", "must be greater than or equal to start_line"));
        }
        if (comment.getSide() == null) {
            problems.add(problem(index, field + ".side", REQUIRED));
        } else if (!validSide) {
            problems.add(problem(index, field + ".side", "must be OLD or NEW"));
        }
        if (comment.getPrPart() != null) {
            problems.add(problem(index, field + ".pr_part", "must be null for FILE comments"));
        }
        if (comment.getBranchRole() != null) {
            problems.add(problem(index, field + BRANCH_ROLE_FIELD, "must be null for FILE comments"));
        }
        if (validPath && validStart && validEnd && validSide) {
            FileDiff file = files.get(comment.getFilePath());
            if (file == null) {
                problems.add(problem(index, field + FILE_PATH_FIELD, "must reference a file in the diff"));
            } else if (!hasAnchorEndpoints(file, OLD_SIDE.equals(comment.getSide()), comment.getStartLine(),
                    comment.getEndLine())) {
                problems.add(problem(index, field + ".anchors", "must reference lines present in the diff"));
            }
        }
    }

    private void validatePrComment(ReviewCommentInput comment, int index, String field,
            List<ReviewChallengeValidationProblem> problems) {
        if (comment.getPrPart() == null) {
            problems.add(problem(index, field + ".pr_part", REQUIRED));
        } else if (!PR_PARTS.contains(comment.getPrPart())) {
            problems.add(problem(index, field + ".pr_part", "is invalid"));
        }
        if (comment.getFilePath() != null) {
            problems.add(problem(index, field + FILE_PATH_FIELD, PR_MESSAGE_NULL));
        }
        if (comment.getStartLine() != null) {
            problems.add(problem(index, field + ".start_line", PR_MESSAGE_NULL));
        }
        if (comment.getEndLine() != null) {
            problems.add(problem(index, field + ".end_line", PR_MESSAGE_NULL));
        }
        if (comment.getSide() != null) {
            problems.add(problem(index, field + ".side", PR_MESSAGE_NULL));
        }
        if (BRANCH_PART.equals(comment.getPrPart())) {
            if (comment.getBranchRole() == null) {
                problems.add(problem(index, field + BRANCH_ROLE_FIELD, REQUIRED));
            } else if (!BRANCH_ROLES.contains(comment.getBranchRole())) {
                problems.add(problem(index, field + BRANCH_ROLE_FIELD, "must be SOURCE or TARGET for BRANCH"));
            }
        } else if (comment.getBranchRole() != null) {
            problems.add(problem(index, field + BRANCH_ROLE_FIELD, "must be null unless pr_part is BRANCH"));
        }
    }

    private boolean hasAnchorEndpoints(FileDiff file, boolean oldSide, int start, int end) {
        Set<Integer> available = new HashSet<>();
        file.hunks().forEach(hunk -> hunk.lines().forEach(line -> {
            Integer number = oldSide ? line.oldLine() : line.newLine();
            if (number != null && (oldSide ? line.type() != DiffLineType.ADD : line.type() != DiffLineType.DELETE)) {
                available.add(number);
            }
        }));
        return available.contains(start) && available.contains(end);
    }

    private ReviewChallengeValidationProblem problem(int index, String field, String message) {
        return new ReviewChallengeValidationProblem(index, field, message);
    }
}
