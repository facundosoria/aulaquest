package ar.edu.utn.frc.tup.p4.engine.toolchain;

import java.util.List;
import java.util.Set;

/** Layout of the Angular project inside a composed challenge. */
public final class AngularProjectLayout {

    /** Angular frontend slots. */
    public static final ProjectLayout INSTANCE = new ProjectLayout(
            "package.json", "README.md", "src/app.component.ts", "", "visible", "visible",
            Set.of("ts"), List.of(".spec.ts", ".test.ts"), false,
            List.of("package-lock.json", "angular.json", "tsconfig.json", "tsconfig.app.json",
                    "proxy.conf.js", "src/main.ts"), false, null);

    private AngularProjectLayout() {
    }
}
