package ar.edu.utn.frc.tup.p4.bugfix.infrastructure;

import ar.edu.utn.frc.tup.p4.bugfix.application.BaselineHandoff;
import ar.edu.utn.frc.tup.p4.bugfix.application.BaselineRun;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixBaselineRunner;
import ar.edu.utn.frc.tup.p4.bugfix.domain.BaselineOutcome;
import ar.edu.utn.frc.tup.p4.bugfix.domain.DraftLayout;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerClient;
import ar.edu.utn.frc.tup.p4.instructortests.InstructorTestFilesProvider;
import ar.edu.utn.frc.tup.p4.sandbox.FileContent;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Runs the hidden tests against the original code on this machine, as the local
 * sandbox mode does with a student's solution. Development only: the answer is
 * known when the call returns.
 */
@Slf4j
@Component
@Profile("!prod")
@ConditionalOnProperty(prefix = "app.engine.sandbox", name = "mode", havingValue = "local", matchIfMissing = true)
@RequiredArgsConstructor
public class LocalBugFixBaselineRunner implements BugFixBaselineRunner {

    /** Reason of a challenge without hidden tests. */
    static final String NO_TESTS = "The challenge has no hidden tests to run";

    /** Reason of a run that could not be done. */
    static final String NOT_RUN = "The original code could not be run on this machine";

    /** Runs the tests on this machine. */
    private final RunnerClient runnerClient;

    /** Reads the template of the challenge. */
    private final WorkspaceService workspaceService;

    /** Reads the hidden tests of the challenge. */
    private final InstructorTestFilesProvider testFilesProvider;

    /**
     * {@inheritDoc}
     */
    @Override
    public BaselineHandoff start(BaselineRun run) {
        try {
            DraftLayout layout = DraftLayout.forLanguage(run.getLanguage()).orElse(DraftLayout.JAVA);
            List<FileContent> testFiles = testFilesProvider.fetchPinnedTestFiles(run.getChallengeId(),
                    run.getTemplateCommitSha(), run.getTestsCommitSha());
            if (testFiles.isEmpty()) {
                return BaselineHandoff.ended(BaselineOutcome.failed(NO_TESTS));
            }
            List<SourceFile> sources = workspaceService.readInlineTemplate(run.getChallengeId(),
                    run.getTemplateCommitSha(), run.getTestsCommitSha()).mainFiles().stream()
                    .filter(file -> layout.isProductionSource(file.path()))
                    .map(file -> SourceFile.builder().path(file.path()).content(file.content()).build())
                    .toList();
            return BaselineHandoff.ended(BaselineOutcome.of(runnerClient.run(sources, testFiles, null, run.getLanguage())));
        } catch (RuntimeException failure) {
            log.warn("The original-code run {} of challenge {} failed locally", run.getBaselineId(), run.getChallengeId(),
                    failure);
            return BaselineHandoff.ended(BaselineOutcome.failed(NOT_RUN));
        }
    }
}
