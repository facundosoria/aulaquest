package ar.edu.utn.frc.tup.p4.engine.toolchain;

import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import java.util.Set;

/**
 * Toolchain of the JavaScript language, the first one the engine supports
 * besides Java.
 *
 * <p>The runtime profile and selectors follow Sandbox contract 10 section 4.2.
 * Deployment still requires the supervised agent and an enabled profile row;
 * the local image hint does not select the Desktop stack image.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AtLeastOneConstructor"})
public final class JavaScriptToolchainModule implements ToolchainModule {

    /**
     * Languages this module serves.
     */
    private static final Set<ProgrammingLanguage> SERVED_LANGUAGES = Set.of(ProgrammingLanguage.JAVASCRIPT);

    /**
     * Default binding of the JavaScript toolchain.
     */
    private static final ToolchainDescriptor BINDING = new ToolchainDescriptor(
            Set.of("js", "mjs", "cjs"), "src/index.js", "node22-vitest", "node-22-sandbox");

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
        return JavaScriptProjectLayout.INSTANCE;
    }
}
