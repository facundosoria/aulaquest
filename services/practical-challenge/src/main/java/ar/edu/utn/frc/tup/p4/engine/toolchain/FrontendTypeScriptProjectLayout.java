package ar.edu.utn.frc.tup.p4.engine.toolchain;

import java.util.List;
import java.util.Set;

/** Layout of the framework-free TypeScript project inside a composed challenge. */
public final class FrontendTypeScriptProjectLayout {

    /** TypeScript frontend slots. */
    public static final ProjectLayout INSTANCE = new ProjectLayout(
            "package.json", "README.md", "src/main.ts", "", "visible", "visible",
            Set.of("ts"), List.of(".spec.ts", ".test.ts"), false,
            List.of("package-lock.json", "index.html", "vite.config.ts", "tsconfig.json",
                    "vitest.config.ts"), false, null);

    private FrontendTypeScriptProjectLayout() {
    }
}
