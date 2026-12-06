package ar.edu.utn.frc.tup.p4.engine.dispatch;

import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Tells, before any attempt exists, which Sandbox grading profile Practical will ask for when it dispatches a
 * challenge. It applies the rule of {@link HttpSandboxDispatcher} to the content being authored: a challenge
 * created with a web stack is only ever dispatched with the profile the stack contract declares (any other run is
 * refused as a console run), a composition whose service stack travels asks for that stack profile, and anything
 * else asks for the profile of the toolchain of its language.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class DispatchProfileResolver {

    /** Toolchains of the enabled languages, which name their Sandbox profile. */
    private final ToolchainRegistry toolchains;

    /** Decides the stacks and the stack profile of a dispatch. */
    private final ComponentStackDispatch componentStacks;

    /**
     * Creates the resolver.
     * @param toolchainRegistry toolchains of the enabled languages
     * @param stacks decides the stacks and the stack profile of a dispatch
     */
    public DispatchProfileResolver(ToolchainRegistry toolchainRegistry, ComponentStackDispatch stacks) {
        this.toolchains = toolchainRegistry;
        this.componentStacks = stacks;
    }

    /**
     * Resolves the profile a dispatch of the challenge would ask the Sandbox for.
     * @param language the language the challenge is graded in
     * @param challengeStackId the {@code stack_id} of the challenge, may be null
     * @param composition the composition being authored, null when the challenge has none
     * @return the profile and what decided it; the profile is empty when no enabled toolchain serves the
     *         language, the web stack declares none, or the deployment cannot send the stacks of a web challenge
     */
    public ExpectedProfile expectedProfile(ProgrammingLanguage language, String challengeStackId,
            CompositionDocument composition) {
        if (componentStacks.isWebChallenge(challengeStackId)) {
            // No dispatch can carry a web service when the member is off: it would run the service as a console
            // and the dispatcher refuses it, so no profile describes what happens and the state is the answer.
            if (!componentStacks.dispatchesComponentStacks()) {
                return new ExpectedProfile(Optional.empty(), Basis.WEB_STACK, StackState.DISPATCH_DISABLED);
            }
            return new ExpectedProfile(componentStacks.webStackProfileOf(challengeStackId), Basis.WEB_STACK,
                    carries(composition, challengeStackId.trim()) ? StackState.CARRIED : StackState.NOT_COMPOSED);
        }
        Optional<String> composed = componentStacks.profiles().serviceProfileOf(language, composition);
        if (composed.isPresent()) {
            return new ExpectedProfile(composed, Basis.COMPOSITION, StackState.CARRIED);
        }
        return new ExpectedProfile(language == null ? Optional.empty()
                : toolchains.find(language).map(toolchain -> toolchain.descriptor().sandboxProfileId()),
                Basis.LANGUAGE, StackState.CARRIED);
    }

    /**
     * Resolves the profile each selected component of a composition is graded with, under the same rule the
     * dispatch uses.
     * @param composition the composition being authored, may be null
     * @param selected ids of the components the evaluation selects
     * @param primary the primary profile of the job
     * @param language the language of the challenge, which tells a component that needs a stack of its own
     * @return one entry per declared selected component, its profile null when it cannot be resolved
     */
    public List<ComponentProfileResolver.ComponentProfile> componentProfiles(CompositionDocument composition,
            Collection<String> selected, Optional<String> primary, ProgrammingLanguage language) {
        return componentStacks.profiles().profilesOf(composition, selected, primary, language);
    }

    /**
     * Whether this deployment sends the stacks of the components, which is what lets each one be graded with its
     * own profile.
     * @return true when {@code app.fullstack.dispatch-component-stacks} is on
     */
    public boolean dispatchesComponentStacks() {
        return componentStacks.dispatchesComponentStacks();
    }

    // The dispatch sends the stack only from a component that names it; without one the run is refused as a console.
    private static boolean carries(CompositionDocument composition, String stackId) {
        return composition != null && composition.components() != null && composition.components().stream()
                .anyMatch(component -> component != null && component.stackId() != null
                        && stackId.equals(component.stackId().trim()));
    }

    /**
     * The profile a dispatch would ask for.
     * @param profileId the profile, empty when none can be resolved or no dispatch of the challenge is possible
     * @param basis what decides it
     * @param stackState what the dispatch would carry for a challenge created with a web stack
     */
    public record ExpectedProfile(Optional<String> profileId, Basis basis, StackState stackState) {
    }

    /** What a dispatch of a challenge created with a web stack would carry. */
    public enum StackState {

        /** Every stack the challenge needs travels with the dispatch. */
        CARRIED,

        /** The composition has no component carrying the web stack of the challenge. */
        NOT_COMPOSED,

        /** The deployment does not send component stacks, so the run would be a console run and is refused. */
        DISPATCH_DISABLED
    }

    /** What decides the profile of a dispatch. */
    public enum Basis {

        /** The web stack the challenge was created with. */
        WEB_STACK,

        /** The service stack of the composition, sent as {@code component_stacks}. */
        COMPOSITION,

        /** The toolchain of the language. */
        LANGUAGE
    }
}
