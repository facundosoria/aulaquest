package ar.edu.utn.frc.tup.p4.vpcr.services;

import ar.edu.utn.frc.tup.p4.vpcr.diff.DiffLine;
import ar.edu.utn.frc.tup.p4.vpcr.diff.DiffLineType;
import ar.edu.utn.frc.tup.p4.vpcr.diff.DiffStatus;
import ar.edu.utn.frc.tup.p4.vpcr.diff.FileDiff;
import ar.edu.utn.frc.tup.p4.vpcr.diff.Hunk;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewChallengeRequest;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewContentVersionEntity;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewExpectedFindingAnchorEntity;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewExpectedFindingEntity;
import ar.edu.utn.frc.tup.p4.vpcr.exceptions.VpcrValidationException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Contract tests for preserving teacher confirmation during reconciliation. */
class ReviewExpectedFindingSupportTest {
    @Test
    void shiftedUniqueAnchorRemainsStaleUntilTeacherConfirmsNewRange() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        FileDiff previousDiff = file(List.of(new DiffLine(DiffLineType.CONTEXT, "target", 1, 1)));
        FileDiff currentDiff = file(List.of(
                new DiffLine(DiffLineType.CONTEXT, "prefix", 1, 1),
                new DiffLine(DiffLineType.CONTEXT, "target", 2, 2)));
        ReviewContentVersionEntity previous = version("DRAFT", previousDiff, mapper);
        ReviewExpectedFindingEntity finding = ReviewExpectedFindingEntity.builder()
                .version(previous).title("Finding").severity("MAJOR").filePath("A.java").build();
        ReviewAnchorIdentitySupport identity = new ReviewAnchorIdentitySupport();
        finding.getAnchors().add(ReviewExpectedFindingAnchorEntity.builder().finding(finding).position(0)
                .side("NEW").startLine(1).endLine(1).diffHash(identity.diffHash(List.of(previousDiff)))
                .fingerprint(identity.fingerprint(previousDiff, "NEW", 1, 1)).stale(false).build());
        previous.setExpectedFindings(List.of(finding));
        previous.setStatus("READY");
        ReviewContentVersionEntity current = version("DRAFT", currentDiff, mapper);

        ReviewExpectedFindingAnchorEntity reconciled = new ReviewExpectedFindingSupport(mapper)
                .reconcile(previous, current).getFirst().getAnchors().getFirst();

        assertTrue(reconciled.isStale());
        assertEquals(1, reconciled.getStartLine());
        assertEquals(1, reconciled.getEndLine());
    }

    @Test
    void draftValidationReportsStaleFindingsWithoutRequiringAMinimum() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        FileDiff currentDiff = file(List.of(new DiffLine(DiffLineType.CONTEXT, "target", 1, 1)));
        ReviewContentVersionEntity version = version("DRAFT", currentDiff, mapper);
        ReviewExpectedFindingEntity finding = ReviewExpectedFindingEntity.builder()
                .version(version).title("Finding").severity("MAJOR").filePath("A.java").build();
        finding.getAnchors().add(ReviewExpectedFindingAnchorEntity.builder().finding(finding).position(0)
                .side("NEW").startLine(1).endLine(1).diffHash("invalid").fingerprint("invalid")
                .stale(true).build());
        version.setExpectedFindings(List.of(finding));

        List<ReviewChallengeValidationProblem> problems =
                new ReviewExpectedFindingSupport(mapper).validateDraft(version);

        assertTrue(problems.stream().anyMatch(problem -> "anchor is stale".equals(problem.message())));
        assertTrue(problems.stream().noneMatch(problem ->
                "at least one finding with non-stale anchors is required".equals(problem.message())));
    }

    @Test
    void draftValidationAllowsACompleteDraftWithoutFindings() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        FileDiff currentDiff = file(List.of(new DiffLine(DiffLineType.CONTEXT, "target", 1, 1)));

        assertTrue(new ReviewExpectedFindingSupport(mapper)
                .validateDraft(version("DRAFT", currentDiff, mapper)).isEmpty());
    }

    @Test
    void rejectsOversizedFindingBeforeCreatingPersistenceEntities() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        FileDiff currentDiff = file(List.of(new DiffLine(DiffLineType.CONTEXT, "target", 1, 1)));
        ReviewContentVersionEntity version = version("DRAFT", currentDiff, mapper);
        ReviewAnchorIdentitySupport identity = new ReviewAnchorIdentitySupport();
        ReviewChallengeRequest.ExpectedFindingAnchorInput anchor = ReviewChallengeRequest
                .ExpectedFindingAnchorInput.builder().side("NEW").startLine(1).endLine(1)
                .diffHash(identity.diffHash(List.of(currentDiff)))
                .fingerprint(identity.fingerprint(currentDiff, "NEW", 1, 1)).build();
        ReviewChallengeRequest request = ReviewChallengeRequest.builder()
                .expectedFindings(List.of(ReviewChallengeRequest.ExpectedFindingInput.builder()
                        .title("x".repeat(256)).severity("MAJOR").filePath("A.java")
                        .anchors(List.of(anchor)).build()))
                .build();

        VpcrValidationException exception = assertThrows(VpcrValidationException.class,
                () -> new ReviewExpectedFindingSupport(mapper).toEntities(request, version, false));

        assertTrue(exception.getProblems().stream().anyMatch(problem -> problem.field().endsWith(".title")));
    }

    private ReviewContentVersionEntity version(String status, FileDiff diff, ObjectMapper mapper) throws Exception {
        return ReviewContentVersionEntity.builder().status(status).diff(mapper.writeValueAsString(List.of(diff)))
                .expectedFindings(List.of()).build();
    }

    private FileDiff file(List<DiffLine> lines) {
        Hunk hunk = new Hunk(1, lines.size(), 1, lines.size(), lines);
        return new FileDiff("A.java", DiffStatus.MODIFIED, List.of(hunk), List.of(), lines.size(), lines.size());
    }
}
