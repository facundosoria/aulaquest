package ar.edu.utn.frc.tup.p4.assessment.regrade.application;

import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.exception.RegradeConflictException;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.exception.RegradeUnavailableException;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixEvaluationReferences;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixGrading;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringGrading;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringEvaluationReferences;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringTestFilesResolver;
import org.springframework.beans.factory.annotation.Autowired;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.EngineCorrectionEntity;
import ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.exceptions.EngineInputNotFoundException;
import ar.edu.utn.frc.tup.p4.instructortests.InstructorTestFilesProvider;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;
import ar.edu.utn.frc.tup.p4.sandbox.FileContent;
import ar.edu.utn.frc.tup.p4.services.EvaluationRubricService;
import ar.edu.utn.frc.tup.p4.services.AttemptTemplateBindingService;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceSolutionSnapshotProvider;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Reads, in read-only mode, the inputs of a re-correction: the frozen files, the instructor tests,
 * the rubric already pinned to the attempt and the latest correction. None of these reads writes
 * the attempt; a missing pin is refused instead of being pinned now.
 */
@Component
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
public class RegradeInputs {

    /** Frozen files of the attempt, read by its submitted SHA. */
    private final WorkspaceSolutionSnapshotProvider snapshots;

    /** Instructor tests of the challenge. */
    private final InstructorTestFilesProvider instructorTests;

    /** Rubric pinned to the attempt, read only. */
    private final EvaluationRubricService rubrics;

    /** Corrections of the attempt, read only to point the copy at its base. */
    private final EngineCorrectionJpaRepository corrections;

    /** Attempt template and baseline binding. */
    private final AttemptTemplateBindingService templateBindings;

    /** Bug-fixing baseline lookup. */
    private final BugFixGrading bugFixGrading;

    /** Refactoring baseline lookup; null when the module is absent. */
    private RefactoringGrading refactoringGrading;

    /** Profile of an attempt graded by a global plan, which has no pinned rubric; null when absent. */
    private PlanRegradeProfiles planProfiles;

    /** Refactoring-scoped test resolver; null when the module is absent. */
    private RefactoringTestFilesResolver refactoringTestFiles;

    /**
     * Wires the refactoring baseline lookup.
     * @param grading the refactoring grading rule
     */
    @Autowired(required = false)
    public void setRefactoringGrading(RefactoringGrading grading) {
        this.refactoringGrading = grading;
    }

    /**
     * Wires the refactoring-scoped test resolver.
     * @param resolver the resolver
     */
    @Autowired(required = false)
    public void setRefactoringTestFiles(RefactoringTestFilesResolver resolver) {
        this.refactoringTestFiles = resolver;
    }

    /**
     * Wires the provider of the profile of an attempt graded by a global plan, absent when there is none.
     * @param profiles the provider
     */
    @Autowired(required = false)
    public void setPlanProfiles(PlanRegradeProfiles profiles) {
        this.planProfiles = profiles;
    }

    /**
     * Reads the frozen files of the attempt.
     * @param attemptId the attempt
     * @return the files of the delivered submission
     * @throws RegradeUnavailableException if the delivered submission cannot be read now
     */
    public List<SourceFile> files(String attemptId) {
        return snapshots.findFiles(attemptId).orElseThrow(() -> new RegradeUnavailableException(
                "The delivered submission could not be read. Try again later."));
    }

    /**
     * Reads the rubric the challenge has now, for a retest the professor asked to grade with it.
     * @param attempt the attempt
     * @return the current engine rubric of the challenge
     */
    public EvaluationProfile currentProfile(AttemptEntity attempt) {
        return rubrics.engineProfileOf(attempt.getPracticalChallenge());
    }

    /**
     * Reads the identifier of the rubric the challenge has now.
     * @param attempt the attempt
     * @return the identifier of the current rubric
     */
    public UUID currentProfileId(AttemptEntity attempt) {
        return rubrics.currentProfileId(attempt.getPracticalChallenge());
    }

    /**
     * Reads an exact rubric by its identifier.
     * @param profileId the identifier of a stored rubric
     * @return the engine rubric
     */
    public EvaluationProfile profileById(UUID profileId) {
        return rubrics.engineProfileById(profileId);
    }

    /**
     * Reads the rubric pinned to the attempt.
     * @param attempt the attempt
     * @return the pinned profile
     * @throws RegradeConflictException if the attempt has no pinned rubric
     */
    public EvaluationProfile profile(AttemptEntity attempt) {
        return rubrics.pinnedProfileReadOnly(attempt)
                .or(() -> planProfiles == null ? Optional.empty() : planProfiles.forPlanAttempt(attempt))
                .orElseThrow(() -> new RegradeConflictException(
                        "The attempt has no pinned rubric, so it cannot be regraded."));
    }

    /**
     * Reads the instructor tests that grade the profile's language.
     * @param attempt the attempt
     * @param profile the pinned profile
     * @return the tests, never empty
     * @throws EngineInputNotFoundException if the challenge has no tests (fail closed)
     */
    public List<FileContent> tests(AttemptEntity attempt, EvaluationProfile profile) {
        if (profile.getLanguage() != ProgrammingLanguage.JAVA
                && profile.getLanguage() != ProgrammingLanguage.JAVASCRIPT) {
            throw new RegradeUnavailableException("No local regrade test loader supports " + profile.getLanguage());
        }
        String challengeId = attempt.getPracticalChallenge().getId();
        BugFixEvaluationReferences references = references(attempt);
        RefactoringEvaluationReferences refactoringReferences = refactoringReferences(attempt);
        String pinnedTemplate = references != null ? references.templateSha()
                : refactoringReferences == null ? null : refactoringReferences.templateSha();
        String pinnedTests = references != null ? references.testsSha()
                : refactoringReferences == null ? null : refactoringReferences.testsSha();
        if (refactoringReferences != null && refactoringTestFiles != null) {
            return refactoringTestFiles.pinnedTests(attempt.getPracticalChallenge(), pinnedTemplate, pinnedTests);
        }
        List<FileContent> tests = pinnedTests != null
                ? instructorTests.fetchPinnedTestFiles(challengeId, pinnedTemplate, pinnedTests)
                : profile.getLanguage() == ProgrammingLanguage.JAVASCRIPT
                ? instructorTests.fetchLocalTestFiles(challengeId, profile.getLanguage())
                : instructorTests.fetchTestFiles(challengeId);
        if (tests.isEmpty()) {
            throw new EngineInputNotFoundException("Challenge tests", challengeId);
        }
        return tests;
    }

    /**
     * Resolves the references a retest of a bug-fixing attempt is graded with: the template the attempt started
     * from, the tests the challenge has now, and the ready baseline of that pair.
     * @param attempt attempt being run again
     * @return the references, or null for another challenge type
     * @throws ar.edu.utn.frc.tup.p4.bugfix.application.BugFixBaselineException if no baseline is ready for them
     */
    public BugFixEvaluationReferences retestReferences(AttemptEntity attempt) {
        return retestReferences(attempt, null);
    }

    /**
     * Resolves the references a retest of a bug-fixing attempt is graded with, against a fixed tests commit.
     * @param attempt attempt being run again
     * @param fixedTestsSha the tests commit the retest batch pinned, or null for the tests the challenge has now
     * @return the references, or null for another challenge type
     * @throws ar.edu.utn.frc.tup.p4.bugfix.application.BugFixBaselineException if no baseline is ready for them
     */
    public BugFixEvaluationReferences retestReferences(AttemptEntity attempt, String fixedTestsSha) {
        PracticalChallengeEntity challenge = attempt.getPracticalChallenge();
        if (!BugFixGrading.isBugFixing(challenge)) {
            return null;
        }
        String templateSha = templateBindings.templateVersion(attempt);
        String testsSha = fixedTestsSha != null ? fixedTestsSha : challenge.getTestsVersionCommitSha();
        return new BugFixEvaluationReferences(templateSha, testsSha,
                bugFixGrading.pinBaseline(challenge, templateSha, testsSha),
                templateBindings.typeRuleVersion(attempt));
    }

    /**
     * Resolves the references a retest of a refactoring attempt is graded with: the template and the source the
     * attempt started from, the tests the challenge has now, and the ready baseline that matches them.
     * @param attempt attempt being run again
     * @param styleChecks the style checks of the rubric the retest is graded with: the baseline has to be the one
     *        computed with exactly those
     * @return the references, or null for another challenge type
     * @throws ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringBaselineException if no baseline is ready
     */
    public RefactoringEvaluationReferences retestRefactoringReferences(AttemptEntity attempt,
            java.util.Set<ar.edu.utn.frc.tup.p4.engine.staticanalysis.StyleCheck> styleChecks) {
        return retestRefactoringReferences(attempt, styleChecks, null);
    }

    /**
     * Resolves the references a retest of a refactoring attempt is graded with, against a fixed tests commit.
     * @param attempt attempt being run again
     * @param styleChecks the style checks of the rubric the retest is graded with
     * @param fixedTestsSha the tests commit the retest batch pinned, or null for the tests the challenge has now
     * @return the references, or null for another challenge type
     * @throws ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringBaselineException if no baseline is ready
     */
    public RefactoringEvaluationReferences retestRefactoringReferences(AttemptEntity attempt,
            java.util.Set<ar.edu.utn.frc.tup.p4.engine.staticanalysis.StyleCheck> styleChecks,
            String fixedTestsSha) {
        PracticalChallengeEntity challenge = attempt.getPracticalChallenge();
        if (refactoringGrading == null || !RefactoringGrading.isRefactoring(challenge)) {
            return null;
        }
        String templateSha = templateBindings.templateVersion(attempt);
        String testsSha = fixedTestsSha != null ? fixedTestsSha : challenge.getTestsVersionCommitSha();
        String baselineId = refactoringGrading.pinBaseline(challenge, templateSha, testsSha, styleChecks);
        refactoringGrading.baselineForAttempt(baselineId, challenge, templateSha, testsSha,
                templateBindings.refactoringSourceHash(attempt));
        return new RefactoringEvaluationReferences(templateSha, testsSha, baselineId);
    }

    /**
     * Reads the instructor tests a retest of an engine-graded attempt runs against: the fixed tests commit of the
     * batch when there is one (Java reads it pinned), otherwise the tests of the attempt as {@link #tests} does.
     * @param attempt the attempt
     * @param profile the rubric the retest is graded with
     * @param testsSha the tests commit the retest batch pinned, or null
     * @return the tests, never empty
     */
    public List<FileContent> testsAt(AttemptEntity attempt, EvaluationProfile profile, String testsSha) {
        if (testsSha == null || profile.getLanguage() != ProgrammingLanguage.JAVA) {
            return tests(attempt, profile);
        }
        return pinnedTests(attempt, templateBindings.templateVersion(attempt), testsSha);
    }

    /**
     * Reads the instructor tests of given refactoring references.
     * @param attempt the attempt
     * @param references the pinned template and tests
     * @return the tests, never empty
     */
    public List<FileContent> testsFor(AttemptEntity attempt, RefactoringEvaluationReferences references) {
        if (refactoringTestFiles != null) {
            return refactoringTestFiles.pinnedTests(attempt.getPracticalChallenge(), references.templateSha(),
                    references.testsSha());
        }
        return pinnedTests(attempt, references.templateSha(), references.testsSha());
    }

    /**
     * Reads the instructor tests of given references.
     * @param attempt the attempt
     * @param references the pinned template and tests
     * @return the tests, never empty
     * @throws EngineInputNotFoundException if the challenge has no tests (fail closed)
     */
    public List<FileContent> testsFor(AttemptEntity attempt, BugFixEvaluationReferences references) {
        return pinnedTests(attempt, references.templateSha(), references.testsSha());
    }

    private List<FileContent> pinnedTests(AttemptEntity attempt, String templateSha, String testsSha) {
        String challengeId = attempt.getPracticalChallenge().getId();
        List<FileContent> tests = instructorTests.fetchPinnedTestFiles(challengeId, templateSha, testsSha);
        if (tests.isEmpty()) {
            throw new EngineInputNotFoundException("Challenge tests", challengeId);
        }
        return tests;
    }

    /**
     * Reads the type-specific grading rule version pinned to the attempt.
     * @param attempt attempt being regraded
     * @return the pinned version, or null for the historical rule
     */
    public Integer typeRuleVersion(AttemptEntity attempt) {
        return templateBindings.typeRuleVersion(attempt);
    }

    /** Resolves the baseline already bound to this attempt.
     * @param attempt attempt being regraded
     * @return pinned references, or null for another challenge type
     */
    public BugFixEvaluationReferences references(AttemptEntity attempt) {
        if (!BugFixGrading.isBugFixing(attempt.getPracticalChallenge())) {
            return null;
        }
        String templateSha = templateBindings.templateVersion(attempt);
        UUID baselineId = templateBindings.bugFixBaselineId(attempt);
        if (baselineId == null) {
            throw new RegradeConflictException("The attempt has no pinned bug-fixing baseline.");
        }
        var baseline = bugFixGrading.baselineForAttempt(baselineId.toString(), attempt.getPracticalChallenge(),
                templateSha);
        return new BugFixEvaluationReferences(templateSha, baseline.getTestsCommitSha(), baselineId.toString(),
                templateBindings.typeRuleVersion(attempt));
    }

    /** Resolves the refactoring baseline already bound to this attempt.
     * @param attempt attempt being regraded
     * @return pinned references, or null for another challenge type
     */
    public RefactoringEvaluationReferences refactoringReferences(AttemptEntity attempt) {
        if (refactoringGrading == null
                || !RefactoringGrading.isRefactoring(attempt.getPracticalChallenge())) {
            return null;
        }
        String templateSha = templateBindings.templateVersion(attempt);
        String testsSha = templateBindings.refactoringTestsCommitSha(attempt);
        String sourceHash = templateBindings.refactoringSourceHash(attempt);
        UUID baselineId = templateBindings.refactoringBaselineId(attempt);
        if (baselineId == null) {
            throw new RegradeConflictException("The attempt has no pinned refactoring baseline.");
        }
        var baseline = refactoringGrading.baselineForAttempt(baselineId.toString(),
                attempt.getPracticalChallenge(), templateSha, testsSha, sourceHash);
        return new RefactoringEvaluationReferences(templateSha, baseline.getTestsCommitSha(),
                baselineId.toString());
    }

    /**
     * Finds the correction a re-correction is based on: the latest final one, or the latest of any kind.
     * @param attemptId the attempt
     * @return the correction identifier, or null when the attempt has none
     */
    public UUID latestCorrectionId(String attemptId) {
        return corrections.findFirstByAttemptIdAndStatusNotOrderByCreationDatetimeDesc(attemptId,
                        EngineCorrectionStatus.PARTIAL)
                .or(() -> corrections.findFirstByAttemptIdOrderByCreationDatetimeDesc(attemptId))
                .map(EngineCorrectionEntity::getId)
                .orElse(null);
    }
}
