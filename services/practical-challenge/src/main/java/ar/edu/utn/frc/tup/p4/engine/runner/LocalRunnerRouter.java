package ar.edu.utn.frc.tup.p4.engine.runner;

import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.sandbox.FileContent;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import java.util.List;
import java.util.Objects;

/** Routes registered challenge languages without changing the Java runner. */
@Component
@Primary
@Profile("!prod")
public final class LocalRunnerRouter implements RunnerClient {
    /** A legacy image must identify exactly one language. */
    private static final int SINGLE_TOOLCHAIN = 1;

    /** Enabled toolchains and their effective descriptors. */
    private final ToolchainRegistry toolchains;
    /** Unmodified Java implementation. */
    private final LocalRunnerClient javaRunner;
    /** Optional Node runner, absent unless explicitly enabled. */
    private final ObjectProvider<LocalNodeRunnerClient> nodeRunner;

    /**
     * Creates the local routing boundary.
     * @param registry enabled toolchains
     * @param javaClient original Java implementation
     * @param nodeClient optional Node implementation
     */
    public LocalRunnerRouter(ToolchainRegistry registry, LocalRunnerClient javaClient,
            ObjectProvider<LocalNodeRunnerClient> nodeClient) {
        toolchains = registry;
        javaRunner = javaClient;
        nodeRunner = nodeClient;
    }

    @Override
    public RunnerResult run(List<SourceFile> files, List<FileContent> tests, String image) {
        List<ProgrammingLanguage> matches = toolchains.enabledLanguages().stream()
                .filter(language -> Objects.equals(toolchains.find(language).orElseThrow().descriptor()
                        .sandboxImageId(), image)).toList();
        if (matches.size() != SINGLE_TOOLCHAIN) {
            throw new IllegalStateException("Local runner unavailable: image does not identify one enabled toolchain");
        }
        return run(files, tests, image, matches.getFirst());
    }

    @Override
    public RunnerResult run(List<SourceFile> files, List<FileContent> tests, String image, ProgrammingLanguage language) {
        toolchains.find(language).orElseThrow(() -> unavailable(language));
        if (language == ProgrammingLanguage.JAVA) {
            return javaRunner.run(files, tests, image);
        }
        if (language == ProgrammingLanguage.JAVASCRIPT) {
            LocalNodeRunnerClient runner = nodeRunner.getIfAvailable();
            if (runner != null) {
                return runner.run(files, tests, image);
            }
        }
        throw unavailable(language);
    }

    private IllegalStateException unavailable(ProgrammingLanguage language) {
        return new IllegalStateException("Local runner unavailable for " + language
                + ": JavaScript requires app.engine.local-node-runner.enabled=true; other languages use Sandbox");
    }
}
