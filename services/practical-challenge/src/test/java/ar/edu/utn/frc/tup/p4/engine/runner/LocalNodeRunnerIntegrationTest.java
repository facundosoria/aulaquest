package ar.edu.utn.frc.tup.p4.engine.runner;

import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.sandbox.FileContent;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import static org.assertj.core.api.Assertions.*;

/**
 * Runs real Node, npm and Vitest, which installs packages from the network, so it
 * only runs when asked for with {@code -Dlocal.node.integration=true}: the build
 * and the CI never depend on a registry.
 */
class LocalNodeRunnerIntegrationTest {
    @Test
    void runsRealVitestAndTheJavaScriptEngineWithoutAStaticAnalyzer() throws Exception {
        Assumptions.assumeTrue(Boolean.getBoolean("local.node.integration"),
                "Opt in with -Dlocal.node.integration=true");
        var executor = new SystemNodeProcessExecutor();
        try {
            for (String executable : List.of("node", "npm", "npx")) {
                var tool = executor.execute(List.of(executable, "--version"), Path.of("."), System.getenv(),
                        Duration.ofSeconds(10));
                Assumptions.assumeTrue(tool.exitCode() == 0, "Node/npm/npx are required");
                if ("node".equals(executable)) {
                    int major = Integer.parseInt(tool.output().strip().substring(1).split("[.]")[0]);
                    Assumptions.assumeTrue(major >= 22, "Vitest fixture requires Node 22 or newer");
                }
            }
        } catch (RuntimeException unavailable) {
            Assumptions.abort("Node/npm/npx are unavailable: " + unavailable.getClass().getSimpleName());
        }
        try (HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build()) {
            var response = client.send(HttpRequest.newBuilder(URI.create("https://registry.npmjs.org/vitest"))
                    .timeout(Duration.ofSeconds(10)).GET().build(), HttpResponse.BodyHandlers.discarding());
            Assumptions.assumeTrue(response.statusCode() == 200, "npm registry network is required");
        } catch (java.io.IOException noNetwork) {
            Assumptions.abort("npm registry network unavailable");
        }
        List<SourceFile> files = List.of(resource("package.json"), resource("package-lock.json"),
                SourceFile.builder().path("src/index.js").content("export const add = (a,b) => a+b;").build());
        List<FileContent> tests = List.of(FileContent.builder().path("visible/index.test.js")
                .content("import {it,expect} from 'vitest'; import {add} from '../src/index.js';"
                        + "it('adds',()=>expect(add(1,1)).toBe(2)); it.skip('later',()=>{});").build(),
                FileContent.builder().path("tests/hidden/index.spec.js")
                        .content("import {it,expect} from 'vitest'; import {add} from '../../src/index.js';"
                                + "it('hidden assertion',()=>expect(add(2,2)).toBe(5));").build());
        LocalNodeRunnerClient runner = new LocalNodeRunnerClient(180);
        LocalNodeEngineTest.assertHalfPassed(LocalNodeEngineTest.engine(new LocalRunnerRouter(
                new ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry(List.of(
                        new ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule(),
                        new ar.edu.utn.frc.tup.p4.engine.toolchain.JavaScriptToolchainModule())),
                new LocalRunnerClient(), new org.springframework.beans.factory.support.StaticListableBeanFactory(
                        java.util.Map.of("node", runner)).getBeanProvider(LocalNodeRunnerClient.class)))
                .evaluate("real-node", files, tests, LocalNodeEngineTest.profile()));
    }

    private SourceFile resource(String name) throws Exception {
        try (var stream = getClass().getResourceAsStream("/demo/javascript/" + name)) {
            return SourceFile.builder().path(name).content(new String(stream.readAllBytes(), StandardCharsets.UTF_8)).build();
        }
    }
}
