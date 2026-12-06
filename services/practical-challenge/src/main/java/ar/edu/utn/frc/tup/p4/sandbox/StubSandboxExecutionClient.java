package ar.edu.utn.frc.tup.p4.sandbox;

import lombok.NoArgsConstructor;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * In-process stub of {@link SandboxExecutionClient}: it logs the dispatch
 * and generates a local execution id instead of calling out. Registered
 * only outside {@code kafka} mode (the local mode, and when the property is
 * unset, as in most unit tests), so it never coexists with
 * {@code RestSandboxExecutionClient}: exactly one {@link SandboxExecutionClient}
 * bean exists per mode.
 */
@Component
@ConditionalOnProperty(prefix = "app.engine.sandbox", name = "mode", havingValue = "local", matchIfMissing = true)
@NoArgsConstructor
public class StubSandboxExecutionClient implements SandboxExecutionClient, SandboxRegradeClient {

    /**
     * Logger of this stub.
     */
    private static final Logger LOG = LoggerFactory.getLogger(StubSandboxExecutionClient.class);

    /**
     * {@inheritDoc}
     */
    @Override
    public SandboxExecutionResult submitExecution(SandboxExecutionRequest request) {
        LOG.info("Mock-dispatching sandbox execution for attempt {} (source {}@{}, tests {}@{})",
                request.getAttemptId(), request.getSourceRepo(), request.getSourceSha(),
                request.getTestsRepo(), request.getTestsSha());
        return SandboxExecutionResult.builder()
                .executionId("sandbox-exec-" + UUID.randomUUID())
                .status(SandboxDispatchStatus.QUEUED)
                .queuePosition(0)
                .build();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void regrade(String sandboxExecutionId, String idempotencyKey) {
        LOG.info("Mock-regrading sandbox execution {} (key {})", sandboxExecutionId, idempotencyKey);
    }
}
