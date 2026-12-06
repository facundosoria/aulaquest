package ar.edu.utn.frc.tup.p4.engine.toolchain;

import java.util.List;
import java.util.Set;

/**
 * The slots of a Java project, in the Maven shape the templates already use.
 * The visible scaffold keeps its example package, while the public test root
 * is the whole Maven test source tree, so a public test or helper in any
 * package under it stays public.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AtLeastOneConstructor"})
public final class JavaProjectLayout {

    /**
     * The Java layout, the one every existing template was authored with.
     */
    public static final ProjectLayout INSTANCE = new ProjectLayout(
            "pom.xml",
            "README.md",
            "src/main/java/ar/edu/utn/Main.java",
            "tests/src/test/java/ar/edu/utn/hidden",
            "src/test/java/ar/edu/utn/visible",
            "src/test/java",
            Set.of("java"),
            List.of("Test.java", "Tests.java", "IT.java"),
            true,
            List.of(),
            true,
            "src/main/java");

    private JavaProjectLayout() {
    }
}
