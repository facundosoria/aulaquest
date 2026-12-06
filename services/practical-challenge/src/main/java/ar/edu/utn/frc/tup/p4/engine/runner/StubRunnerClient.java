package ar.edu.utn.frc.tup.p4.engine.runner;

import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.sandbox.FileContent;

import java.util.List;
import java.util.function.Supplier;

/**
 * Stub implementation of {@link RunnerClient} that never actually
 * compiles or runs anything. It is configured with the outcome to
 * hand back (or an exception to throw, to simulate the sandbox being
 * down), which lets the rest of the engine be exercised end to end
 * before the real sandbox integration exists.
 */
public final class StubRunnerClient implements RunnerClient {

    /**
     * Produces the outcome to return (or throws, to simulate a
     * contingency) on every call to {@link #run}.
     */
    private final Supplier<RunnerResult> outcomeSupplier;

    /**
     * Creates the stub with a fixed outcome supplier.
     * @param supplier produces the outcome for every call; it may throw
     *        a {@link RuntimeException} to simulate the sandbox being
     *        down or timing out
     */
    public StubRunnerClient(Supplier<RunnerResult> supplier) {
        this.outcomeSupplier = supplier;
    }

    /**
     * Creates the stub with a single, fixed outcome.
     * @param result the outcome every call returns
     * @return the resulting stub
     */
    public static StubRunnerClient returning(RunnerResult result) {
        return new StubRunnerClient(() -> result);
    }

    /**
     * Creates a stub that simulates the sandbox being down or timing
     * out on every call.
     * @param reason the failure message carried by the thrown exception
     * @return the resulting stub
     */
    public static StubRunnerClient down(String reason) {
        return new StubRunnerClient(() -> {
            throw new IllegalStateException(reason);
        });
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public RunnerResult run(List<SourceFile> files, List<FileContent> testFiles, String sandboxImageId) {
        return outcomeSupplier.get();
    }
}
