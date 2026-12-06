package ar.edu.utn.frc.tup.p4.engine.runner;

import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.kafka.JunitReportParser;
import ar.edu.utn.frc.tup.p4.sandbox.FileContent;

import com.github.javaparser.JavaParser;
import com.github.javaparser.ParseResult;
import com.github.javaparser.ast.CompilationUnit;

import lombok.Value;

import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.ProcessBuilder.Redirect;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Compilation and subprocess mechanics behind {@link LocalRunnerClient}: it
 * writes the solution and the instructor's JUnit sources into a temp
 * workspace, compiles them with javac and runs the suite with the JUnit
 * console launcher in a subprocess. The launcher's XML report is read with
 * the same parser the sandbox results use, so both paths grade alike.
 * DEV/TESTING ONLY: it does not isolate the code it runs.
 */
@SuppressWarnings({"PMD.GodClass", "PMD.CommentSize"})
final class LocalRunnerSupport {

    /**
     * Wall-clock budget of the whole suite run; past it the subprocess is killed.
     */
    private static final long SUITE_TIMEOUT_MS = 60_000;

    /**
     * Extension a source file needs to be picked up by javac.
     */
    private static final String JAVA_FILE_SUFFIX = ".java";

    /**
     * Fully qualified name of the JUnit console launcher's entry point.
     */
    private static final String CONSOLE_LAUNCHER_CLASS = "org.junit.platform.console.ConsoleLauncher";

    /**
     * System property that gives the path of the JUnit console launcher jar.
     */
    static final String JUNIT_CONSOLE_JAR_PROPERTY = "junit.console.jar";

    /**
     * Reads the JUnit XML reports the launcher writes.
     */
    private static final JunitReportParser REPORT_PARSER = new JunitReportParser();

    private LocalRunnerSupport() {
    }

    /**
     * Writes the solution and the test sources into a fresh temp workspace.
     * @param files the solution's source files
     * @param testFiles the instructor's test sources, already at their runnable paths
     * @return the workspace, to be deleted by the caller
     */
    static Workspace prepareWorkspace(List<SourceFile> files, List<FileContent> testFiles) {
        try {
            Path root = Files.createTempDirectory("engine-local-run-");
            Path sourcesDir = Files.createDirectory(root.resolve("sources"));
            Path classesDir = Files.createDirectory(root.resolve("classes"));
            Path reportsDir = Files.createDirectory(root.resolve("reports"));
            for (SourceFile file : files) {
                writeSource(sourcesDir, file.getPath(), file.getContent());
            }
            for (FileContent testFile : testFiles) {
                writeSource(sourcesDir, testFile.getPath(), testFile.getContent());
            }
            return new Workspace(root, sourcesDir, classesDir, reportsDir, testClassNamesOf(testFiles));
        } catch (IOException ioException) {
            throw new UncheckedIOException("Could not prepare the local runner workspace.", ioException);
        }
    }

    /**
     * Names the top-level classes of the test sources, so the launcher runs
     * exactly those. The launcher's classpath scan does not reach the default
     * package, where the instructor's tests usually live.
     * @param testFiles the instructor's test sources
     * @return the fully qualified names of their top-level classes
     */
    private static List<String> testClassNamesOf(List<FileContent> testFiles) {
        return testFiles.stream()
                .flatMap(testFile -> classNamesOf(testFile.getContent()).stream())
                .toList();
    }

    private static List<String> classNamesOf(String content) {
        ParseResult<CompilationUnit> result = new JavaParser().parse(content);
        if (!result.isSuccessful() || result.getResult().isEmpty()) {
            return List.of();
        }
        CompilationUnit unit = result.getResult().get();
        String packagePrefix = unit.getPackageDeclaration().map(pd -> pd.getNameAsString() + ".").orElse("");
        return unit.getTypes().stream()
                .map(type -> packagePrefix + type.getNameAsString())
                .toList();
    }

    /**
     * Deletes the workspace and everything under it.
     * @param root the root of the workspace
     */
    static void deleteRecursively(Path root) {
        try (Stream<Path> walk = Files.walk(root)) {
            walk.sorted(Comparator.reverseOrder()).forEach(LocalRunnerSupport::deleteQuietly);
        } catch (IOException ioException) {
            logSwallowedIoException();
        }
    }

    /**
     * Compiles every source of the workspace against the JUnit API.
     * @param workspace the workspace to compile
     * @param junitJar the JUnit console launcher jar, which carries the JUnit API
     * @return the compiler's diagnostics, or {@code null} if it compiled
     */
    static String compile(Workspace workspace, Path junitJar) {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) {
            throw new IllegalStateException("No system Java compiler is available; run this on a JDK, not a JRE.");
        }
        DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        List<Path> sourceFiles = listJavaFiles(workspace.getSourcesDir());
        try (StandardJavaFileManager fileManager =
                compiler.getStandardFileManager(diagnostics, null, StandardCharsets.UTF_8)) {
            Iterable<? extends JavaFileObject> units = fileManager.getJavaFileObjectsFromPaths(sourceFiles);
            List<String> options = List.of("-d", workspace.getClassesDir().toString(),
                    "-cp", junitJar.toString());
            JavaCompiler.CompilationTask task = compiler.getTask(null, fileManager, diagnostics, options, null, units);
            boolean success = Boolean.TRUE.equals(task.call());
            return success ? null : formatDiagnostics(diagnostics);
        } catch (IOException ioException) {
            throw new UncheckedIOException("Could not close the compiler's file manager.", ioException);
        }
    }

    /**
     * Runs the compiled suite with the JUnit console launcher in a subprocess,
     * and reads the outcome of every test method from its XML report.
     * @param workspace the compiled workspace
     * @param junitJar the JUnit console launcher jar
     * @return one result per test method that ran
     * @throws IllegalStateException if the suite does not finish in time or writes no report
     */
    static List<CaseResult> runSuite(Workspace workspace, Path junitJar) {
        Process process = startSuite(workspace, junitJar);
        try {
            if (!process.waitFor(SUITE_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
                process.destroyForcibly();
                throw new IllegalStateException("The local test suite did not finish within the time limit.");
            }
        } catch (InterruptedException interruptedException) {
            Thread.currentThread().interrupt();
            process.destroyForcibly();
            throw new IllegalStateException("The local test suite was interrupted.", interruptedException);
        }
        return readReports(workspace.getReportsDir());
    }

    /**
     * Locates the JUnit console launcher jar: the path given by the
     * {@link #JUNIT_CONSOLE_JAR_PROPERTY} property when set (the test build
     * uses it, since the jar is kept off the test classpath), otherwise the
     * runtime classpath, without referencing its classes at compile time.
     * @return the path of the jar
     */
    static Path junitConsoleJar() {
        String configured = System.getProperty(JUNIT_CONSOLE_JAR_PROPERTY);
        if (configured != null && !configured.isBlank()) {
            return Path.of(configured);
        }
        try {
            Class<?> launcher = Class.forName(CONSOLE_LAUNCHER_CLASS);
            return Path.of(launcher.getProtectionDomain().getCodeSource().getLocation().toURI());
        } catch (ClassNotFoundException | URISyntaxException | NullPointerException missing) {
            throw new IllegalStateException("The JUnit console launcher is not on the classpath.", missing);
        }
    }

    private static Process startSuite(Workspace workspace, Path junitJar) {
        try {
            List<String> command = new ArrayList<>(List.of(javaExecutable(), "-cp", junitJar.toString(),
                    CONSOLE_LAUNCHER_CLASS, "execute",
                    "-cp", workspace.getClassesDir().toString(),
                    "--reports-dir", workspace.getReportsDir().toString(),
                    "--details=none", "--disable-banner"));
            workspace.getTestClassNames().forEach(name -> command.addAll(List.of("--select-class", name)));
            return new ProcessBuilder(command)
                    .redirectErrorStream(true)
                    .redirectOutput(Redirect.DISCARD)
                    .start();
        } catch (IOException ioException) {
            throw new UncheckedIOException("Could not start the JUnit console launcher.", ioException);
        }
    }

    private static List<CaseResult> readReports(Path reportsDir) {
        try (Stream<Path> files = Files.list(reportsDir)) {
            List<Path> reports = files.filter(path -> REPORT_PARSER.isReport(path.getFileName().toString()))
                    .sorted()
                    .toList();
            if (reports.isEmpty()) {
                throw new IllegalStateException("The local test suite wrote no JUnit report.");
            }
            return reports.stream()
                    .flatMap(report -> parseReport(report).stream())
                    .toList();
        } catch (IOException ioException) {
            throw new UncheckedIOException("Could not read the JUnit reports.", ioException);
        }
    }

    private static List<CaseResult> parseReport(Path report) {
        try {
            String base64 = Base64.getEncoder().encodeToString(Files.readAllBytes(report));
            return REPORT_PARSER.parse(report.getFileName().toString(), base64);
        } catch (IOException ioException) {
            throw new UncheckedIOException("Could not read the JUnit report " + report.getFileName() + ".",
                    ioException);
        }
    }

    private static void writeSource(Path sourcesDir, String relativePath, String content) throws IOException {
        Path target = safeResolve(sourcesDir, relativePath);
        Files.createDirectories(target.getParent());
        Files.writeString(target, content, StandardCharsets.UTF_8);
    }

    private static Path safeResolve(Path root, String relativePath) {
        Path resolved = root.resolve(relativePath).normalize();
        if (!resolved.startsWith(root)) {
            throw new IllegalArgumentException("Unsafe file path outside the workspace: " + relativePath);
        }
        return resolved;
    }

    private static List<Path> listJavaFiles(Path sourcesDir) {
        try (Stream<Path> walk = Files.walk(sourcesDir)) {
            return walk.filter(Files::isRegularFile)
                    .filter(path -> path.toString().endsWith(JAVA_FILE_SUFFIX))
                    .toList();
        } catch (IOException ioException) {
            throw new UncheckedIOException("Could not list the workspace's source files.", ioException);
        }
    }

    /**
     * One line per error, as {@code File.java:line:column: error: message}:
     * the shape the feedback reads. The temp directory of the run and the
     * echoed source line are left out.
     *
     * @param diagnostics the diagnostics the compiler collected
     * @return the errors, one per line
     */
    private static String formatDiagnostics(DiagnosticCollector<JavaFileObject> diagnostics) {
        List<Diagnostic<? extends JavaFileObject>> all = diagnostics.getDiagnostics();
        List<Diagnostic<? extends JavaFileObject>> errors = all.stream()
                .filter(diagnostic -> diagnostic.getKind() == Diagnostic.Kind.ERROR)
                .toList();
        return (errors.isEmpty() ? all : errors).stream()
                .map(LocalRunnerSupport::formatDiagnostic)
                .collect(Collectors.joining(System.lineSeparator()));
    }

    private static String formatDiagnostic(Diagnostic<? extends JavaFileObject> diagnostic) {
        String[] lines = diagnostic.getMessage(Locale.ENGLISH).replace("java.lang.", "").split("\\R");
        String message = lines.length > 1 ? lines[0] + " (" + lines[1].strip() + ")" : lines[0];
        String file = diagnostic.getSource() == null ? "" : baseNameOf(diagnostic.getSource().getName());
        String position = diagnostic.getLineNumber() < 0 ? ""
                : ":" + diagnostic.getLineNumber()
                        + (diagnostic.getColumnNumber() < 0 ? "" : ":" + diagnostic.getColumnNumber());
        return file + position + ": " + (diagnostic.getKind() == Diagnostic.Kind.ERROR ? "error" : "warning")
                + ": " + message;
    }

    private static String baseNameOf(String path) {
        String normalized = path.replace('\\', '/');
        return normalized.substring(normalized.lastIndexOf('/') + 1);
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }

    private static String javaExecutable() {
        return Path.of(System.getProperty("java.home"), "bin", isWindows() ? "java.exe" : "java").toString();
    }

    /**
     * Ignores a failure that leaves the temp directory behind: the OS reclaims it.
     */
    private static void logSwallowedIoException() {
        // Best effort cleanup: a file still in use is reclaimed with the temp directory.
    }

    private static void deleteQuietly(Path path) {
        try {
            Files.delete(path);
        } catch (IOException ioException) {
            logSwallowedIoException();
        }
    }

    /**
     * Temporary on-disk workspace for one local run: sources, compiled classes
     * and the JUnit reports, under a private root.
     */
    @Value
    static class Workspace {

        /**
         * Root temp directory, deleted after the run.
         */
        private final Path root;

        /**
         * Directory holding the written sources, the solution and the tests.
         */
        private final Path sourcesDir;

        /**
         * Directory javac writes compiled classes into.
         */
        private final Path classesDir;

        /**
         * Directory the JUnit console launcher writes its XML reports into.
         */
        private final Path reportsDir;

        /**
         * Fully qualified names of the test classes the launcher runs.
         */
        private final List<String> testClassNames;
    }
}
