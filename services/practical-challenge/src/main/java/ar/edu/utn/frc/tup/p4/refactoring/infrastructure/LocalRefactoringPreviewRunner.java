package ar.edu.utn.frc.tup.p4.refactoring.infrastructure;

import ar.edu.utn.frc.tup.p4.bugfix.domain.PreviewTestSource;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerClient;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StyleCheck;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.instructortests.InstructorTestFilesProvider;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringAnalyzer;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringPreviewHandoff;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringPreviewRun;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringPreviewRunner;
import ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineOutcome;
import ar.edu.utn.frc.tup.p4.refactoring.domain.RefactoringMetrics;
import ar.edu.utn.frc.tup.p4.refactoring.domain.RefactoringSourceSet;
import ar.edu.utn.frc.tup.p4.sandbox.FileContent;
import ar.edu.utn.frc.tup.p4.workspace.application.PreviewFailureStage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;

/** Runs the hidden regression tests against an unsaved draft on this machine. */
@Slf4j
@Component
@Profile("!prod")
@ConditionalOnProperty(prefix = "app.engine.sandbox", name = "mode", havingValue = "local", matchIfMissing = true)
@RequiredArgsConstructor
public class LocalRefactoringPreviewRunner implements RefactoringPreviewRunner {

    /** Safe reason of a draft this runner cannot execute. */
    static final String DRAFT_UNSUPPORTED = PreviewFailureStage.LOCAL_DRAFT_UNSUPPORTED_REASON;

    /** Safe reason of a web-stack preview this runner cannot execute. */
    static final String STACK_UNSUPPORTED = "Local mode cannot run a preview of a challenge with a web stack";

    /** Runs the tests on this machine. */
    private final RunnerClient runnerClient;

    /** Reads the hidden tests of the challenge. */
    private final InstructorTestFilesProvider testFilesProvider;

    /** Computes the deterministic metrics. */
    private final RefactoringAnalyzer analyzer;

    /** Resolves the layout of the challenge language. */
    private final ToolchainRegistry toolchains;

    /**
     * {@inheritDoc}
     */
    @Override
    public RefactoringPreviewHandoff start(RefactoringPreviewRun run) {
        if (run.getTestSource() == PreviewTestSource.DRAFT) {
            log.warn("Complete refactoring draft {} refused: local mode cannot run draft tests", run.getPreviewId());
            return RefactoringPreviewHandoff.ended(BaselineOutcome.failed(DRAFT_UNSUPPORTED));
        }
        if (run.getChallengeStackId() != null && !run.getChallengeStackId().isBlank()) {
            log.warn("Refactoring preview {} refused: local mode cannot run a web stack", run.getPreviewId());
            return RefactoringPreviewHandoff.ended(BaselineOutcome.failed(STACK_UNSUPPORTED));
        }
        try {
            ProjectLayout layout = toolchains.layoutOf(run.getLanguage());
            List<FileContent> testFiles = testFilesProvider.fetchPinnedTestFiles(run.getChallengeId(),
                    null, run.getTestsCommitSha(), run.getLanguage(), layout);
            if (testFiles.isEmpty()) {
                return RefactoringPreviewHandoff.ended(BaselineOutcome.invalid(
                        "The challenge has no hidden regression tests to run"));
            }
            List<SourceFile> sources = RefactoringSourceSet.analysisFiles(layout, run.getFiles()).stream()
                    .map(file -> SourceFile.builder().path(file.path()).content(file.content()).build())
                    .toList();
            Set<StyleCheck> checks = run.getStyleChecks() == null ? StyleCheck.defaults() : run.getStyleChecks();
            RefactoringMetrics metrics = analyzer.metrics(run.getLanguage(), layout, checks,
                    run.getFiles()).orElse(null);
            RunnerResult result = runnerClient.run(sources, testFiles, null, run.getLanguage());
            return RefactoringPreviewHandoff.ended(BaselineOutcome.of(result, metrics));
        } catch (RuntimeException failure) {
            log.warn("The refactoring preview {} of challenge {} failed locally", run.getPreviewId(),
                    run.getChallengeId(), failure);
            return RefactoringPreviewHandoff.ended(BaselineOutcome.failed(
                    "The draft could not be run on this machine"));
        }
    }
}
