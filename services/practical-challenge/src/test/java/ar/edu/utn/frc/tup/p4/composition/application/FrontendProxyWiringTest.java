package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentScaffoldPlanner.Chosen;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentScaffoldPlanner.PlanContext;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentScaffoldPlanner.ScaffoldIntent;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentScaffoldPlanner.ScaffoldProposal;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentTemplateSources.TemplateSource;
import ar.edu.utn.frc.tup.p4.composition.application.InitialCompositionPlanner.Stack;
import ar.edu.utn.frc.tup.p4.composition.application.InitialCompositionPlanner.StackChoice;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Component;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Dependency;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionLimits;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionValidator;
import ar.edu.utn.frc.tup.p4.composition.domain.DependencyKind;
import ar.edu.utn.frc.tup.p4.composition.domain.ExecutionMode;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A frontend added beside exactly one HTTP backend reaches it: the proxy target of its dev server names the backend
 * component and its port, and the frontend depends on the backend. Zero or several HTTP backends leave the frontend
 * as its template wrote it.
 */
class FrontendProxyWiringTest {

    private static final String SHA = "0123456789abcdef0123456789abcdef01234567";

    private static final String PROXY_JSON = """
            {
              "/api": {
                "target": "http://backend:8080",
                "secure": false,
                "changeOrigin": true
              }
            }
            """;

    private static final String PROXY_JS = """
            {
              "/api": { "target": "http://backend:8080", "secure": false, "changeOrigin": true }
            }
            """;

    private static final String VITE = """
            import { defineConfig } from 'vite';
            export default defineConfig({
              server: { proxy: { '/api': { target: 'http://localhost:8080', changeOrigin: true } } },
              define: { docs: 'https://vitejs.dev/config/' }
            });
            """;

    private static final String VITE_SHORT = """
            export default { server: { proxy: { "/api": "http://localhost:3000" } } };
            """;

    private static final String VITE_ENV = """
            import { defineConfig } from 'vite';
            const target = process.env.TPI_API_TARGET;
            if (!target) {
              console.warn('[vite.config] TPI_API_TARGET is not set, so requests to /api are not proxied.');
            }
            const proxy = target ? { '/api': { target, changeOrigin: true } } : undefined;
            export default defineConfig({ server: { proxy } });
            """;

    private static final String PROXY_ENV_JS = """
            const target = process.env.TPI_API_TARGET;
            module.exports = target ? { '/api': { target, secure: false, changeOrigin: true } } : {};
            """;

    private static final Function<Component, OptionalInt> PORTS = component -> "csharp".equals(
            component.technologyId()) ? OptionalInt.of(5000) : OptionalInt.of(8080);

    private static String backend(String id, String mode, String stack) {
        return "{\"id\": \"" + id + "\", \"technology_id\": \"java\", \"runtime_ref\": \"java\","
                + " \"function\": \"BACKEND\", \"mode\": \"" + mode + "\", \"root\": \"components/" + id + "\","
                + " \"tasks\": [{\"id\": \"run\", \"kind\": \"RUN\"}, {\"id\": \"test\", \"kind\": \"TEST\"}],"
                + " \"depends_on\": [], \"tests\": []" + (stack == null ? "" : ", \"stack_id\": \"" + stack + "\"")
                + "}";
    }

    private static String draft(String... components) {
        return "{\"composition_version\": 2, \"catalog_version\": 1, \"components\": [" + String.join(",", components)
                + "]}";
    }

    private static ScaffoldProposal addFrontend(String technology, String draft, List<WorkspaceFile> template,
            Function<Component, OptionalInt> ports) {
        return new ComponentScaffoldPlanner(new CompositionLimits(6)).plan(new PlanContext(
                new ScaffoldIntent(technology, ExecutionFunction.FRONTEND, "shop", "shop"), draft,
                Set.of(CompositionDocument.PATH), new Chosen("node", ExecutionMode.BROWSER_DEV_SERVER),
                TemplateSource.of("Org/frontend", SHA, ""), () -> template, List.of(), document -> List.of(), null,
                ports, null));
    }

    private static List<WorkspaceFile> template() {
        return List.of(new WorkspaceFile("package.json", "{}"), new WorkspaceFile("proxy.conf.json", PROXY_JSON),
                new WorkspaceFile("proxy.conf.js", PROXY_JS), new WorkspaceFile("vite.config.js", VITE),
                new WorkspaceFile("src/proxy.conf.json", PROXY_JSON));
    }

    private static Map<String, String> files(ScaffoldProposal proposal) {
        return proposal.files().stream().collect(java.util.stream.Collectors.toMap(WorkspaceFile::path,
                WorkspaceFile::content));
    }

    private static Component added(ScaffoldProposal proposal) {
        CompositionDocument document = CompositionParser.parsePublic(proposal.files().get(0).content()
                .getBytes(StandardCharsets.UTF_8)).document();
        return document.components().get(document.components().size() - 1);
    }

    @Test
    void aFrontendBesideOneHttpBackendProxiesToItAndDependsOnIt() {
        ScaffoldProposal proposal = addFrontend("angular", draft(backend("api", "HTTP_SERVICE", "spring-boot")),
                template(), PORTS);

        assertThat(proposal.proposed()).isTrue();
        Map<String, String> files = files(proposal);
        assertThat(files.get("shop/proxy.conf.json")).isEqualTo(PROXY_JSON.replace("http://backend:8080",
                "http://api:8080"));
        assertThat(files.get("shop/proxy.conf.js")).isEqualTo(PROXY_JS.replace("http://backend:8080",
                "http://api:8080"));
        assertThat(files.get("shop/vite.config.js")).isEqualTo(VITE.replace("http://localhost:8080",
                "http://api:8080"));
        assertThat(files.get("shop/src/proxy.conf.json")).isEqualTo(PROXY_JSON);
        assertThat(added(proposal).dependsOn()).containsExactly(new Dependency("api", DependencyKind.HTTP_API,
                "/api"));
        CompositionDocument document = CompositionParser.parsePublic(proposal.files().get(0).content()
                .getBytes(StandardCharsets.UTF_8)).document();
        assertThat(CompositionValidator.validate(document, new CompositionLimits(6))).isEmpty();
    }

    @Test
    void theBackendPortIsTheConfiguredPortOfItsTechnology() {
        String csharp = backend("orders", "HTTP_SERVICE", null).replace("\"java\"", "\"csharp\"")
                .replace("\"runtime_ref\": \"csharp\"", "\"runtime_ref\": \"dotnet\"");

        ScaffoldProposal proposal = addFrontend("javascript", draft(csharp), List.of(
                new WorkspaceFile("package.json", "{}"), new WorkspaceFile("vite.config.ts", VITE_SHORT)), PORTS);

        assertThat(files(proposal).get("shop/vite.config.ts")).isEqualTo(VITE_SHORT.replace("http://localhost:3000",
                "http://orders:5000"));
        assertThat(added(proposal).dependsOn()).containsExactly(new Dependency("orders", DependencyKind.HTTP_API,
                "/api"));
    }

    @Test
    void aProxyThatReadsItsTargetFromTheEnvironmentIsLeftAsIsButStillRecordsTheDependency() {
        ScaffoldProposal proposal = addFrontend("javascript", draft(backend("api", "HTTP_SERVICE", "spring-boot")),
                List.of(new WorkspaceFile("package.json", "{}"), new WorkspaceFile("vite.config.js", VITE_ENV)),
                PORTS);

        assertThat(files(proposal).get("shop/vite.config.js")).isEqualTo(VITE_ENV);
        assertThat(added(proposal).dependsOn()).containsExactly(new Dependency("api", DependencyKind.HTTP_API,
                "/api"));
    }

    @Test
    void anAngularProxyThatReadsItsTargetFromTheEnvironmentIsLeftAsIsButStillRecordsTheDependency() {
        ScaffoldProposal proposal = addFrontend("angular", draft(backend("api", "HTTP_SERVICE", "spring-boot")),
                List.of(new WorkspaceFile("package.json", "{}"), new WorkspaceFile("proxy.conf.js", PROXY_ENV_JS)),
                PORTS);

        assertThat(files(proposal).get("shop/proxy.conf.js")).isEqualTo(PROXY_ENV_JS);
        assertThat(added(proposal).dependsOn()).containsExactly(new Dependency("api", DependencyKind.HTTP_API,
                "/api"));
    }

    @Test
    void anEnvironmentProxyBesideSeveralBackendsIsLeftAsIs() {
        ScaffoldProposal proposal = addFrontend("javascript", draft(backend("api", "HTTP_SERVICE", "spring-boot"),
                backend("orders", "HTTP_SERVICE", null)), List.of(new WorkspaceFile("vite.config.js", VITE_ENV)),
                PORTS);

        assertThat(files(proposal).get("shop/vite.config.js")).isEqualTo(VITE_ENV);
        assertThat(added(proposal).dependsOn()).isEmpty();
    }

    @Test
    void withoutAnHttpBackendTheFrontendIsLeftAsItsTemplateWroteIt() {
        ScaffoldProposal proposal = addFrontend("angular", draft(backend("api", "CONSOLE", null)), template(),
                PORTS);

        assertThat(files(proposal).get("shop/proxy.conf.json")).isEqualTo(PROXY_JSON);
        assertThat(files(proposal).get("shop/vite.config.js")).isEqualTo(VITE);
        assertThat(added(proposal).dependsOn()).isEmpty();
    }

    @Test
    void withSeveralHttpBackendsTheFrontendIsLeftAsItsTemplateWroteIt() {
        ScaffoldProposal proposal = addFrontend("angular", draft(backend("api", "HTTP_SERVICE", "spring-boot"),
                backend("orders", "HTTP_SERVICE", null)), template(), PORTS);

        assertThat(files(proposal).get("shop/proxy.conf.json")).isEqualTo(PROXY_JSON);
        assertThat(added(proposal).dependsOn()).isEmpty();
    }

    @Test
    void withoutAKnownPortTheFrontendIsLeftAsItsTemplateWroteIt() {
        ScaffoldProposal proposal = addFrontend("angular", draft(backend("api", "HTTP_SERVICE", "spring-boot")),
                template(), component -> OptionalInt.empty());

        assertThat(files(proposal).get("shop/proxy.conf.json")).isEqualTo(PROXY_JSON);
        assertThat(added(proposal).dependsOn()).isEmpty();
    }

    @Test
    void aFrontendWithoutAProxyPrefixStartsAfterTheBackend() {
        ScaffoldProposal proposal = addFrontend("angular", draft(backend("api", "HTTP_SERVICE", "spring-boot")),
                List.of(new WorkspaceFile("package.json", "{}")), PORTS);

        assertThat(added(proposal).dependsOn()).containsExactly(new Dependency("api", DependencyKind.START_AFTER,
                null));
    }

    @Test
    void anAddedBackendLeavesTheFrontendsOfTheDraftAlone() {
        ScaffoldProposal proposal = new ComponentScaffoldPlanner(new CompositionLimits(6)).plan(new PlanContext(
                new ScaffoldIntent("java", ExecutionFunction.BACKEND, "orders", "orders"),
                CompositionParserTest.fixture("java-angular-v1-isomorphic.json"), Set.of(CompositionDocument.PATH),
                new Chosen("java", ExecutionMode.HTTP_SERVICE), TemplateSource.of("Org/java", SHA, ""),
                () -> List.of(new WorkspaceFile("pom.xml", "<project/>"), new WorkspaceFile("proxy.conf.json",
                        PROXY_JSON)), List.of(), document -> List.of(), null, PORTS, null));

        assertThat(files(proposal).get("orders/proxy.conf.json")).isEqualTo(PROXY_JSON);
        assertThat(added(proposal).dependsOn()).isEmpty();
    }

    @Test
    void aFrontendDerivedBesideAStackedBackendProxiesToIt() {
        Map<String, String> draftFiles = Map.of("frontend/proxy.conf.json", PROXY_JSON,
                "frontend/vite.config.js", VITE, "frontend/package.json", "{}");
        ScaffoldProposal proposal = new InitialCompositionPlanner(new CompositionLimits(6)).plan(
                new Stack(ProgrammingLanguage.JAVA, FrontendKind.JAVASCRIPT, null), 1,
                part -> Optional.of(new Chosen("java".equals(part.technologyId()) ? "java" : "node", part.mode())),
                null, Set.of("pom.xml", "frontend/package.json", "frontend/proxy.conf.json",
                        "frontend/vite.config.js"),
                (technology, function) -> "java".equals(technology) ? List.of("pom.xml") : List.of("package.json"),
                new StackChoice("spring-boot", document -> List.of(), path -> Optional.ofNullable(
                        draftFiles.get(path)), PORTS));

        assertThat(proposal.proposed()).isTrue();
        Map<String, String> files = files(proposal);
        assertThat(files.get("frontend/proxy.conf.json")).isEqualTo(PROXY_JSON.replace("http://backend:8080",
                "http://api:8080"));
        assertThat(files.get("frontend/vite.config.js")).isEqualTo(VITE.replace("http://localhost:8080",
                "http://api:8080"));
        assertThat(files).doesNotContainKey("frontend/package.json");
        CompositionDocument document = CompositionParser.parsePublic(proposal.files().get(0).content()
                .getBytes(StandardCharsets.UTF_8)).document();
        assertThat(document.components().get(1).dependsOn()).containsExactly(new Dependency("api",
                DependencyKind.HTTP_API, "/api"));
    }

    @Test
    void aFrontendDerivedWithoutAnHttpBackendIsLeftAlone() {
        Map<String, String> draftFiles = Map.of("frontend/proxy.conf.json", PROXY_JSON);
        ScaffoldProposal proposal = new InitialCompositionPlanner(new CompositionLimits(6)).plan(
                new Stack(ProgrammingLanguage.JAVA, FrontendKind.ANGULAR, null), 1,
                part -> Optional.of(new Chosen("java".equals(part.technologyId()) ? "java" : "node", part.mode())),
                null, Set.of("pom.xml", "frontend/package.json", "frontend/proxy.conf.json"),
                (technology, function) -> "java".equals(technology) ? List.of("pom.xml") : List.of("package.json"),
                new StackChoice(null, document -> List.of(), path -> Optional.ofNullable(draftFiles.get(path)),
                        PORTS));

        assertThat(proposal.proposed()).isTrue();
        assertThat(proposal.files()).extracting(WorkspaceFile::path).containsExactly(CompositionDocument.PATH);
        CompositionDocument document = CompositionParser.parsePublic(proposal.files().get(0).content()
                .getBytes(StandardCharsets.UTF_8)).document();
        assertThat(document.components().get(1).dependsOn()).isEmpty();
    }
}
