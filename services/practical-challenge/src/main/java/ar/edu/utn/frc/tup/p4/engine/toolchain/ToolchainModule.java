package ar.edu.utn.frc.tup.p4.engine.toolchain;

import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import java.util.Set;

/**
 * Single extension point of the engine for a programming language. Adding one
 * language means adding one implementation of this interface and nothing else:
 * the registry discovers it and no existing class changes.
 *
 * <p>A module declares every language it serves, so one module can cover
 * several of them.
 */
public interface ToolchainModule {

    /**
     * The languages this module serves.
     * @return the served languages, at least one
     */
    Set<ProgrammingLanguage> languages();

    /**
     * The data that binds the toolchain of this module.
     * @return the descriptor
     */
    ToolchainDescriptor descriptor();

    /**
     * The slots an authored project of this language must fill.
     * @return the project layout
     */
    ProjectLayout projectLayout();

    /**
     * Whether a language of this module is on when the deployment says nothing
     * about it. A new language starts off until the teams that own its runtime
     * confirm their part.
     * @param language a language this module serves
     * @return {@code true} to be on by default
     */
    default boolean enabledByDefault(ProgrammingLanguage language) {
        return false;
    }

    /**
     * Whether a language of this module can never be switched off.
     * @param language a language this module serves
     * @return {@code true} when disabling it is a configuration error
     */
    default boolean mandatory(ProgrammingLanguage language) {
        return false;
    }

    /**
     * What the deployment must provide before a language of this module may be
     * switched on. Metadata still proposed or unpublished belongs here, so
     * enabling the language without it fails fast.
     * @param language a language this module serves
     * @return the requirements, none by default
     */
    default Set<ActivationRequirement> activationRequirements(ProgrammingLanguage language) {
        return Set.of();
    }
}
