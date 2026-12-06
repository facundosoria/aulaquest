package ar.edu.utn.frc.tup.p4.engine.dispatch;

import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.WebStackContract;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

/**
 * Single source of truth for the Sandbox grading profiles of a composition. The job carries one primary profile
 * and every component that declares a stack is graded with the profile of that stack, so a standalone JavaScript
 * challenge can grade a Spring Boot component next to its own tests.
 *
 * <p>The primary profile is the one of the web stack of the challenge; otherwise the one of the first service stack
 * of the composition, but only when that service runs the language of the challenge; otherwise the one of the
 * toolchain of the language (the caller supplies it). A component's own profile is the one its stack declares in the
 * contract, whatever the mode of the stack; a component without a stack runs with the primary profile.
 */
@SuppressWarnings("PMD.CommentSize")
public final class ComponentProfileResolver {

    /** Mode the stack contract declares for a service that has to be started. */
    private static final String HTTP_SERVICE_MODE = "HTTP_SERVICE";

    /** Whether the deployment sends component stacks; without them every component runs the primary profile. */
    private final BooleanSupplier dispatchesStacks;

    /** Finds a stack of the shared contract by id. */
    private final Function<String, Optional<WebStackContract.Stack>> contract;

    /**
     * Creates the resolver.
     * @param stacksTravel tells whether {@code app.fullstack.dispatch-component-stacks} is on
     * @param contractLookup finds a stack of the contract by id
     */
    public ComponentProfileResolver(BooleanSupplier stacksTravel,
            Function<String, Optional<WebStackContract.Stack>> contractLookup) {
        this.dispatchesStacks = stacksTravel;
        this.contract = contractLookup;
    }

    /**
     * The profile the first service stack of a composition asks for, when that service runs the language of the
     * challenge. A service of another language never decides the profile of the job: its own component is graded
     * with its own stack profile instead.
     * @param language the language of the challenge, null to accept a service of any language
     * @param document the composition, may be null
     * @return the profile, empty when the member is off, no such service exists or the contract declares none
     */
    public Optional<String> serviceProfileOf(ProgrammingLanguage language, CompositionDocument document) {
        if (!dispatchesStacks.getAsBoolean() || document == null || document.components() == null) {
            return Optional.empty();
        }
        String technology = language == null ? null : language.name().toLowerCase(Locale.ROOT);
        return document.components().stream()
                .filter(component -> component != null && component.stackId() != null
                        && !component.stackId().isBlank())
                .map(component -> contract.apply(component.stackId()))
                .flatMap(Optional::stream)
                .filter(stack -> HTTP_SERVICE_MODE.equals(stack.mode()))
                .filter(stack -> technology == null || technology.equals(stack.technologyId()))
                .map(WebStackContract.Stack::gradingProfile)
                .filter(profile -> profile != null && !profile.isBlank())
                .findFirst();
    }

    /**
     * The profile one component is graded with.
     * @param component the component of the composition
     * @param primary the primary profile of the job, empty when none can be resolved
     * @return the profile of its stack, the primary one without a stack or when stacks do not travel, and empty
     *         when its stack is not in the contract or declares no profile
     */
    public Optional<String> profileOfComponent(CompositionDocument.Component component, Optional<String> primary) {
        if (component == null || component.stackId() == null || component.stackId().isBlank()
                || !dispatchesStacks.getAsBoolean()) {
            return primary;
        }
        return contract.apply(component.stackId().trim()).map(WebStackContract.Stack::gradingProfile)
                .filter(profile -> profile != null && !profile.isBlank());
    }

    /**
     * The profile each component would run with if its own stack travelled, whether or not this deployment sends
     * stacks. It lets the grading contract tell a deployment that cannot honour the stacks of a composition apart
     * from a composition whose components all run the same profile.
     * @param component the component of the composition
     * @return the profile its stack declares, empty without a stack or when the contract has no such stack
     */
    public Optional<String> declaredProfileOf(CompositionDocument.Component component) {
        if (component == null || component.stackId() == null || component.stackId().isBlank()) {
            return Optional.empty();
        }
        return contract.apply(component.stackId().trim()).map(WebStackContract.Stack::gradingProfile)
                .filter(profile -> profile != null && !profile.isBlank());
    }

    /**
     * The profile of each selected component, in selection order. An id the composition does not declare is left
     * out, and an id selected twice appears once: another check reports the former.
     * @param document the composition, may be null
     * @param selected ids of the selected components
     * @param primary the primary profile of the job
     * @return one entry per declared selected component; its profile is null when it cannot be resolved
     */
    public List<ComponentProfile> profilesOf(CompositionDocument document, Collection<String> selected,
            Optional<String> primary) {
        return profilesOf(document, selected, primary, null);
    }

    /**
     * The profile of each selected component, in selection order, and whether it needs a stack of its own: a
     * component without a stack inherits the primary profile, which only fits a component that runs the language
     * of the challenge.
     * @param document the composition, may be null
     * @param selected ids of the selected components
     * @param primary the primary profile of the job
     * @param language the language of the challenge, null when unknown (no component then needs a stack)
     * @return one entry per distinct declared selected component; its profile is null when it cannot be resolved
     */
    public List<ComponentProfile> profilesOf(CompositionDocument document, Collection<String> selected,
            Optional<String> primary, ProgrammingLanguage language) {
        if (document == null || document.components() == null || selected == null) {
            return List.of();
        }
        String technology = language == null ? null : language.name().toLowerCase(Locale.ROOT);
        List<ComponentProfile> found = new ArrayList<>();
        for (String id : new LinkedHashSet<>(selected)) {
            document.components().stream().filter(component -> component != null && id.equals(component.id()))
                    .findFirst().ifPresent(component -> found.add(new ComponentProfile(id, component.stackId(),
                            profileOfComponent(component, primary).orElse(null),
                            declaredProfileOf(component).orElse(null), needsAStack(component, technology))));
        }
        return List.copyOf(found);
    }

    private static boolean needsAStack(CompositionDocument.Component component, String challengeTechnology) {
        return challengeTechnology != null && (component.stackId() == null || component.stackId().isBlank())
                && component.technologyId() != null && !challengeTechnology.equals(component.technologyId());
    }

    /**
     * The profile one component is graded with.
     * @param componentId the id of the component
     * @param stackId the stack the component declares, null for none
     * @param profile its profile, null when it cannot be resolved
     * @param stackProfile the profile its stack declares whether or not stacks travel, null without a known stack
     * @param stackRequired whether it has no stack although it runs a language other than the challenge's, so the
     *        primary profile it would inherit cannot grade it
     */
    public record ComponentProfile(String componentId, String stackId, String profile, String stackProfile,
            boolean stackRequired) {

        /**
         * A component whose stack, when it has one, travels and declares the profile it is graded with.
         * @param id the id of the component
         * @param stack the stack the component declares, null for none
         * @param resolved its profile, null when it cannot be resolved
         */
        public ComponentProfile(String id, String stack, String resolved) {
            this(id, stack, resolved, stack == null ? null : resolved, false);
        }
    }
}
