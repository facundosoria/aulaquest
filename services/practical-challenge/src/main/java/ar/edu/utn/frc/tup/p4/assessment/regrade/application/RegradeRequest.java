package ar.edu.utn.frc.tup.p4.assessment.regrade.application;

import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.sandbox.FileContent;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixEvaluationReferences;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringEvaluationReferences;

import java.util.List;
import java.util.UUID;

/**
 * One copy to run: the re-correction it belongs to, the attempt it re-corrects, the copy of the files
 * with the suggestions applied, the instructor tests and the rubric pinned to the attempt.
 *
 * @param regradeId the re-correction the copy belongs to
 * @param attempt the attempt it re-corrects, read only
 * @param files the copy with the suggestions applied
 * @param testFiles local instructor tests, empty for a runner that resolves tests through Git references
 * @param profile the rubric pinned to the attempt, read only
 * @param bugFixReferences reference versions for bug-fixing, or null for other challenge types
 * @param refactoringReferences reference versions for refactoring, or null for other challenge types
 * @param retestTestsSha the tests commit a retest batch runs against, or null to use the tests of the attempt
 */
@SuppressWarnings("PMD.CommentSize")
public record RegradeRequest(UUID regradeId, AttemptEntity attempt, List<SourceFile> files,
        List<FileContent> testFiles, EvaluationProfile profile, BugFixEvaluationReferences bugFixReferences,
        RefactoringEvaluationReferences refactoringReferences, String retestTestsSha) {

    /**
     * A re-correction that runs against the tests of the attempt.
     * @param regrade the re-correction the copy belongs to
     * @param target the attempt it re-corrects, read only
     * @param copy the copy with the suggestions applied
     * @param tests local instructor tests, empty for a runner that resolves tests through Git references
     * @param rubric the rubric pinned to the attempt, read only
     * @param bugFix reference versions for bug-fixing, or null for other challenge types
     * @param refactoring reference versions for refactoring, or null for other challenge types
     */
    public RegradeRequest(UUID regrade, AttemptEntity target, List<SourceFile> copy, List<FileContent> tests,
            EvaluationProfile rubric, BugFixEvaluationReferences bugFix, RefactoringEvaluationReferences refactoring) {
        this(regrade, target, copy, tests, rubric, bugFix, refactoring, null);
    }
}
