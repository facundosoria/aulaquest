package ar.edu.utn.frc.tup.p4.refactoring.infrastructure;

import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerClient;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StyleCheck;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.instructortests.InstructorTestFilesProvider;
import ar.edu.utn.frc.tup.p4.refactoring.application.BaselineHandoff;
import ar.edu.utn.frc.tup.p4.refactoring.application.BaselineRun;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringAnalyzer;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringBaselineRunner;
import ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineOutcome;
import ar.edu.utn.frc.tup.p4.refactoring.domain.RefactoringMetrics;
import ar.edu.utn.frc.tup.p4.refactoring.domain.RefactoringSourceSet;
import ar.edu.utn.frc.tup.p4.sandbox.FileContent;
import ar.edu.utn.frc.tup.p4.workspace.application.InlineTemplateSnapshot;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;

/**
 * Runs the hidden regression tests against the starter on this machine.
 * Development only: the answer is known when the call returns.
 */
@Slf4j
@Component
@Profile("!prod")
@ConditionalOnProperty(prefix = "app.engine.sandbox", name = "mode", havingValue = "local", matchIfMissing = true)
@RequiredArgsConstructor
public class LocalRefactoringBaselineRunner implements RefactoringBaselineRunner {

    /** Reason of a run that could not be done. */
    static final String NOT_RUN = "The starter could not be run on this machine";

    /** Reason of a web-stack starter this runner cannot run. */
    static final String STACK_UNSUPPORTED = "Local mode cannot run the starter of a challenge with a web stack";

    /** Runs the tests on this machine. */
    private final RunnerClient runnerClient;

    /** Reads the template of the challenge. */
    private final WorkspaceService workspaceService;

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
    public BaselineHandoff start(BaselineRun run) {
        if (run.getChallengeStackId() != null && !run.getChallengeStackId().isBlank()) {
            log.warn("Starter run {} refused: local mode cannot run a web stack", run.getBaselineId());
            return BaselineHandoff.ended(BaselineOutcome.failed(STACK_UNSUPPORTED));
        }
        try {
            ProjectLayout layout = toolchains.layoutOf(run.getLanguage());
            List<FileContent> testFiles = testFilesProvider.fetchPinnedTestFiles(run.getChallengeId(),
                    run.getTemplateCommitSha(), run.getTestsCommitSha(), run.getLanguage(), layout);
            if (testFiles.isEmpty()) {
                return BaselineHandoff.ended(BaselineOutcome.invalid(BaselineOutcome.NO_TESTS));
            }
            InlineTemplateSnapshot snapshot = workspaceService.readInlineTemplate(run.getChallengeId(),
                    run.getTemplateCommitSha(), run.getTestsCommitSha());
            List<SourceFile> sources = RefactoringSourceSet.analysisFiles(layout, snapshot.mainFiles()).stream()
                    .map(file -> SourceFile.builder().path(file.path()).content(file.content()).build())
                    .toList();
            Set<StyleCheck> checks = run.getStyleChecks() == null ? StyleCheck.defaults() : run.getStyleChecks();
            RefactoringMetrics metrics = analyzer.metrics(run.getLanguage(), layout, checks,
                    snapshot.mainFiles()).orElse(null);
            RunnerResult result = runnerClient.run(sources, testFiles, null, run.getLanguage());
            return BaselineHandoff.ended(BaselineOutcome.of(result, metrics));
        } catch (RuntimeException failure) {
            log.warn("The starter run {} of challenge {} failed locally", run.getBaselineId(), run.getChallengeId(),
                    failure);
            return BaselineHandoff.ended(BaselineOutcome.failed(NOT_RUN));
        }
    }
}
