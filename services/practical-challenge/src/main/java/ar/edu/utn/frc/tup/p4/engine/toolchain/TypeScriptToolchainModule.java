package ar.edu.utn.frc.tup.p4.engine.toolchain;

import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import java.util.Set;

/**
 * Toolchain of plain TypeScript challenges. Angular uses a separate frontend
 * composition and template. The Sandbox Node profile runs trusted TypeScript
 * tests after checking types with the pinned compiler.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AtLeastOneConstructor"})
public final class TypeScriptToolchainModule implements ToolchainModule {

    /**
     * Languages this module serves.
     */
    private static final Set<ProgrammingLanguage> SERVED_LANGUAGES = Set.of(ProgrammingLanguage.TYPESCRIPT);

    /**
     * Binding of the TypeScript toolchain.
     */
    private static final ToolchainDescriptor BINDING = new ToolchainDescriptor(
            Set.of("ts", "mts", "cts"), "src/index.ts", "node22-vitest", "node-22-sandbox");

    /**
     * {@inheritDoc}
     */
    @Override
    public Set<ProgrammingLanguage> languages() {
        return SERVED_LANGUAGES;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public ToolchainDescriptor descriptor() {
        return BINDING;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public ProjectLayout projectLayout() {
        return TypeScriptProjectLayout.INSTANCE;
    }
}
