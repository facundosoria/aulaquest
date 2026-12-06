package ar.edu.utn.frc.tup.p4.vpcr.services;

import ar.edu.utn.frc.tup.p4.vpcr.diff.FileDiff;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewChallengeRequest;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewContentVersionEntity;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewExpectedFindingAnchorEntity;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewExpectedFindingEntity;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Validates expected-finding rules independently from persistence. */
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass", "PMD.AvoidDuplicateLiterals",
    "PMD.AvoidInstantiatingObjectsInLoops"})
final class ReviewExpectedFindingValidator {
    /** Required field message. */
    private static final String REQUIRED = "is required";
    /** Maximum length message prefix. */
    private static final String MAX_LENGTH_PREFIX = "must contain at most ";
    /** Maximum length message suffix. */
    private static final String CHARACTERS_SUFFIX = " characters";
    /** Accepted finding severities. */
    private static final Set<String> SEVERITIES = Set.of("BLOCKER", "MAJOR", "MINOR", "SUGGESTION");
    /** Accepted diff sides. */
    private static final Set<String> SIDES = Set.of("OLD", "NEW");
    /** Maximum expected-finding title length. */
    private static final int TITLE_LENGTH = 255;
    /** Maximum expected-finding path length. */
    private static final int PATH_LENGTH = 512;
    /** Maximum persisted identity length. */
    private static final int IDENTITY_LENGTH = 100;
    /** D36 diff-hash format. */
    private static final Pattern DIFF_HASH = Pattern.compile("vpcr-diff-v1:sha256:[0-9a-f]{64}");
    /** D36 anchor-fingerprint format. */
    private static final Pattern FINGERPRINT = Pattern.compile("vpcr-anchor-v1:sha256:[0-9a-f]{64}");
    /** D36 identity calculator. */
    private final ReviewAnchorIdentitySupport identity;

    /** Creates the validator.
     * @param anchorIdentity D36 identity calculator
     */
    ReviewExpectedFindingValidator(ReviewAnchorIdentitySupport anchorIdentity) {
        identity = anchorIdentity;
    }

    /** Validates request findings and their anchors.
     * @param inputs expected findings
     * @param files current diff files
     * @param diffHash current diff hash
     * @param requireValidFinding whether at least one valid finding is required
     * @return structured validation problems
     */
    List<ReviewChallengeValidationProblem> validate(List<ReviewChallengeRequest.ExpectedFindingInput> inputs,
            Map<String, FileDiff> files, String diffHash, boolean requireValidFinding) {
        List<ReviewChallengeValidationProblem> problems = new ArrayList<>();
        Set<String> keys = new HashSet<>();
        boolean validFinding = false;
        for (int index = 0; index < inputs.size(); index++) {
            boolean valid = validateFinding(inputs.get(index), index, files, diffHash, keys, problems);
            validFinding |= valid;
        }
        if (requireValidFinding && !validFinding) {
            problems.add(problem(null, "expected_findings",
                    "at least one finding with non-stale anchors is required"));
        }
        return problems;
    }

    /** Validates persisted findings before publication.
     * @param version version to publish
     * @param files current diff files
     * @param diffHash current diff hash
     * @return structured validation problems
     */
    List<ReviewChallengeValidationProblem> validatePersisted(ReviewContentVersionEntity version,
            Map<String, FileDiff> files, String diffHash) {
        return validatePersisted(version, files, diffHash, true);
    }

    /** Validates persisted findings, optionally requiring at least one valid finding.
     * @param version version to validate
     * @param files current diff files
     * @param diffHash current diff hash
     * @param requireValidFinding whether the minimum-finding rule applies
     * @return structured validation problems
     */
    List<ReviewChallengeValidationProblem> validatePersisted(ReviewContentVersionEntity version,
            Map<String, FileDiff> files, String diffHash, boolean requireValidFinding) {
        List<ReviewChallengeValidationProblem> problems = new ArrayList<>();
        Set<String> keys = new HashSet<>();
        boolean validFinding = false;
        for (int index = 0; index < version.getExpectedFindings().size(); index++) {
            ReviewExpectedFindingEntity finding = version.getExpectedFindings().get(index);
            boolean valid = validatePersistedFinding(finding, index, files, diffHash, keys, problems);
            validFinding |= valid;
        }
        if (requireValidFinding && (version.getExpectedFindings().isEmpty() || !validFinding)) {
            problems.add(problem(null, "expected_findings",
                    "at least one finding with non-stale anchors is required"));
        }
        return problems;
    }

    private boolean validatePersistedFinding(ReviewExpectedFindingEntity finding, int index,
            Map<String, FileDiff> files, String diffHash, Set<String> keys,
            List<ReviewChallengeValidationProblem> problems) {
        String field = "expected_findings[" + index + "]";
        boolean valid = true;
        if (finding.getTitle() == null || finding.getTitle().isBlank()) {
            problems.add(problem(index, field + ".title", REQUIRED));
            valid = false;
        } else if (finding.getTitle().length() > TITLE_LENGTH) {
            problems.add(problem(index, field + ".title", MAX_LENGTH_PREFIX + TITLE_LENGTH
                    + CHARACTERS_SUFFIX));
            valid = false;
        }
        if (finding.getSeverity() == null) {
            problems.add(problem(index, field + ".severity", REQUIRED));
            valid = false;
        } else if (!SEVERITIES.contains(finding.getSeverity())) {
            problems.add(problem(index, field + ".severity", "is invalid"));
            valid = false;
        }
        if (finding.getFilePath() == null || finding.getFilePath().isBlank()) {
            problems.add(problem(index, field + ".file_path", REQUIRED));
            valid = false;
        } else if (finding.getFilePath().length() > PATH_LENGTH) {
            problems.add(problem(index, field + ".file_path", MAX_LENGTH_PREFIX + PATH_LENGTH
                    + CHARACTERS_SUFFIX));
            valid = false;
        } else if (!files.containsKey(finding.getFilePath())) {
            problems.add(problem(index, field + ".file_path", "must reference a diff file"));
            valid = false;
        }
        if (finding.getAnchors() == null || finding.getAnchors().isEmpty()) {
            problems.add(problem(index, field + ".anchors", "must contain at least one anchor"));
            return false;
        }
        for (int anchorIndex = 0; anchorIndex < finding.getAnchors().size(); anchorIndex++) {
            PersistedAnchorContext context = new PersistedAnchorContext(index, anchorIndex,
                    finding.getFilePath(), files, diffHash, keys, problems);
            valid &= validatePersistedAnchor(finding.getAnchors().get(anchorIndex), context);
        }
        return valid;
    }

    private boolean validateFinding(ReviewChallengeRequest.ExpectedFindingInput input, int index,
            Map<String, FileDiff> files, String diffHash, Set<String> keys,
            List<ReviewChallengeValidationProblem> problems) {
        String field = "expected_findings[" + index + "]";
        if (input == null) {
            problems.add(problem(index, field, REQUIRED));
            return false;
        }
        boolean valid = input.getTitle() != null && !input.getTitle().isBlank()
                && input.getTitle().length() <= TITLE_LENGTH
                && input.getSeverity() != null && SEVERITIES.contains(input.getSeverity())
                && input.getFilePath() != null && input.getFilePath().length() <= PATH_LENGTH
                && files.containsKey(input.getFilePath())
                && input.getAnchors() != null && !input.getAnchors().isEmpty();
        if (input.getTitle() == null || input.getTitle().isBlank()) {
            problems.add(problem(index, field + ".title", REQUIRED));
        } else if (input.getTitle().length() > TITLE_LENGTH) {
            problems.add(problem(index, field + ".title", MAX_LENGTH_PREFIX + TITLE_LENGTH + CHARACTERS_SUFFIX));
        }
        if (input.getSeverity() == null) {
            problems.add(problem(index, field + ".severity", REQUIRED));
        } else if (!SEVERITIES.contains(input.getSeverity())) {
            problems.add(problem(index, field + ".severity", "is invalid"));
        }
        if (!files.containsKey(input.getFilePath())) {
            problems.add(problem(index, field + ".file_path", "must reference a diff file"));
        }
        if (input.getFilePath() != null && input.getFilePath().length() > PATH_LENGTH) {
            problems.add(problem(index, field + ".file_path", MAX_LENGTH_PREFIX + PATH_LENGTH
                    + CHARACTERS_SUFFIX));
        }
        if (input.getAnchors() == null || input.getAnchors().isEmpty()) {
            problems.add(problem(index, field + ".anchors", "must contain at least one anchor"));
            return false;
        }
        ValidationContext context = new ValidationContext(field, input.getFilePath(), files, diffHash, keys,
                problems);
        for (int anchorIndex = 0; anchorIndex < input.getAnchors().size(); anchorIndex++) {
            ReviewChallengeRequest.ExpectedFindingAnchorInput anchor = input.getAnchors().get(anchorIndex);
            valid &= validateAnchor(anchor, index, anchorIndex, context);
        }
        return valid;
    }

    private boolean validateAnchor(ReviewChallengeRequest.ExpectedFindingAnchorInput anchor,
            int index, int anchorIndex, ValidationContext context) {
        String field = context.baseField() + ".anchors[" + anchorIndex + "]";
        String path = context.path();
        Map<String, FileDiff> files = context.files();
        String diffHash = context.diffHash();
        Set<String> keys = context.keys();
        List<ReviewChallengeValidationProblem> problems = context.problems();
        if (anchor == null) {
            problems.add(problem(index, field, REQUIRED));
            return false;
        }
        if (anchor.getSide() == null) {
            problems.add(problem(index, field + ".side", REQUIRED));
            return false;
        }
        if (!SIDES.contains(anchor.getSide())) {
            problems.add(problem(index, field + ".side", "must be OLD or NEW"));
            return false;
        }
        if (anchor.getStartLine() == null || anchor.getEndLine() == null || anchor.getStartLine() < 1
                || anchor.getEndLine() < anchor.getStartLine()) {
            problems.add(problem(index, field, "must contain an inclusive valid range"));
            return false;
        }
        boolean identityValid = validateIdentity(anchor, index, field, problems);
        FileDiff file = files.get(path);
        int expectedLines = anchor.getEndLine() - anchor.getStartLine() + 1;
        boolean rangeExists = file != null && identity.select(file, anchor.getSide(), anchor.getStartLine(),
                anchor.getEndLine()).size() == expectedLines;
        boolean hashMatches = diffHash.equals(anchor.getDiffHash());
        boolean fingerprintMatches = file != null && anchor.getFingerprint() != null
                && identity.fingerprint(file, anchor.getSide(), anchor.getStartLine(), anchor.getEndLine())
                .equals(anchor.getFingerprint());
        String key = path + "|" + anchor.getSide() + "|" + anchor.getStartLine() + "|" + anchor.getEndLine();
        boolean unique = keys.add(key);
        if (!rangeExists) {
            problems.add(problem(index, field, "range is not present in the diff"));
        }
        if (!unique) {
            problems.add(problem(index, field, "duplicates an anchor range"));
        }
        // A mismatch is persisted as stale in a draft; READY validation rejects it.
        return rangeExists && hashMatches && fingerprintMatches && unique && identityValid;
    }

    private boolean validatePersistedAnchor(ReviewExpectedFindingAnchorEntity anchor,
            PersistedAnchorContext context) {
        String field = "expected_findings[" + context.findingIndex() + "].anchors["
                + context.anchorIndex() + "]";
        if (anchor == null) {
            context.problems().add(problem(context.findingIndex(), field, REQUIRED));
            return false;
        }
        FileDiff file = context.files().get(context.path());
        if (file == null || !canValidateRange(anchor, context, field)) {
            return false;
        }
        if (anchor.isStale()) {
            context.problems().add(problem(context.findingIndex(), field, "anchor is stale"));
        }
        validateAnchorIdentity(anchor, context, field);
        boolean rangeExists = validateRangeExistence(anchor, file, context, field);
        validateUniqueness(anchor, context, field);
        validateFingerprintMatch(anchor, file, context, field, rangeExists);
        return rangeExists && !anchor.isStale();
    }

    private boolean canValidateRange(ReviewExpectedFindingAnchorEntity anchor, PersistedAnchorContext context,
            String field) {
        if (anchor.getSide() == null) {
            context.problems().add(problem(context.findingIndex(), field + ".side", REQUIRED));
            return false;
        }
        if (!SIDES.contains(anchor.getSide())) {
            context.problems().add(problem(context.findingIndex(), field + ".side", "must be OLD or NEW"));
            return false;
        }
        if (anchor.getStartLine() == null || anchor.getEndLine() == null) {
            return false;
        }
        return anchor.getStartLine() >= 1 && anchor.getEndLine() >= anchor.getStartLine();
    }

    private void validateAnchorIdentity(ReviewExpectedFindingAnchorEntity anchor, PersistedAnchorContext context,
            String field) {
        if (!isDiffHash(anchor.getDiffHash())) {
            context.problems().add(problem(context.findingIndex(), field + ".diff_hash", "has an invalid format"));
        }
        if (!isFingerprint(anchor.getFingerprint())) {
            context.problems().add(problem(context.findingIndex(), field + ".fingerprint",
                    "has an invalid format"));
        }
        if (!context.diffHash().equals(anchor.getDiffHash())) {
            context.problems().add(problem(context.findingIndex(), field + ".diff_hash",
                    "does not match the current diff"));
        }
    }

    private boolean validateRangeExistence(ReviewExpectedFindingAnchorEntity anchor, FileDiff file,
            PersistedAnchorContext context, String field) {
        int expectedLines = anchor.getEndLine() - anchor.getStartLine() + 1;
        boolean rangeExists = identity.select(file, anchor.getSide(), anchor.getStartLine(), anchor.getEndLine())
                .size() == expectedLines;
        if (!rangeExists) {
            context.problems().add(problem(context.findingIndex(), field, "range is not present in the diff"));
        }
        return rangeExists;
    }

    private void validateUniqueness(ReviewExpectedFindingAnchorEntity anchor, PersistedAnchorContext context,
            String field) {
        String key = context.path() + "|" + anchor.getSide() + "|" + anchor.getStartLine() + "|"
                + anchor.getEndLine();
        if (!context.keys().add(key)) {
            context.problems().add(problem(context.findingIndex(), field, "duplicates an anchor range"));
        }
    }

    private void validateFingerprintMatch(ReviewExpectedFindingAnchorEntity anchor, FileDiff file,
            PersistedAnchorContext context, String field, boolean rangeExists) {
        if (anchor.getSide() != null && anchor.getFingerprint() != null && rangeExists
                && !identity.fingerprint(file, anchor.getSide(), anchor.getStartLine(), anchor.getEndLine())
                .equals(anchor.getFingerprint())) {
            context.problems().add(problem(context.findingIndex(), field + ".fingerprint",
                    "does not match the current diff"));
        }
    }

    private ReviewChallengeValidationProblem problem(Integer index, String field, String message) {
        return new ReviewChallengeValidationProblem(index, field, message);
    }

    private boolean validateIdentity(ReviewChallengeRequest.ExpectedFindingAnchorInput anchor, int index,
            String field, List<ReviewChallengeValidationProblem> problems) {
        boolean valid = true;
        if (anchor.getDiffHash() == null || anchor.getDiffHash().isBlank()) {
            problems.add(problem(index, field + ".diff_hash", REQUIRED));
            valid = false;
        } else if (anchor.getDiffHash().length() > IDENTITY_LENGTH) {
            problems.add(problem(index, field + ".diff_hash", MAX_LENGTH_PREFIX + IDENTITY_LENGTH
                    + CHARACTERS_SUFFIX));
            valid = false;
        } else if (!isDiffHash(anchor.getDiffHash())) {
            problems.add(problem(index, field + ".diff_hash", "has an invalid format"));
            valid = false;
        }
        if (anchor.getFingerprint() == null || anchor.getFingerprint().isBlank()) {
            problems.add(problem(index, field + ".fingerprint", REQUIRED));
            valid = false;
        } else if (anchor.getFingerprint().length() > IDENTITY_LENGTH) {
            problems.add(problem(index, field + ".fingerprint", MAX_LENGTH_PREFIX + IDENTITY_LENGTH
                    + CHARACTERS_SUFFIX));
            valid = false;
        } else if (!isFingerprint(anchor.getFingerprint())) {
            problems.add(problem(index, field + ".fingerprint", "has an invalid format"));
            valid = false;
        }
        return valid;
    }

    private boolean isDiffHash(String value) {
        return value != null && value.length() <= IDENTITY_LENGTH && DIFF_HASH.matcher(value).matches();
    }

    private boolean isFingerprint(String value) {
        return value != null && value.length() <= IDENTITY_LENGTH && FINGERPRINT.matcher(value).matches();
    }

    /** Context shared by one finding's anchor validations.
     * @param baseField finding field prefix
     * @param path finding file path
     * @param files diff files
     * @param diffHash current diff hash
     * @param keys duplicate keys
     * @param problems validation problems
     */
    private record ValidationContext(String baseField, String path, Map<String, FileDiff> files,
            String diffHash, Set<String> keys, List<ReviewChallengeValidationProblem> problems) { }

    /** Context shared by persisted-anchor validation.
     * @param findingIndex finding index
     * @param anchorIndex anchor index
     * @param path finding file path
     * @param files diff files
     * @param diffHash current diff hash
     * @param keys duplicate keys
     * @param problems validation problems
     */
    private record PersistedAnchorContext(int findingIndex, int anchorIndex, String path,
            Map<String, FileDiff> files, String diffHash, Set<String> keys,
            List<ReviewChallengeValidationProblem> problems) { }
}
