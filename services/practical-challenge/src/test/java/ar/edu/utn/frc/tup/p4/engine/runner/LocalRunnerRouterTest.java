package ar.edu.utn.frc.tup.p4.engine.runner;

import ar.edu.utn.frc.tup.p4.engine.toolchain.*;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import java.util.List;
import java.util.Map;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class LocalRunnerRouterTest {
    private final LocalRunnerClient javaRunner = mock(LocalRunnerClient.class);
    private final LocalNodeRunnerClient nodeRunner = mock(LocalNodeRunnerClient.class);
    private final ToolchainRegistry registry = new ToolchainRegistry(List.of(new JavaToolchainModule(),
            new JavaScriptToolchainModule(), new TypeScriptToolchainModule()));

    private LocalRunnerRouter router(boolean enabled) {
        var beans = new StaticListableBeanFactory(enabled ? Map.of("node", nodeRunner) : Map.of());
        return new LocalRunnerRouter(registry, javaRunner, beans.getBeanProvider(LocalNodeRunnerClient.class));
    }

    @Test
    void javaUsesTheIdenticalOriginalInvocationAndResultRegardlessOfNodeFlag() {
        RunnerResult expected = RunnerResult.of("exact javac message", List.of());
        when(javaRunner.run(List.of(), List.of(), "custom-java-image")).thenReturn(expected);
        for (boolean enabled : List.of(false, true)) {
            assertThat(router(enabled).run(List.of(), List.of(), "custom-java-image", ProgrammingLanguage.JAVA))
                    .isSameAs(expected);
        }
        verify(javaRunner, times(2)).run(List.of(), List.of(), "custom-java-image");
        verifyNoInteractions(nodeRunner);
    }

    @Test
    void javascriptUsesNodeWhenAvailable() {
        RunnerResult expected = RunnerResult.fromSandbox(null, List.of(), null);
        when(nodeRunner.run(List.of(), List.of(), "node-hint")).thenReturn(expected);
        assertThat(router(true).run(List.of(), List.of(), "node-hint", ProgrammingLanguage.JAVASCRIPT)).isSameAs(expected);
        verifyNoInteractions(javaRunner);
    }

    @Test
    void javascriptWithoutFlagAndLanguagesWithoutRunnersNeverEnterJava() {
        assertThatThrownBy(() -> router(false).run(List.of(), List.of(), "node", ProgrammingLanguage.JAVASCRIPT))
                .hasMessageContaining("Local runner unavailable").hasMessageContaining("enabled=true");
        assertThatThrownBy(() -> router(true).run(List.of(), List.of(), "ts", ProgrammingLanguage.TYPESCRIPT))
                .hasMessageContaining("Local runner unavailable");
        assertThatThrownBy(() -> router(true).run(List.of(), List.of(), "unknown", null))
                .hasMessageContaining("Local runner unavailable");
        verifyNoInteractions(javaRunner, nodeRunner);
    }

    @Test
    void legacyPortUsesRegistryDescriptorsAndRejectsUnknownImages() {
        RunnerResult expected = RunnerResult.of(null, List.of());
        when(javaRunner.run(List.of(), List.of(), "java-21-sandbox")).thenReturn(expected);
        assertThat(router(false).run(List.of(), List.of(), "java-21-sandbox")).isSameAs(expected);
        assertThatThrownBy(() -> router(true).run(List.of(), List.of(), "unknown"))
                .hasMessageContaining("one enabled toolchain");
    }
}
