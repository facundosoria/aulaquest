package ar.edu.utn.frc.tup.p4.engine.toolchain;

import java.util.List;
import java.util.Set;

/**
 * The places, or slots, an authored exercise project must fill, named by the
 * role they play and not by an address. A language declares which slot names
 * it uses; the template repository decides where each slot actually sits.
 *
 * <p>This is what lets the completeness rule name the piece a professor is
 * missing ("the project descriptor", "a hidden test") without any class
 * hardcoding a Java path, and what lets a new language describe its own shape.
 *
 * @param projectDescriptor file that identifies the project to its build
 *        tool, for example {@code pom.xml}
 * @param readme the project readme
 * @param mainSource source file the student starts from, relative to the
 *        editor root
 * @param hiddenTestsRoot path, inside the tests branch, that must carry at
 *        least one hidden test source
 * @param visibleTestsDirectory path, relative to the editor root, of the
 *        visible test scaffold the template ships as an example
 * @param publicTestsRoot path, relative to the editor root, under which
 *        public test sources and their helpers are accepted; for Java it is
 *        the whole Maven test source root, wider than the scaffold example
 * @param testSourceExtensions extensions, without the dot, a test source
 *        may carry
 * @param testSourceNameEndings name endings that mark a file as a test
 *        source wherever it sits
 * @param legacyStarterLayout whether a template may still be in the old
 *        starter-directory shape, a tolerance only the Java templates need
 * @param additionalRequiredFiles files, relative to the editor root, that the
 *        project must carry besides the descriptor, the readme and the main
 *        source; empty for a language whose project is a single source tree
 *        (Java, JavaScript), so its completeness result does not change
 * @param gradingFileRequired whether the project must carry the execution
 *        settings file {@code tests/grading.yml}, consumed by the Sandbox API
 *        for both Java and JavaScript grading
 * @param productionSourceRoot directory, relative to the editor root, whose
 *        nonblank source files satisfy the production-source requirement;
 *        {@code mainSource} stays the scaffold sample an answer key starts
 *        from, so a real project need not keep that sample. Null or blank
 *        keeps the older rule that the main source itself must be present
 */
@SuppressWarnings("PMD.CommentSize")
public record ProjectLayout(String projectDescriptor, String readme, String mainSource,
        String hiddenTestsRoot, String visibleTestsDirectory, String publicTestsRoot,
        Set<String> testSourceExtensions,
        List<String> testSourceNameEndings, boolean legacyStarterLayout, List<String> additionalRequiredFiles,
        boolean gradingFileRequired, String productionSourceRoot) {

    /**
     * Normalizes the optional list, so a layout never holds a null.
     */
    @SuppressWarnings("PMD.UnusedAssignment")
    public ProjectLayout {
        additionalRequiredFiles = additionalRequiredFiles == null ? List.of() : List.copyOf(additionalRequiredFiles);
    }

    /**
     * Whether a path names a test source of this layout.
     * @param path the repository path, may be null
     * @return {@code true} when the name ends like a test source
     */
    public boolean isTestSourceName(String path) {
        if (path == null) {
            return false;
        }
        String normalized = path.replace('\\', '/');
        return testSourceNameEndings.stream().anyMatch(normalized::endsWith);
    }

    /**
     * Whether a path is a source file of this layout, whatever its role.
     * @param path the repository path, may be null
     * @return {@code true} when the extension belongs to the layout
     */
    public boolean isSourceFile(String path) {
        if (path == null) {
            return false;
        }
        String normalized = path.replace('\\', '/');
        return testSourceExtensions.stream().anyMatch(extension -> normalized.endsWith("." + extension));
    }
}
