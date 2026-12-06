package ar.edu.utn.frc.tup.p4.engine.toolchain;

import java.util.List;
import java.util.Set;

/**
 * The slots of a plain TypeScript project: a Node descriptor, a compiler
 * configuration, a source entry and Vitest test files. Angular is a separate
 * challenge composition with its own template and grading profile.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AtLeastOneConstructor"})
public final class TypeScriptProjectLayout {

    /**
     * The plain TypeScript authoring layout.
     */
    public static final ProjectLayout INSTANCE = new ProjectLayout(
            "package.json",
            "README.md",
            "src/index.ts",
            "tests/hidden",
            "visible",
            "visible",
            Set.of("ts", "mts", "cts"),
            List.of(".spec.ts", ".test.ts", ".spec.mts", ".test.mts", ".spec.cts", ".test.cts"),
            false,
            List.of("tsconfig.json"),
            true,
            null);

    private TypeScriptProjectLayout() {
    }
}
