package ar.edu.utn.frc.tup.p4.engine.toolchain;

import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import java.util.EnumSet;
import java.util.Set;

/**
 * Standalone C# backend capability. Framework: none; runtime: .NET 10; build: dotnet/MSBuild.
 * The profile below is a proposal, never an agreed Sandbox identifier. Enabling this language
 * keeps the proposed profile until the deployment overrides it; creation refuses a proposed
 * profile instead of blocking startup.
 */
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public final class CSharpToolchainModule implements ToolchainModule {

    @Override
    public Set<ProgrammingLanguage> languages() {
        return Set.of(ProgrammingLanguage.CSHARP);
    }

    @Override
    public ToolchainDescriptor descriptor() {
        return new ToolchainDescriptor(Set.of("cs"), "src/Exercise/Solution.cs",
                "dotnet10-mstest-proposed", "dotnet-sdk-10-proposed");
    }

    @Override
    public ProjectLayout projectLayout() {
        return CSharpProjectLayout.INSTANCE;
    }

    @Override
    public Set<ActivationRequirement> activationRequirements(ProgrammingLanguage language) {
        return EnumSet.allOf(ActivationRequirement.class);
    }
}
