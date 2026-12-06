package ar.edu.utn.frc.tup.p4.vpcr.services;

import ar.edu.utn.frc.tup.p4.vpcr.diff.DiffInput;
import ar.edu.utn.frc.tup.p4.vpcr.diff.FileDiff;
import ar.edu.utn.frc.tup.p4.vpcr.diff.ReviewDiffService;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewChallengeRequest;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewContentVersionEntity;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewExpectedFindingAnchorEntity;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewExpectedFindingEntity;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Contract tests for expected-finding and anchor validation. */
class ReviewExpectedFindingValidatorTest {
    private final ReviewAnchorIdentitySupport identity = new ReviewAnchorIdentitySupport();
    private final ReviewExpectedFindingValidator validator = new ReviewExpectedFindingValidator(identity);
    private final FileDiff diff = new ReviewDiffService().diff(
            new DiffInput("A.java", "old\n", "new\n"));

    @Test
    void rejectsMissingSeverity() {
        String hash = identity.diffHash(List.of(diff));
        String fingerprint = identity.fingerprint(diff, "NEW", 1, 1);
        ReviewChallengeRequest.ExpectedFindingInput finding = ReviewChallengeRequest.ExpectedFindingInput.builder()
                .title("Missing severity").filePath("A.java")
                .anchors(List.of(anchor("NEW", 1, 1, hash, fingerprint))).build();

        var problems = validator.validate(List.of(finding), Map.of("A.java", diff), hash, true);

        assertTrue(problems.stream().anyMatch(p -> "expected_findings[0].severity".equals(p.field())
                && "is required".equals(p.message())));
    }

    @Test
    void rejectsMissingAnchorSide() {
        String hash = identity.diffHash(List.of(diff));
        String fingerprint = identity.fingerprint(diff, "NEW", 1, 1);
        ReviewChallengeRequest.ExpectedFindingInput finding = ReviewChallengeRequest.ExpectedFindingInput.builder()
                .title("Missing side").severity("MAJOR").filePath("A.java")
                .anchors(List.of(anchor(null, 1, 1, hash, fingerprint))).build();

        var problems = validator.validate(List.of(finding), Map.of("A.java", diff), hash, true);

        assertTrue(problems.stream().anyMatch(p ->
                "expected_findings[0].anchors[0].side".equals(p.field()) && "is required".equals(p.message())));
    }

    @Test
    void rejectsMissingSeverityOnPersistedFinding() {
        String hash = identity.diffHash(List.of(diff));
        String fingerprint = identity.fingerprint(diff, "NEW", 1, 1);
        ReviewExpectedFindingEntity finding = ReviewExpectedFindingEntity.builder()
                .title("No severity").filePath("A.java").build();
        finding.getAnchors().add(ReviewExpectedFindingAnchorEntity.builder().finding(finding).position(0)
                .side("NEW").startLine(1).endLine(1).diffHash(hash).fingerprint(fingerprint).build());
        ReviewContentVersionEntity version = ReviewContentVersionEntity.builder()
                .expectedFindings(List.of(finding)).build();

        var problems = validator.validatePersisted(version, Map.of("A.java", diff), hash);

        assertTrue(problems.stream().anyMatch(p -> "expected_findings[0].severity".equals(p.field())
                && "is required".equals(p.message())));
    }

    @Test
    void acceptsAnAnchorThatMatchesTheCurrentDiff() {
        String hash = identity.diffHash(List.of(diff));
        String fingerprint = identity.fingerprint(diff, "NEW", 1, 1);
        ReviewChallengeRequest.ExpectedFindingInput finding = finding(anchor("NEW", 1, 1, hash, fingerprint));

        assertTrue(validator.validate(List.of(finding), Map.of("A.java", diff), hash, true).isEmpty());
    }

    @Test
    void rejectsDuplicateAnchorRanges() {
        String hash = identity.diffHash(List.of(diff));
        String fingerprint = identity.fingerprint(diff, "NEW", 1, 1);
        ReviewChallengeRequest.ExpectedFindingInput finding = finding(
                anchor("NEW", 1, 1, hash, fingerprint), anchor("NEW", 1, 1, hash, fingerprint));

        assertEquals("duplicates an anchor range", validator.validate(List.of(finding), Map.of("A.java", diff),
                hash, true).stream().filter(problem -> problem.message().contains("duplicates")).findFirst()
                .orElseThrow().message());
    }

    @Test
    void rejectsOversizedFindingTitleAndPath() {
        String hash = identity.diffHash(List.of(diff));
        String fingerprint = identity.fingerprint(diff, "NEW", 1, 1);
        ReviewChallengeRequest.ExpectedFindingInput finding = ReviewChallengeRequest.ExpectedFindingInput.builder()
                .title("x".repeat(256)).severity("MAJOR").filePath("x".repeat(513))
                .anchors(List.of(anchor("NEW", 1, 1, hash, fingerprint))).build();

        var problems = validator.validate(List.of(finding), Map.of("A.java", diff), hash, true);

        assertFalse(problems.stream().noneMatch(value -> value.field().endsWith(".title")
                && value.message().contains("255")));
        assertFalse(problems.stream().noneMatch(value -> value.field().endsWith(".file_path")
                && value.message().contains("512")));
    }

    @Test
    void rejectsMalformedAnchorIdentities() {
        String hash = identity.diffHash(List.of(diff));
        String fingerprint = identity.fingerprint(diff, "NEW", 1, 1);
        ReviewChallengeRequest.ExpectedFindingInput finding = finding(
                anchor("NEW", 1, 1, hash + "x", "not-a-fingerprint"));

        var problems = validator.validate(List.of(finding), Map.of("A.java", diff), hash, true);

        assertTrue(problems.stream().anyMatch(value -> value.field().endsWith(".diff_hash")
                && value.message().contains("invalid format")));
        assertTrue(problems.stream().anyMatch(value -> value.field().endsWith(".fingerprint")
                && value.message().contains("invalid format")));
    }

    @Test
    void rejectsAnchorIdentitiesLongerThanThePersistenceColumn() {
        String fingerprint = identity.fingerprint(diff, "NEW", 1, 1);
        ReviewChallengeRequest.ExpectedFindingInput finding = finding(
                anchor("NEW", 1, 1, "v".repeat(101), fingerprint));

        var problems = validator.validate(List.of(finding), Map.of("A.java", diff),
                identity.diffHash(List.of(diff)), true);

        assertTrue(problems.stream().anyMatch(value -> value.field().endsWith(".diff_hash")
                && value.message().contains("100")));
    }

    @Test
    void rejectsEveryInvalidPersistedFindingEvenWhenAnotherFindingIsValid() {
        String hash = identity.diffHash(List.of(diff));
        String fingerprint = identity.fingerprint(diff, "NEW", 1, 1);
        ReviewExpectedFindingEntity valid = persistedFinding("Valid", false, hash, fingerprint);
        ReviewExpectedFindingEntity invalid = persistedFinding("", true, hash, fingerprint);
        invalid.setSeverity("UNKNOWN");
        ReviewContentVersionEntity version = ReviewContentVersionEntity.builder()
                .expectedFindings(List.of(valid, invalid)).build();

        var problems = validator.validatePersisted(version, Map.of("A.java", diff), hash);

        assertTrue(problems.stream().anyMatch(value -> "expected_findings[1].title".equals(value.field())));
        assertTrue(problems.stream().anyMatch(value -> "expected_findings[1].severity".equals(value.field())));
        assertTrue(problems.stream().anyMatch(value -> "expected_findings[1].anchors[0]".equals(value.field())
                && value.message().contains("stale")));
        assertFalse(problems.stream().anyMatch(value -> "expected_findings".equals(value.field())));
    }

    private ReviewExpectedFindingEntity persistedFinding(String title, boolean stale, String hash,
            String fingerprint) {
        ReviewExpectedFindingEntity finding = ReviewExpectedFindingEntity.builder().title(title).severity("MAJOR")
                .filePath("A.java").build();
        finding.getAnchors().add(ReviewExpectedFindingAnchorEntity.builder().finding(finding).position(0)
                .side("NEW").startLine(1).endLine(1).diffHash(hash).fingerprint(fingerprint).stale(stale).build());
        return finding;
    }

    private ReviewChallengeRequest.ExpectedFindingInput finding(
            ReviewChallengeRequest.ExpectedFindingAnchorInput... anchors) {
        return ReviewChallengeRequest.ExpectedFindingInput.builder().title("Null check")
                .severity("MAJOR").filePath("A.java").anchors(List.of(anchors)).build();
    }

    private ReviewChallengeRequest.ExpectedFindingAnchorInput anchor(String side, int start, int end,
            String diffHash, String fingerprint) {
        return ReviewChallengeRequest.ExpectedFindingAnchorInput.builder().side(side).startLine(start)
                .endLine(end).diffHash(diffHash).fingerprint(fingerprint).build();
    }
}
