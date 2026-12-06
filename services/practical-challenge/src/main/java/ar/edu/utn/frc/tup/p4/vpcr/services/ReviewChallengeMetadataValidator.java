package ar.edu.utn.frc.tup.p4.vpcr.services;

import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewChallengeRequest;

import java.util.List;
import java.util.Set;

/** Validates challenge and pull-request metadata for VPCR authoring. */
final class ReviewChallengeMetadataValidator {
    /** Required validation message. */
    private static final String REQUIRED = "is required";
    /** Maximum length of a title column. */
    private static final int TITLE_LENGTH = 255;
    /** Maximum length of a short catalog field. */
    private static final int SHORT_LENGTH = 16;
    /** Maximum length of a language token. */
    private static final int LANGUAGE_LENGTH = 32;
    /** Pull-request state field name. */
    private static final String PR_STATE_FIELD = "pull_request.state";
    /** Accepted pull-request states. */
    private final Set<String> acceptedStates;

    ReviewChallengeMetadataValidator(Set<String> states) {
        this.acceptedStates = Set.copyOf(states);
    }

    void validate(ReviewChallengeRequest request, boolean complete,
            List<ReviewChallengeValidationProblem> problems) {
        validateTitle(problems, "title", request.getTitle(), complete);
        if (complete) {
            require(problems, "statement", request.getStatement());
        }
        validatePullRequest(request.getPullRequest(), complete, problems);
        validateLanguage(problems, request.getLanguage(), complete);
    }

    private void validatePullRequest(ReviewChallengeRequest.PullRequest pullRequest, boolean complete,
            List<ReviewChallengeValidationProblem> problems) {
        if (pullRequest == null) {
            if (complete) {
                problems.add(problem("pull_request", REQUIRED));
            }
            return;
        }
        // The number and the author are optional: publication fills them.
        if (pullRequest.getNumber() != null && pullRequest.getNumber() < 0) {
            problems.add(problem("pull_request.number", "must be a non-negative number"));
        }
        validateTitle(problems, "pull_request.title", pullRequest.getTitle(), complete);
        if (complete) {
            require(problems, "pull_request.description", pullRequest.getDescription());
        }
        validateLength(problems, "pull_request.author", pullRequest.getAuthor(), TITLE_LENGTH);
        validateState(problems, pullRequest.getState(), complete);
        validateTitle(problems, "pull_request.head_branch", pullRequest.getHeadBranch(), complete);
        validateTitle(problems, "pull_request.base_branch", pullRequest.getBaseBranch(), complete);
        if (!blank(pullRequest.getHeadBranch()) && !blank(pullRequest.getBaseBranch())
                && pullRequest.getHeadBranch().equals(pullRequest.getBaseBranch())) {
            problems.add(problem("pull_request", "head_branch and base_branch must differ"));
        }
    }

    private void validateTitle(List<ReviewChallengeValidationProblem> problems, String field, String value,
            boolean complete) {
        if (complete) {
            require(problems, field, value);
        }
        validateLength(problems, field, value, TITLE_LENGTH);
    }

    private void validateState(List<ReviewChallengeValidationProblem> problems, String state, boolean complete) {
        if (complete) {
            require(problems, PR_STATE_FIELD, state);
        }
        if (state == null) {
            return;
        }
        if (state.isBlank()) {
            if (!complete) {
                problems.add(problem(PR_STATE_FIELD, "has an unsupported value"));
            }
            return;
        }
        validateLength(problems, PR_STATE_FIELD, state, SHORT_LENGTH);
        if (!acceptedStates.contains(state)) {
            problems.add(problem(PR_STATE_FIELD, "has an unsupported value"));
        }
    }

    private void validateLanguage(List<ReviewChallengeValidationProblem> problems, String language,
            boolean complete) {
        if ((complete || language != null) && !VpcrLanguages.accepts(language)) {
            problems.add(problem("language", "must be one of " + VpcrLanguages.acceptedDescription()));
        }
        validateLength(problems, "language", language, LANGUAGE_LENGTH);
    }

    private void validateLength(List<ReviewChallengeValidationProblem> problems, String field, String value,
            int maximum) {
        if (value != null && value.length() > maximum) {
            problems.add(problem(field, "must contain at most " + maximum + " characters"));
        }
    }

    private void require(List<ReviewChallengeValidationProblem> problems, String field, String value) {
        if (blank(value)) {
            problems.add(problem(field, REQUIRED));
        }
    }

    private boolean blank(String value) {
        return value == null || value.isBlank();
    }

    private ReviewChallengeValidationProblem problem(String field, String message) {
        return new ReviewChallengeValidationProblem(null, field, message);
    }
}
