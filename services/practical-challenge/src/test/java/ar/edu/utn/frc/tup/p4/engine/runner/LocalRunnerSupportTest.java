package ar.edu.utn.frc.tup.p4.engine.runner;

import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.sandbox.FileContent;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Compilation and subprocess mechanics of the local runner. It needs a JDK,
 * like the engine does, because it really compiles and runs the instructor's
 * suite. It depends on the JUnit console jar that Surefire exposes through the
 * {@code junit.console.jar} system property, so it is skipped outside Maven
 * (for example in an IDE) instead of failing on the missing jar.
 */
@EnabledIfSystemProperty(named = LocalRunnerSupport.JUNIT_CONSOLE_JAR_PROPERTY, matches = ".+")
class LocalRunnerSupportTest {

    private static final String MAIN = """
            package demo;

            public class Main {
                public static int add(int a, int b) {
                    return a + b;
                }
            }
            """;

    private static final String PASSING_SUITE = """
            package demo;

            import static org.junit.jupiter.api.Assertions.assertEquals;

            import org.junit.jupiter.api.Test;

            class SolveTest {

                @Test
                void adds() {
                    assertEquals(4, Main.add(2, 2));
                }
            }
            """;

    @Test
    void writesTheSourcesAndNamesTheTopLevelTestClasses() throws Exception {
        LocalRunnerSupport.Workspace workspace = null;
        try {
            workspace = LocalRunnerSupport.prepareWorkspace(
                    List.of(source("demo/Main.java", MAIN)),
                    List.of(test("demo/SolveTest.java", PASSING_SUITE)));

            assertEquals(List.of("demo.SolveTest"), workspace.getTestClassNames());
            assertTrue(Files.exists(workspace.getSourcesDir().resolve("demo/Main.java")));
            assertTrue(Files.exists(workspace.getSourcesDir().resolve("demo/SolveTest.java")));
            assertTrue(Files.isDirectory(workspace.getClassesDir()));
            assertTrue(Files.isDirectory(workspace.getReportsDir()));
        } finally {
            delete(workspace);
        }
    }

    @Test
    void compilesAndRunsTheInstructorSuiteInASubprocess() throws Exception {
        LocalRunnerSupport.Workspace workspace = null;
        try {
            workspace = LocalRunnerSupport.prepareWorkspace(
                    List.of(source("demo/Main.java", MAIN)),
                    List.of(test("demo/SolveTest.java", PASSING_SUITE)));

            assertNull(LocalRunnerSupport.compile(workspace, LocalRunnerSupport.junitConsoleJar()));

            List<CaseResult> results = LocalRunnerSupport.runSuite(workspace, LocalRunnerSupport.junitConsoleJar());

            assertEquals(1, results.size());
            assertTrue(results.get(0).isPassed());
        } finally {
            delete(workspace);
        }
    }

    @Test
    void returnsTheCompilerDiagnosticsWhenTheSourceDoesNotCompile() throws Exception {
        LocalRunnerSupport.Workspace workspace = null;
        try {
            workspace = LocalRunnerSupport.prepareWorkspace(
                    List.of(source("demo/Main.java",
                            "package demo;\npublic class Main { int x = \"text\"; }\n")),
                    List.of());

            String diagnostics = LocalRunnerSupport.compile(workspace, LocalRunnerSupport.junitConsoleJar());

            assertTrue(diagnostics.contains("error:"));
            assertFalse(diagnostics.contains("engine-local-run"));
        } finally {
            delete(workspace);
        }
    }

    @Test
    void namesNoTestClassesWhenTheTestSourceCannotBeParsed() throws Exception {
        LocalRunnerSupport.Workspace workspace = null;
        try {
            workspace = LocalRunnerSupport.prepareWorkspace(List.of(),
                    List.of(test("demo/Broken.java", "class {")));

            assertTrue(workspace.getTestClassNames().isEmpty());
        } finally {
            delete(workspace);
        }
    }

    @Test
    void refusesASourcePathThatEscapesTheWorkspace() {
        SourceFile escaping = source("../escape.java", "class Escape {}");

        assertThrows(IllegalArgumentException.class,
                () -> LocalRunnerSupport.prepareWorkspace(List.of(escaping), List.of()));
    }

    @Test
    void deletesTheWholeWorkspaceTree() throws Exception {
        LocalRunnerSupport.Workspace workspace = LocalRunnerSupport.prepareWorkspace(
                List.of(source("demo/Main.java", MAIN)), List.of());
        Path root = workspace.getRoot();
        assertTrue(Files.exists(root));

        LocalRunnerSupport.deleteRecursively(root);

        assertFalse(Files.exists(root));
    }

    @Test
    void locatesTheConsoleLauncherJarFromTheConfiguredProperty() {
        String configured = System.getProperty(LocalRunnerSupport.JUNIT_CONSOLE_JAR_PROPERTY);
        Path jar = LocalRunnerSupport.junitConsoleJar();

        assertEquals(Path.of(configured), jar);
        assertTrue(Files.exists(jar));
    }

    private static void delete(LocalRunnerSupport.Workspace workspace) {
        if (workspace != null) {
            LocalRunnerSupport.deleteRecursively(workspace.getRoot());
        }
    }

    private static SourceFile source(String path, String content) {
        return SourceFile.builder().path(path).content(content).build();
    }

    private static FileContent test(String path, String content) {
        return FileContent.builder().path(path).content(content).build();
    }
}
