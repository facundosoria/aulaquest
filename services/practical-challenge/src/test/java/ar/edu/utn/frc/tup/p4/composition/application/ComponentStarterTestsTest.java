package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.composition.application.ComponentStarterTests.Starter;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Component;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Task;
import ar.edu.utn.frc.tup.p4.composition.domain.ExecutionMode;
import ar.edu.utn.frc.tup.p4.composition.domain.TaskKind;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Every gradable component gets a starter hidden test the Sandbox can build: a JUnit class, a Vitest file, or an
 * MSTest class with the project descriptor and lock file the Sandbox image restores in locked mode.
 */
class ComponentStarterTestsTest {

    private static final List<Task> GRADED = List.of(new Task("run", TaskKind.RUN), new Task("test", TaskKind.TEST));

    private static Component component(String id, String technology, ExecutionFunction function,
            ExecutionMode mode, String stackId) {
        return new Component(id, technology, technology, function, mode, "components/" + id, GRADED, List.of(),
                List.of(), stackId, null);
    }

    private static Starter starterOf(Component component) {
        return ComponentStarterTests.of(component).orElseThrow();
    }

    private static String content(Starter starter, String path) {
        return starter.files().stream().filter(file -> path.equals(file.path())).map(WorkspaceFile::content)
                .findFirst().orElseThrow();
    }

    private static String sha256(String text) throws NoSuchAlgorithmException {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(text.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void aCSharpConsoleBackendGetsTheTestTheProjectAndItsLockUnderHidden() {
        Starter starter = starterOf(component("billing-api", "csharp", ExecutionFunction.BACKEND,
                ExecutionMode.CONSOLE, "csharp-console"));

        String test = "tests/components/billing-api/hidden/BillingApiStarterTests.cs";
        assertThat(starter.files()).extracting(WorkspaceFile::path).containsExactly(test,
                "tests/components/billing-api/hidden/HiddenTests.csproj",
                "tests/components/billing-api/hidden/packages.lock.json");
        assertThat(starter.entry().id()).isEqualTo("starter");
        assertThat(starter.entry().task()).isEqualTo("test");
        assertThat(starter.entry().path()).isEqualTo(test);
        assertThat(content(starter, test)).isEqualTo(String.join("\n",
                "using Microsoft.VisualStudio.TestTools.UnitTesting;", "", "namespace Exercise.Hidden;", "",
                "[TestClass]", "public class BillingApiStarterTests", "{", "    [TestMethod]",
                "    public void TheProjectRunsItsTests()", "    {", "        Assert.IsTrue(true);", "    }", "}", ""));
        assertThat(content(starter, "tests/components/billing-api/hidden/HiddenTests.csproj"))
                .contains("<ProjectReference Include=\"../../src/Exercise/Exercise.csproj\" />");
    }

    @Test
    void aCSharpServiceGetsTheDescriptorWithoutProjectReference() {
        Starter starter = starterOf(component("api", "csharp", ExecutionFunction.BACKEND,
                ExecutionMode.HTTP_SERVICE, "aspnet-core"));

        assertThat(starter.files()).extracting(WorkspaceFile::path).containsExactly(
                "tests/components/api/hidden/ApiStarterTests.cs", "tests/components/api/hidden/HiddenTests.csproj",
                "tests/components/api/hidden/packages.lock.json");
        assertThat(content(starter, "tests/components/api/hidden/HiddenTests.csproj"))
                .doesNotContain("ProjectReference").contains("MSTest.TestFramework");
    }

    /**
     * The descriptors are the bytes the Sandbox restores offline, at Sandbox develop d9b4eea8: the console pair is
     * images/dotnet10-mstest/restore/tests/hidden/{HiddenTests.csproj,packages.lock.json} and the web pair is
     * test-fixtures/fullstack-web/aspnet/tests/hidden/{HiddenTests.csproj,packages.lock.json}. A locked restore
     * refuses any other lock, so a change here must follow a change there.
     */
    @Test
    void theCSharpDescriptorsAreTheOnesTheSandboxImageRestores() throws NoSuchAlgorithmException {
        Starter console = starterOf(component("api", "csharp", ExecutionFunction.BACKEND, ExecutionMode.CONSOLE,
                null));
        Starter web = starterOf(component("api", "csharp", ExecutionFunction.BACKEND, ExecutionMode.HTTP_SERVICE,
                "aspnet-core-efcore-sqlite"));

        assertThat(sha256(content(console, "tests/components/api/hidden/HiddenTests.csproj")))
                .isEqualTo("f77faf62a15fbb45de4cd83d1f7ff00e4795cd7d04bdfb7119400e02642dd311");
        assertThat(sha256(content(console, "tests/components/api/hidden/packages.lock.json")))
                .isEqualTo("dff2595db8e6469fb1b083ed263066f9202e402432ca82be345fec38e9af424b");
        assertThat(sha256(content(web, "tests/components/api/hidden/HiddenTests.csproj")))
                .isEqualTo("a5726ed8f768e53fba4eada0e146e4ce2d85c568be5cd8c09bfe7ebc78d5d635");
        assertThat(sha256(content(web, "tests/components/api/hidden/packages.lock.json")))
                .isEqualTo("6b2d230c19516ea243d712b1f6a3f5d77158d21695cdfe667cd8884ca513ada2");
    }

    @Test
    void aTypeScriptConsoleGetsATsVitestStarter() {
        Starter starter = starterOf(component("worker", "typescript", ExecutionFunction.BACKEND,
                ExecutionMode.CONSOLE, null));

        assertThat(starter.files()).extracting(WorkspaceFile::path)
                .containsExactly("tests/components/worker/hidden/worker-starter.test.ts");
        assertThat(starter.file().content()).isEqualTo(StarterTestSources.javaScriptSource("worker"));
    }

    @Test
    void anAngularFrontendGetsNone() {
        assertThat(ComponentStarterTests.of(component("web", "angular", ExecutionFunction.FRONTEND,
                ExecutionMode.BROWSER_DEV_SERVER, null))).isEmpty();
    }

    @Test
    void javaAndJavaScriptStartersKeepTheirBytes() {
        Starter java = starterOf(component("api", "java", ExecutionFunction.BACKEND, ExecutionMode.CONSOLE, null));
        Starter javaScript = starterOf(component("api", "javascript", ExecutionFunction.BACKEND,
                ExecutionMode.CONSOLE, null));

        assertThat(java.files()).singleElement().isEqualTo(new WorkspaceFile(
                "tests/components/api/src/test/java/ar/edu/utn/hidden/ApiStarterTest.java", String.join("\n",
                        "package ar.edu.utn.hidden;", "", "import static org.junit.jupiter.api.Assertions.assertTrue;",
                        "", "import org.junit.jupiter.api.Test;", "", "class ApiStarterTest {", "", "    @Test",
                        "    void theProjectRunsItsTests() {", "        assertTrue(true);", "    }", "}", "")));
        assertThat(javaScript.files()).singleElement().isEqualTo(new WorkspaceFile(
                "tests/components/api/hidden/api-starter.test.js", String.join("\n",
                        "import { describe, expect, it } from 'vitest';", "",
                        "describe('api starter contract', () => {", "", "  it('runs the project tests', () => {", "    expect(true).toBe(true);", "  });", "});",
                        "")));
    }

    @Test
    void aComponentWhoseFolderHoldsOnlyItsOwnProjectKeepsItAndGetsNoStarter() {
        Component service = component("api", "csharp", ExecutionFunction.BACKEND, ExecutionMode.HTTP_SERVICE,
                "aspnet-core");
        CompositionDocument added = new CompositionDocument(CompositionDocument.VERSION, 1, List.of(service));
        WorkspaceFile project = new WorkspaceFile("tests/components/api/hidden/HiddenTests.csproj", "<Project/>");

        assertThat(ComponentStarterTests.addedBy(null, added, List.of(), List.of())).hasSize(1);
        assertThat(ComponentStarterTests.addedBy(null, added, List.of(), List.of(project))).isEmpty();
        assertThat(ComponentStarterTests.addedBy(null, added, List.of(project), List.of())).isEmpty();
    }

    @Test
    void aCSharpConsoleGetsItsStarterOnlyWhenItsTreeHoldsTheStudentProject() {
        Component console = component("billing", "csharp", ExecutionFunction.BACKEND, ExecutionMode.CONSOLE,
                null);
        CompositionDocument added = new CompositionDocument(CompositionDocument.VERSION, 1, List.of(console));
        WorkspaceFile project = new WorkspaceFile("components/billing/src/Exercise/Exercise.csproj", "<Project/>");
        WorkspaceFile elsewhere = new WorkspaceFile("components/billing/Exercise.csproj", "<Project/>");

        assertThat(ComponentStarterTests.addedBy(null, added, List.of(elsewhere), List.of())).isEmpty();
        assertThat(ComponentStarterTests.addedBy(null, added, List.of(project), List.of())).singleElement()
                .satisfies(starter -> assertThat(starter.files()).hasSize(3));
    }

    /**
     * Two ids that differ only by repeated hyphens get distinct classes, so
     * a suite selecting one starter never resolves to the other's folder.
     * Ids without repeated hyphens keep the class they always had.
     */
    @Test
    void idsThatDifferOnlyByRepeatedHyphensGetDistinctStarterClasses() {
        String single = starterOf(component("my-api", "java", ExecutionFunction.BACKEND, ExecutionMode.CONSOLE,
                null)).file().path();
        String doubled = starterOf(component("my--api", "java", ExecutionFunction.BACKEND, ExecutionMode.CONSOLE,
                null)).file().path();
        Starter cSharp = starterOf(component("my--api", "csharp", ExecutionFunction.BACKEND,
                ExecutionMode.HTTP_SERVICE, "aspnet-core"));

        assertThat(single).endsWith("/MyApiStarterTest.java");
        assertThat(doubled).endsWith("/My_ApiStarterTest.java");
        assertThat(cSharp.file().path()).endsWith("/My_ApiStarterTests.cs");
        assertThat(cSharp.file().content()).contains("public class My_ApiStarterTests");
        assertThat(StarterSuites.selector(starterOf(component("my--api", "java", ExecutionFunction.BACKEND,
                ExecutionMode.CONSOLE, null)))).contains("ar.edu.utn.hidden.My_ApiStarterTest");
    }

    /**
     * The C# descriptors load on the first C# starter, so a build that
     * lacks them still starts every other technology.
     */
    @Test
    void aMissingCSharpResourceBreaksOnlyTheCSharpStarters() throws Exception {
        ClassLoader isolated = new WithoutCSharpResources(getClass().getClassLoader());
        Class<?> starters = Class.forName(ComponentStarterTests.class.getName(), true, isolated);
        Method of = starters.getMethod("of", Component.class);

        assertThat((Optional<?>) of.invoke(null, component("api", "java", ExecutionFunction.BACKEND,
                ExecutionMode.CONSOLE, null))).isPresent();
        assertThat((Optional<?>) of.invoke(null, component("api", "javascript", ExecutionFunction.BACKEND,
                ExecutionMode.CONSOLE, null))).isPresent();
        assertThat((Optional<?>) of.invoke(null, component("web", "typescript", ExecutionFunction.FRONTEND,
                ExecutionMode.BROWSER_DEV_SERVER, "vite-react"))).isPresent();
        assertThatThrownBy(() -> of.invoke(null, component("api", "csharp", ExecutionFunction.BACKEND,
                ExecutionMode.HTTP_SERVICE, "aspnet-core"))).isInstanceOf(InvocationTargetException.class);
    }

    /**
     * Loads the starter classes again, apart from the ones the other
     * tests use, from a class path that has no C# descriptor.
     */
    private static final class WithoutCSharpResources extends ClassLoader {

        WithoutCSharpResources(ClassLoader parent) {
            super(parent);
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            boolean own = name.startsWith(ComponentStarterTests.class.getName())
                    || name.startsWith(StarterTestSources.class.getName());
            if (!own) {
                return super.loadClass(name, resolve);
            }
            synchronized (getClassLoadingLock(name)) {
                Class<?> loaded = findLoadedClass(name);
                if (loaded != null) {
                    return loaded;
                }
                try (InputStream in = getParent().getResourceAsStream(name.replace('.', '/') + ".class")) {
                    if (in == null) {
                        throw new ClassNotFoundException(name);
                    }
                    byte[] bytes = in.readAllBytes();
                    return defineClass(name, bytes, 0, bytes.length);
                } catch (IOException unreadable) {
                    throw new ClassNotFoundException(name, unreadable);
                }
            }
        }

        @Override
        public URL getResource(String name) {
            return name.startsWith("composition/starters/csharp/") ? null : super.getResource(name);
        }
    }
}
