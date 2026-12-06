package ar.edu.utn.frc.tup.p4.bugfix.infrastructure;

import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixPreviewHandoff;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixPreviewRun;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixPreviewRunner;
import ar.edu.utn.frc.tup.p4.bugfix.domain.BaselineOutcome;
import ar.edu.utn.frc.tup.p4.bugfix.domain.BaselineStatus;
import ar.edu.utn.frc.tup.p4.bugfix.domain.DraftLayout;
import ar.edu.utn.frc.tup.p4.bugfix.domain.PreviewTestSource;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerClient;
import ar.edu.utn.frc.tup.p4.instructortests.InstructorTestFilesProvider;
import ar.edu.utn.frc.tup.p4.sandbox.FileContent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.util.List;

/** Runs saved tests locally and simulates complete drafts for development only. */
@Slf4j
@Component
@Profile("!prod")
@ConditionalOnProperty(prefix = "app.engine.sandbox", name = "mode", havingValue = "local", matchIfMissing = true)
@RequiredArgsConstructor
public class LocalBugFixPreviewRunner implements BugFixPreviewRunner {

    /** Failure reported when the local draft could not execute. */
    private static final String NOT_RUN = "The editor draft could not be run locally";
    /** Local isolated-process runner. */
    private final RunnerClient runner;
    /** Reads instructor tests at immutable commits. */
    private final InstructorTestFilesProvider testFiles;

    /** {@inheritDoc} */
    @Override
    public BugFixPreviewHandoff start(BugFixPreviewRun run) {
        if (run.getTestSource() == PreviewTestSource.DRAFT) {
            log.warn("Simulating bug-fix draft {} locally; no compilation or grading is performed", run.getPreviewId());
            return BugFixPreviewHandoff.ended(new BaselineOutcome(BaselineStatus.READY,
                    run.getPrivateTestClasses().stream().map(name -> name + "#localSimulation").toList(),
                    List.of(), "Local simulation only; tests were not executed"));
        }
        try {
            List<FileContent> tests = testFiles.fetchPinnedTestFiles(run.getChallengeId(), null, run.getTestsCommitSha());
            if (tests.isEmpty()) {
                return BugFixPreviewHandoff.ended(BaselineOutcome.failed("The challenge has no hidden tests to run"));
            }
            DraftLayout layout = DraftLayout.forLanguage(run.getLanguage()).orElse(DraftLayout.JAVA);
            List<SourceFile> sources = run.getFiles().stream().filter(file -> layout.isSource(file.path()))
                    .map(file -> SourceFile.builder().path(file.path()).content(file.content()).build()).toList();
            if (sources.isEmpty()) {
                return BugFixPreviewHandoff.ended(BaselineOutcome.failed(
                        "The editor draft has no " + layout.sourceLabel() + " source files"));
            }
            return BugFixPreviewHandoff.ended(BaselineOutcome.of(runner.run(sources, tests, null, run.getLanguage())));
        } catch (RuntimeException failure) {
            log.warn("Bug-fix preview {} of challenge {} failed locally", run.getPreviewId(), run.getChallengeId(), failure);
            return BugFixPreviewHandoff.ended(BaselineOutcome.failed(NOT_RUN));
        }
    }

}
