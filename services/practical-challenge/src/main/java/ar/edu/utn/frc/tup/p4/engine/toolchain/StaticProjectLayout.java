package ar.edu.utn.frc.tup.p4.engine.toolchain;

import java.util.List;
import java.util.Set;

/** Layout of the static frontend project inside a composed challenge. */
public final class StaticProjectLayout {

    /** Static frontend slots. */
    public static final ProjectLayout INSTANCE = new ProjectLayout(
            "package.json", "README.md", "src/main.js", "", "visible", "visible",
            Set.of("js", "mjs", "cjs"), List.of(".spec.js", ".test.js"), false,
            List.of("package-lock.json", "index.html", "vite.config.js"), false, null);

    private StaticProjectLayout() {
    }
}
