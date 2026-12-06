package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.composition.application.ComponentTemplateSources.TemplateSource;
import ar.edu.utn.frc.tup.p4.composition.domain.WebStackContract.Stack;
import ar.edu.utn.frc.tup.p4.composition.web.CompositionCapabilitiesResponse.WebStack;
import ar.edu.utn.frc.tup.p4.exceptions.CompositionException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.workspace.application.port.ResolvedBaseTemplate;

import java.util.Optional;
import java.util.function.Function;

/**
 * Resolves the base template of a challenge that names a web stack. A named stack has exactly one answer: the
 * template it is pinned to in {@code app.fullstack.stacks.<id>}, and only while this deployment can run it.
 * Nothing is inferred from the persistence, the technology or a nearby stack, so a stack that is not available is
 * refused with the reason availability already computes instead of falling back to the console template.
 *
 * <p>The answer is a function of the configuration, never a copy: the challenge stores the stack id it was created
 * with and this resolver answers the repository and the commit again when the template is generated. A challenge
 * that names no stack asks nothing here and keeps the base template it always had.
 */
@SuppressWarnings("PMD.CommentSize")
public final class StackBaseTemplates {

    /** Availability of the web stacks of the loaded contract. */
    private final WebStackAvailabilityService stacks;

    /** Immutable pins of those stacks. */
    private final WebStackTemplateSources templates;

    /** Settings of a stack id, empty when it is not configured. */
    private final Function<String, WebStackSettings> settings;

    /**
     * Creates the resolver.
     * @param availability the availability of the stacks of the contract
     * @param templateSources the pins of those stacks
     * @param settingsOf settings of a stack id, {@link WebStackSettings#NONE} when not configured
     */
    public StackBaseTemplates(WebStackAvailabilityService availability, WebStackTemplateSources templateSources,
            Function<String, WebStackSettings> settingsOf) {
        this.stacks = availability;
        this.templates = templateSources;
        this.settings = settingsOf;
    }

    /**
     * Requires a web stack this deployment can run and answers both the contract entry and the template it is
     * pinned to.
     * @param stackId the stack id the creation request or the challenge row names
     * @return the declared stack and the repository and pinned commit of its template
     * @throws CompositionException with {@link PracticalErrorCode#STACK_ID_UNKNOWN} when the id is not a stack of
     *         the contract, or with {@link PracticalErrorCode#STACK_UNAVAILABLE} naming the reason availability
     *         already computes when this deployment cannot run it
     */
    public RequiredStack requireStack(String stackId) {
        Optional<Stack> declared = stacks.stackById(stackId);
        if (declared.isEmpty()) {
            throw new CompositionException(PracticalErrorCode.STACK_ID_UNKNOWN,
                    "stack_id '" + stackId + "' is not a stack of the stack contract");
        }
        WebStack available = stacks.availabilityOf(stackId).orElse(null);
        if (available == null) {
            throw new CompositionException(PracticalErrorCode.STACK_UNAVAILABLE, "the stack " + stackId
                    + " is not a web stack this deployment provisions; the legacy console stack is expressed by"
                    + " leaving stack_id out");
        }
        if (!available.available()) {
            throw new CompositionException(PracticalErrorCode.STACK_UNAVAILABLE, available.unavailableReason());
        }
        TemplateSource source = templates.resolve(stackId);
        if (!source.verified()) {
            throw new CompositionException(PracticalErrorCode.STACK_UNAVAILABLE,
                    source.unavailableCode() + ": " + source.reason());
        }
        return new RequiredStack(declared.get(), new ResolvedBaseTemplate(source.repository(), source.commitSha()));
    }

    /**
     * Requires a web stack this deployment can run and answers the template it is pinned to.
     * @param stackId the stack id the creation request or the challenge row names
     * @return the repository and the pinned commit of that stack's template
     * @throws CompositionException when the id is unknown or this deployment cannot run it
     */
    public ResolvedBaseTemplate require(String stackId) {
        return requireStack(stackId).template();
    }

    /**
     * A stack the deployment can run and the template it is pinned to.
     * @param stack the entry of the stack contract
     * @param template the repository and the pinned commit of its template
     */
    public record RequiredStack(Stack stack, ResolvedBaseTemplate template) {
    }
}
