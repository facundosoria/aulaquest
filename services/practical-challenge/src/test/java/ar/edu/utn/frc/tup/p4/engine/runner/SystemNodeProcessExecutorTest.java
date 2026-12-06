package ar.edu.utn.frc.tup.p4.engine.runner;

import org.junit.jupiter.api.Test;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class SystemNodeProcessExecutorTest {
    @Test
    void boundsCapturedOutputWhileDrainingTheWholeStreamAndClearsInheritedEnvironment() throws Exception {
        Process process = mock(Process.class);
        byte[] output = new byte[SystemNodeProcessExecutor.MAX_OUTPUT_BYTES * 3];
        java.util.Arrays.fill(output, (byte) 'x');
        when(process.getInputStream()).thenReturn(new ByteArrayInputStream(output));
        when(process.waitFor(anyLong(), any())).thenReturn(true);
        when(process.descendants()).thenReturn(Stream.empty());
        var executor = new SystemNodeProcessExecutor(builder -> {
            assertThat(builder.environment()).containsExactlyEntriesOf(Map.of("CI", "true"));
            assertThat(builder.command()).containsExactly("npm", "ci");
            return process;
        }, false);
        var result = executor.execute(List.of("npm", "ci"), Path.of("."), Map.of("CI", "true"), Duration.ofSeconds(1));
        assertThat(result.output()).hasSize(SystemNodeProcessExecutor.MAX_OUTPUT_BYTES);
        verify(process).destroyForcibly();
    }

    @Test
    void timeoutKillsEveryDescendantAndParentBeforeReturningAnOutage() throws Exception {
        Process process = mock(Process.class);
        ProcessHandle child = mock(ProcessHandle.class);
        ProcessHandle grandchild = mock(ProcessHandle.class);
        when(child.onExit()).thenReturn(CompletableFuture.completedFuture(child));
        when(grandchild.onExit()).thenReturn(CompletableFuture.completedFuture(grandchild));
        when(process.getInputStream()).thenReturn(new ByteArrayInputStream(new byte[0]));
        when(process.descendants()).thenReturn(Stream.of(child, grandchild));
        when(process.waitFor(anyLong(), any(TimeUnit.class))).thenReturn(false);
        var executor = new SystemNodeProcessExecutor(builder -> process, false);
        assertThatThrownBy(() -> executor.execute(List.of("npm", "ci"), Path.of("."), Map.of(), Duration.ofMillis(10)))
                .hasMessageContaining("timed out");
        var order = inOrder(grandchild, child, process);
        order.verify(grandchild).destroyForcibly();
        order.verify(child).destroyForcibly();
        order.verify(process).destroyForcibly();
    }

    @Test
    void startupFailureAndExhaustedBudgetAreOutages() {
        var executor = new SystemNodeProcessExecutor(builder -> { throw new IOException("not installed"); }, false);
        assertThatThrownBy(() -> executor.execute(List.of("npm"), Path.of("."), Map.of(), Duration.ofSeconds(1)))
                .isInstanceOf(UncheckedIOException.class);
        assertThatThrownBy(() -> executor.execute(List.of("npm"), Path.of("."), Map.of(), Duration.ZERO))
                .hasMessageContaining("timed out");
    }
}
