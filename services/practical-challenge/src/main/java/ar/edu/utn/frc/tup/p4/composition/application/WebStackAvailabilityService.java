package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.composition.application.ComponentTemplateSources.TemplateSource;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.RuntimeImagePort;
import ar.edu.utn.frc.tup.p4.composition.domain.WebStackContract;
import ar.edu.utn.frc.tup.p4.composition.domain.WebStackContract.Stack;
import ar.edu.utn.frc.tup.p4.composition.web.CompositionCapabilitiesResponse.WebStack;
import ar.edu.utn.frc.tup.p4.engine.toolchain.TechnologyDefinition;
import ar.edu.utn.frc.tup.p4.engine.toolchain.TechnologyDefinitions;

import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Says, for each planned web stack of the stack contract, whether this deployment can run it. A stack the contract
 * publishes before this build supports it is not listed at all, so it can never be offered by accident. A stack is
 * available only when all of these hold, checked in this order: the deployment opted in to the stack, its
 * technology is available in the catalog, the technology's toolchain runs an HTTP service here, its runtime image
 * is configured, the grading profile is configured and equals the contract's, the contract declares its port and
 * readiness, and its template is pinned to a full commit. Nothing is inferred from the BACKEND role or from another
 * stack, and an unknown combination is unavailable with a stable reason instead of falling back to a nearby stack.
 * The reason always starts with a stable code.
 */
@SuppressWarnings("PMD.CommentSize")
public class WebStackAvailabilityService {

    /** The deployment did not opt in to the stack. */
    public static final String NOT_ENABLED = "STACK_NOT_ENABLED";

    /** The technology of the stack is not available in the catalog. */
    public static final String TECHNOLOGY_UNAVAILABLE = "TECHNOLOGY_UNAVAILABLE";

    /** The toolchain of the technology declares no HTTP port or does not serve RUN in this deployment. */
    public static final String HTTP_SERVICE_TOOLCHAIN_MISSING = "HTTP_SERVICE_TOOLCHAIN_MISSING";

    /** The technology of the stack declares no runtime image in this deployment. */
    public static final String RUNTIME_IMAGE_MISSING = "RUNTIME_IMAGE_MISSING";

    /** No grading profile id is configured. */
    public static final String PROFILE_MISSING = "GRADING_PROFILE_NOT_CONFIGURED";

    /** The configured grading profile is not the one of the contract. */
    public static final String PROFILE_MISMATCH = "GRADING_PROFILE_MISMATCH";

    /** The contract lacks the port or the readiness of the stack. */
    public static final String RUNTIME_INCOMPLETE = "STACK_RUNTIME_INCOMPLETE";

    /** The combination is not a planned web stack of the contract. */
    public static final String UNKNOWN = "STACK_UNKNOWN";

    /** Mode of a web stack. */
    private static final String HTTP_SERVICE = "HTTP_SERVICE";

    /** Mode of a frontend stack. */
    private static final String BROWSER_DEV_SERVER = "BROWSER_DEV_SERVER";

    /** Supplies the contract, {@code null} when none is loaded. */
    private final Supplier<WebStackContract> contract;

    /** Why a technology is unavailable here, empty when it is available. */
    private final Function<TechnologyDefinition, Optional<String>> technologyProblem;

    /** Resolves the template pin of a stack. */
    private final WebStackTemplateSources templates;

    /** Settings of a stack id; may answer {@code null}. */
    private final Function<String, WebStackSettings> settings;

    /** Tells whether the toolchain of a technology runs it as an HTTP service in this deployment. */
    private final Predicate<TechnologyDefinition> httpService;

    /** Why a technology cannot start a run here for lack of a runtime image, empty when it has one. */
    private final Function<TechnologyDefinition, Optional<String>> runtimeImageProblem;

    /**
     * Creates the service.
     * @param contractSupplier supplies the stack contract, {@code null} when none is loaded
     * @param problemOf why a technology is unavailable here, empty when it is available
     * @param templateSources resolves template pins
     * @param settingsOf settings of a stack id, {@code null} when not configured
     */
    public WebStackAvailabilityService(Supplier<WebStackContract> contractSupplier,
            Function<TechnologyDefinition, Optional<String>> problemOf, WebStackTemplateSources templateSources,
            Function<String, WebStackSettings> settingsOf) {
        this(contractSupplier, problemOf, templateSources, settingsOf, definition -> true,
                definition -> Optional.empty());
    }

    /**
     * Creates the service that also requires the toolchain of the technology to run an HTTP service.
     * @param contractSupplier supplies the stack contract, {@code null} when none is loaded
     * @param problemOf why a technology is unavailable here, empty when it is available
     * @param templateSources resolves template pins
     * @param settingsOf settings of a stack id, {@code null} when not configured
     * @param httpServiceRuns whether the toolchain of a technology declares an HTTP port and serves RUN here
     */
    public WebStackAvailabilityService(Supplier<WebStackContract> contractSupplier,
            Function<TechnologyDefinition, Optional<String>> problemOf, WebStackTemplateSources templateSources,
            Function<String, WebStackSettings> settingsOf, Predicate<TechnologyDefinition> httpServiceRuns) {
        this(contractSupplier, problemOf, templateSources, settingsOf, httpServiceRuns, definition -> Optional.empty());
    }

    /**
     * Creates the service that also requires the runtime image of the technology.
     * @param contractSupplier supplies the stack contract, {@code null} when none is loaded
     * @param problemOf why a technology is unavailable here, empty when it is available
     * @param templateSources resolves template pins
     * @param settingsOf settings of a stack id, {@code null} when not configured
     * @param httpServiceRuns whether the toolchain of a technology declares an HTTP port and serves RUN here
     * @param imageProblem why a technology cannot start a run for lack of a runtime image, empty when it has one
     */
    public WebStackAvailabilityService(Supplier<WebStackContract> contractSupplier,
            Function<TechnologyDefinition, Optional<String>> problemOf, WebStackTemplateSources templateSources,
            Function<String, WebStackSettings> settingsOf, Predicate<TechnologyDefinition> httpServiceRuns,
            Function<TechnologyDefinition, Optional<String>> imageProblem) {
        this.contract = contractSupplier;
        this.technologyProblem = problemOf;
        this.templates = templateSources;
        this.settings = settingsOf;
        this.httpService = httpServiceRuns;
        this.runtimeImageProblem = imageProblem;
    }

    /**
     * Lists every planned web stack with its availability.
     * @return the web stacks in contract order; empty when no contract is loaded
     */
    public List<WebStack> webStacks() {
        WebStackContract loaded = contract.get();
        if (loaded == null) {
            return List.of();
        }
        // A stack the contract publishes before this build supports it is read, never offered.
        return loaded.stacks().stream().filter(WebStackAvailabilityService::isWeb)
                .filter(WebStackContractReader::isResolvable).map(this::describe).toList();
    }

    /**
     * Answers for an exact combination.
     * @param technologyId catalog technology id
     * @param framework framework
     * @param persistence embedded persistence
     * @return the stack, or an unavailable entry with {@code STACK_UNKNOWN} when it is not a planned web stack
     */
    public WebStack find(String technologyId, String framework, String persistence) {
        return webStacks().stream().filter(item -> technologyId != null && technologyId.equals(item.technologyId())
                && framework != null && framework.equals(item.framework()) && persistence != null
                && persistence.equals(item.persistence())).findFirst()
                .orElseGet(() -> new WebStack(null, technologyId, framework, persistence, HTTP_SERVICE, false,
                        UNKNOWN + ": no planned web stack for " + technologyId + "/" + framework + "/"
                                + persistence, List.of()));
    }

    /**
     * Finds a stack of the contract by id, whatever its status.
     * @param stackId the stack id
     * @return the stack, empty when no contract is loaded or the id is not declared
     */
    public Optional<Stack> stackById(String stackId) {
        WebStackContract loaded = contract.get();
        if (loaded == null || stackId == null) {
            return Optional.empty();
        }
        return loaded.stacks().stream().filter(stack -> stack.id().equals(stackId)).findFirst();
    }

    /**
     * Answers whether this deployment can run the web stack with the given id.
     * @param stackId the stack id
     * @return the availability, empty when the id is not a planned web stack of the loaded contract
     */
    public Optional<WebStack> availabilityOf(String stackId) {
        return webStacks().stream().filter(item -> item.stackId().equals(stackId)).findFirst();
    }

    /**
     * Answers whether this deployment can grade a frontend stack ({@code BROWSER_DEV_SERVER}) of the contract. A
     * frontend stack is never offered as a web stack: the planners name it on a JavaScript or TypeScript frontend
     * so the Sandbox grades it with Vitest. It is available only when, in this order, the deployment opted in to it,
     * its technology is available in the catalog, and the grading profile is configured and equals the contract's.
     * It runs no service, so no port, readiness, runtime image or stack template is required.
     * @param stackId the stack id
     * @return the availability, empty when the id is not a resolvable planned frontend stack of the loaded contract
     */
    public Optional<WebStack> frontendStackAvailability(String stackId) {
        return stackById(stackId).filter(WebStackAvailabilityService::isFrontend)
                .filter(WebStackContractReader::isResolvable).map(stack -> {
                    String problem = frontendProblemOf(stack);
                    return new WebStack(stack.id(), stack.technologyId(), stack.framework(), stack.persistence(),
                            stack.mode(), problem == null, problem, List.of());
                });
    }

    private static boolean isWeb(Stack stack) {
        return HTTP_SERVICE.equals(stack.mode()) && WebStackContract.STATUS_PLANNED.equals(stack.status());
    }

    private static boolean isFrontend(Stack stack) {
        return BROWSER_DEV_SERVER.equals(stack.mode()) && WebStackContract.STATUS_PLANNED.equals(stack.status());
    }

    private String frontendProblemOf(Stack stack) {
        WebStackSettings configured = settings.apply(stack.id());
        if (configured == null || !configured.enabled()) {
            return NOT_ENABLED + ": the deployment did not opt in to " + stack.id();
        }
        Optional<TechnologyDefinition> definition = TechnologyDefinitions.byId(stack.technologyId());
        String technology = definition.flatMap(technologyProblem).orElse(null);
        if (technology != null || definition.isEmpty()) {
            return TECHNOLOGY_UNAVAILABLE + ": " + (technology == null ? stack.technologyId() : technology);
        }
        return profileProblem(stack, configured);
    }

    private WebStack describe(Stack stack) {
        String problem = problemOf(stack);
        return new WebStack(stack.id(), stack.technologyId(), stack.framework(), stack.persistence(), stack.mode(),
                problem == null, problem, List.of());
    }

    private String problemOf(Stack stack) {
        WebStackSettings configured = settings.apply(stack.id());
        if (configured == null || !configured.enabled()) {
            return NOT_ENABLED + ": the deployment did not opt in to " + stack.id();
        }
        String technology = TechnologyDefinitions.byId(stack.technologyId())
                .flatMap(technologyProblem).orElse(null);
        if (technology != null || TechnologyDefinitions.byId(stack.technologyId()).isEmpty()) {
            return TECHNOLOGY_UNAVAILABLE + ": " + (technology == null ? stack.technologyId() : technology);
        }
        if (!httpService.test(TechnologyDefinitions.byId(stack.technologyId()).orElseThrow())) {
            return HTTP_SERVICE_TOOLCHAIN_MISSING + ": the " + stack.technologyId()
                    + " toolchain of this deployment declares no http-port or does not serve RUN";
        }
        String image = runtimeImageProblem.apply(TechnologyDefinitions.byId(stack.technologyId()).orElseThrow())
                .orElse(null);
        if (image != null) {
            return RUNTIME_IMAGE_MISSING + ": " + image;
        }
        String profile = profileProblem(stack, configured);
        if (profile != null) {
            return profile;
        }
        if (stack.internalPort() == null || stack.readiness() == null || stack.readiness().path() == null) {
            return RUNTIME_INCOMPLETE + ": the contract declares no port or readiness for " + stack.id();
        }
        TemplateSource template = templates.resolve(stack.id());
        return template.verified() ? null : template.unavailableCode() + ": " + template.reason();
    }

    private static String profileProblem(Stack stack, WebStackSettings configured) {
        String profile = configured.gradingProfileId();
        if (profile == null || profile.isBlank()) {
            return PROFILE_MISSING + ": no grading profile id is configured for " + stack.id();
        }
        return profile.equals(stack.gradingProfile()) ? null
                : PROFILE_MISMATCH + ": the configured profile is not the one of the contract for " + stack.id();
    }

    /**
     * Builds the check that the technology of a stack has a runtime image in this deployment. A deployment that
     * registers no image source keeps the behaviour it had before the check existed.
     * @param images the runtime images of the deployment, may be {@code null}
     * @return why a technology cannot start a run, empty when it can
     */
    public static Function<TechnologyDefinition, Optional<String>> imageProblemOf(RuntimeImagePort images) {
        if (images == null) {
            return definition -> Optional.empty();
        }
        return definition -> definition.language() == null ? Optional.empty()
                : images.runtimeImage(definition.language()).isPresent() ? Optional.empty()
                        : Optional.of("the " + definition.id() + " runtime image is not configured, so no stack"
                                + " can start it");
    }
}
