package ar.edu.utn.frc.tup.p4.engine.toolchain;

import java.util.List;
import java.util.Set;

/**
 * The slots of a JavaScript project in the Node shape: a {@code package.json}
 * descriptor, sources under {@code src/} and Vitest test sources named by a
 * suffix.
 *
 * <p>Sandbox contract 10 section 4.2 defines the Vitest tests wrapper.
 * Grading configuration is consumed by the Sandbox API, never by the runner.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AtLeastOneConstructor"})
public final class JavaScriptProjectLayout {

    /**
     * The JavaScript authoring layout for the Sandbox Vitest profile.
     */
    public static final ProjectLayout INSTANCE = new ProjectLayout(
            "package.json",
            "README.md",
            "src/index.js",
            "tests/hidden",
            "visible",
            "visible",
            Set.of("js", "mjs", "cjs"),
            List.of(".test.js", ".spec.js", ".test.mjs", ".spec.mjs", ".test.cjs", ".spec.cjs"),
            false,
            List.of(),
            true,
            null);

    private JavaScriptProjectLayout() {
    }
}
