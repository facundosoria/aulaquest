package ar.edu.utn.frc.tup.p4.bugfix.domain;

/**
 * Decides whether an editor path is a test input or a production source.
 * It uses the canonical test layouts, not any path that mentions
 * {@code tests}: a production package such as
 * {@code src/main/java/com/acme/tests/Main.java} must reach the compiler.
 * The methods without a layout judge Java, as before; the ones that take a {@link DraftLayout} judge another language.
 */
@SuppressWarnings("PMD.CommentSize")
public final class DraftPathClassifier {

    private DraftPathClassifier() {
    }

    /**
     * Whether a path is a test input of a Java project: private tests under the tests wrapper, the
     * Maven test tree, or a source named like a test.
     * @param path the editor path, with either separator
     * @return true for a test input
     */
    public static boolean isTestInput(String path) {
        return isTestInput(DraftLayout.JAVA, path);
    }

    /**
     * Whether a path is a test input of a language: private tests under the tests wrapper, the public test tree of
     * its layout, or a source named like a test of the language.
     * @param layout how the language lays its tests out
     * @param path the editor path, with either separator
     * @return true for a test input
     */
    public static boolean isTestInput(DraftLayout layout, String path) {
        return layout.isTestInput(path);
    }

    /**
     * Whether a path is a production source of a Java project.
     * @param path the editor path, with either separator
     * @return true for a Java source that is not a test input
     */
    public static boolean isProductionJava(String path) {
        return isProductionSource(DraftLayout.JAVA, path);
    }

    /**
     * Whether a path is a production source of a language.
     * @param layout how the language lays its tests out
     * @param path the editor path, with either separator
     * @return true for a source of the language that is not a test input
     */
    public static boolean isProductionSource(DraftLayout layout, String path) {
        return layout.isProductionSource(path);
    }
}
