package ar.edu.utn.frc.tup.p4.engine.dispatch;

import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerClient;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.sandbox.FileContent;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Synchronous dispatcher: runs the solution through the {@link RunnerClient}
 * and waits for its answer. It is the development mode, active unless
 * {@code app.engine.sandbox.mode} says otherwise. A runner that fails
 * (sandbox down or timed out) is not an error: the outcome is pending, and
 * the evaluation goes {@code PARTIAL_PENDING}.
 */
@Component
@Profile("!prod")
@ConditionalOnProperty(prefix = "app.engine.sandbox", name = "mode", havingValue = "local", matchIfMissing = true)
public class LocalSandboxDispatcher implements SandboxDispatcher {

    /**
     * Runner the solution is executed with.
     */
    private final RunnerClient runnerClient;

    /**
     * Creates the dispatcher over a runner.
     * @param client the runner to dispatch to
     */
    public LocalSandboxDispatcher(RunnerClient client) {
        this.runnerClient = client;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public DispatchOutcome dispatch(String correlationKey, List<SourceFile> files, List<FileContent> testFiles,
            EvaluationProfile profile) {
        if (profile.getLanguage() == ProgrammingLanguage.CSHARP) {
            return DispatchOutcome.pending();
        }
        try {
            RunnerResult result = runnerClient.run(files, testFiles, profile.getSandboxImageId(), profile.getLanguage());
            return DispatchOutcome.completed(result);
        } catch (RuntimeException sandboxUnavailable) {
            return DispatchOutcome.pending();
        }
    }
}
