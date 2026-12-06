package ar.edu.utn.frc.tup.p4.engine.toolchain;

import java.util.List;
import java.util.Set;

/** Public .NET project and private MSTest overlay, relative to the editor root. */
public final class CSharpProjectLayout {

    /** Required files also pin the SDK, restore sources and visible test project. */
    public static final ProjectLayout INSTANCE = new ProjectLayout(
            "src/Exercise/Exercise.csproj", "README.md", "src/Exercise/Solution.cs",
            "tests/hidden", "visible", "visible", Set.of("cs"), List.of("Test.cs", "Tests.cs"), false,
            List.of("global.json", "NuGet.Config", "src/Exercise/packages.lock.json",
                    "visible/VisibleTests.csproj", "visible/packages.lock.json"), true,
            "src/Exercise");

    private CSharpProjectLayout() { }
}
