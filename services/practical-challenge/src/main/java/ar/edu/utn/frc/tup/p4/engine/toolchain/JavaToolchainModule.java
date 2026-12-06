package ar.edu.utn.frc.tup.p4.engine.toolchain;

import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import java.util.Set;

/**
 * Toolchain of the Java language, the only one supported today. Every value
 * reproduces the one the engine had hardcoded before this seam existed, so
 * registering this module changes no behaviour.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AtLeastOneConstructor"})
public final class JavaToolchainModule implements ToolchainModule {

    /**
     * Languages this module serves.
     */
    private static final Set<ProgrammingLanguage> SERVED_LANGUAGES = Set.of(ProgrammingLanguage.JAVA);

    /**
     * Binding of the Java toolchain.
     */
    private static final ToolchainDescriptor BINDING = new ToolchainDescriptor(
            Set.of("java"), "Main.java", "java21-junit", "java-21-sandbox");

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
        return JavaProjectLayout.INSTANCE;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean enabledByDefault(ProgrammingLanguage language) {
        return true;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean mandatory(ProgrammingLanguage language) {
        return true;
    }
}
