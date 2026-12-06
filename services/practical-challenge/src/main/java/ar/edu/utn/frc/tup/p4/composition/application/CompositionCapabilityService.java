package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.HttpServiceStackPort;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDiagnostic;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Component;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionLimits;
import ar.edu.utn.frc.tup.p4.composition.domain.ExecutionMode;
import ar.edu.utn.frc.tup.p4.composition.infrastructure.CompositionProperties;
import ar.edu.utn.frc.tup.p4.composition.web.CompositionCapabilitiesResponse;
import ar.edu.utn.frc.tup.p4.composition.web.CompositionCapabilitiesResponse.Capability;
import ar.edu.utn.frc.tup.p4.composition.web.CompositionCapabilitiesResponse.WebStack;
import ar.edu.utn.frc.tup.p4.engine.toolchain.TechnologyDefinition;
import ar.edu.utn.frc.tup.p4.engine.toolchain.TechnologyDefinitions;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import ar.edu.utn.frc.tup.p4.services.PracticalTechnologyCatalogService;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Authoritative answer to "may a component use this technology, function and mode here?". A technology must
 * be available in this deployment, and the mode must be one the runtime is verified to run: today the version 1
 * stacks run Java, C# and JavaScript BACKEND as console and tests, and JavaScript, TypeScript and Angular as a
 * browser development server. A Java, C# or JavaScript BACKEND is an HTTP service only where its toolchain serves
 * {@code RUN} and declares the container port the service listens on ({@code http-port} of its stack section, see
 * {@link HttpServiceStackPort}): without that port no stack can publish the service, so it is not advertised.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class CompositionCapabilityService {

    /** Technology, function and mode combinations the version 1 runtime is verified to run. */
    private static final Set<String> VERIFIED = Set.of("java/BACKEND/CONSOLE", "javascript/BACKEND/CONSOLE",
            "csharp/BACKEND/CONSOLE", "javascript/FRONTEND/BROWSER_DEV_SERVER",
            "typescript/FRONTEND/BROWSER_DEV_SERVER", "angular/FRONTEND/BROWSER_DEV_SERVER");

    /** Catalog entries that are capabilities of another component, not processes. */
    private static final Set<String> NOT_A_COMPONENT = Set.of("h2", "sql-query");

    /** Reason this deployment gives for a technology that is not available, empty when it is. */
    private final Function<TechnologyDefinition, Optional<String>> technologyProblem;

    /** Configured execution budget. */
    private final CompositionLimits limits;

    /** Tells whether the toolchain of a technology runs it as an HTTP service in this deployment. */
    private final Predicate<TechnologyDefinition> httpService;

    /** The deployment HTTP service ports, {@code null} when this deployment declares none. */
    private final HttpServiceStackPort httpServicePorts;

    /** Availability of the planned web stacks, {@code null} when this deployment reports none. */
    private final WebStackAvailabilityService webStacks;

    /** Names the challenge types a web stack does not admit, as creation judges them. */
    private final Function<WebStack, List<String>> stackTypeProblems;

    /** Judges the stack ids of a document against the contract and the availability above. */
    private final ComponentStackPolicy stackPolicy;

    /**
     * Creates the service from the catalog.
     * @param catalog the technology catalog
     * @param properties the composition budget
     * @param httpServices the HTTP service ports of the deployment stack; none is advertised when absent
     * @param webStackProvider availability of the planned web stacks; none is reported when absent
     */
    @Autowired
    public CompositionCapabilityService(PracticalTechnologyCatalogService catalog, CompositionProperties properties,
            ObjectProvider<HttpServiceStackPort> httpServices, ObjectProvider<WebStackAvailabilityService> webStackProvider) {
        this(catalog::unavailableReason, properties.limits(), httpServiceOf(httpServices.getIfAvailable()),
                webStackProvider.getIfAvailable(), httpServices.getIfAvailable(),
                stack -> catalog.unsupportedTypesForStack(stack.stackId(),
                        TechnologyDefinitions.byId(stack.technologyId()).map(TechnologyDefinition::language)
                                .orElse(null), stack.persistence()));
    }

    /**
     * Creates the service for a deployment that runs no HTTP service.
     * @param problemOf why a technology is unavailable here, empty when it is available
     * @param executionLimits the execution budget
     */
    public CompositionCapabilityService(Function<TechnologyDefinition, Optional<String>> problemOf,
            CompositionLimits executionLimits) {
        this(problemOf, executionLimits, definition -> false);
    }

    /**
     * Creates the service.
     * @param problemOf why a technology is unavailable here, empty when it is available
     * @param executionLimits the execution budget
     * @param httpServiceRuns whether the toolchain of a technology runs it as an HTTP service here
     */
    public CompositionCapabilityService(Function<TechnologyDefinition, Optional<String>> problemOf,
            CompositionLimits executionLimits, Predicate<TechnologyDefinition> httpServiceRuns) {
        this(problemOf, executionLimits, httpServiceRuns, null);
    }

    /**
     * Creates the service with the web stack availability.
     * @param problemOf why a technology is unavailable here, empty when it is available
     * @param executionLimits the execution budget
     * @param httpServiceRuns whether the toolchain of a technology runs it as an HTTP service here
     * @param webStackAvailability availability of the planned web stacks, {@code null} to report none
     */
    public CompositionCapabilityService(Function<TechnologyDefinition, Optional<String>> problemOf,
            CompositionLimits executionLimits, Predicate<TechnologyDefinition> httpServiceRuns,
            WebStackAvailabilityService webStackAvailability) {
        this(problemOf, executionLimits, httpServiceRuns, webStackAvailability, null);
    }

    /**
     * Creates the service with the web stack availability and the HTTP service ports.
     * @param problemOf why a technology is unavailable here, empty when it is available
     * @param executionLimits the execution budget
     * @param httpServiceRuns whether the toolchain of a technology runs it as an HTTP service here
     * @param webStackAvailability availability of the planned web stacks, {@code null} to report none
     * @param servicePorts the HTTP service ports of the deployment stack, {@code null} when none is declared
     */
    @SuppressWarnings("PMD.ExcessiveParameterList")
    public CompositionCapabilityService(Function<TechnologyDefinition, Optional<String>> problemOf,
            CompositionLimits executionLimits, Predicate<TechnologyDefinition> httpServiceRuns,
            WebStackAvailabilityService webStackAvailability, HttpServiceStackPort servicePorts) {
        this(problemOf, executionLimits, httpServiceRuns, webStackAvailability, servicePorts, stack -> List.of());
    }

    /**
     * Creates the service with everything explicit, including how a stack reports the challenge types it refuses.
     * @param problemOf why a technology is unavailable here, empty when it is available
     * @param executionLimits the execution budget
     * @param httpServiceRuns whether the toolchain of a technology runs it as an HTTP service here
     * @param webStackAvailability availability of the planned web stacks, {@code null} to report none
     * @param servicePorts the HTTP service ports of the deployment stack, {@code null} when none is declared
     * @param typeProblems names of the challenge types a stack does not admit
     */
    @SuppressWarnings("PMD.ExcessiveParameterList")
    public CompositionCapabilityService(Function<TechnologyDefinition, Optional<String>> problemOf,
            CompositionLimits executionLimits, Predicate<TechnologyDefinition> httpServiceRuns,
            WebStackAvailabilityService webStackAvailability, HttpServiceStackPort servicePorts,
            Function<WebStack, List<String>> typeProblems) {
        this.stackTypeProblems = typeProblems;
        this.httpServicePorts = servicePorts;
        this.technologyProblem = problemOf;
        this.limits = executionLimits;
        this.httpService = httpServiceRuns;
        this.webStacks = webStackAvailability;
        this.stackPolicy = new ComponentStackPolicy(webStackAvailability, executionLimits.maxHttpServices());
    }

    /**
     * Lists what is wrong with the {@code stack_id} of the components of a document in this deployment.
     * @param document the parsed document
     * @return the problems, empty when no component names a stack or every stack is usable
     */
    public List<CompositionDiagnostic> stackProblems(CompositionDocument document) {
        return stackPolicy.problems(document);
    }

    /**
     * The port an HTTP service component listens on in this deployment, so a frontend can proxy to it. It is read
     * from the language of the technology of the component (java is JAVA, csharp is CSHARP).
     * @param component the backend component
     * @return the configured port, empty when the technology is unknown or the deployment declares no port for it
     */
    public OptionalInt httpServicePort(Component component) {
        if (httpServicePorts == null || component == null) {
            return OptionalInt.empty();
        }
        return TechnologyDefinitions.byId(component.technologyId()).map(TechnologyDefinition::language)
                .map(httpServicePorts::httpServicePort).orElse(OptionalInt.empty());
    }

    /**
     * Builds the check that a technology has an HTTP service port in the deployment stack.
     * @param port the deployment HTTP service ports, may be null
     * @return true for a technology whose language declares an HTTP port
     */
    public static Predicate<TechnologyDefinition> httpServiceOf(HttpServiceStackPort port) {
        return definition -> port != null && definition.language() != null
                && port.httpServicePort(definition.language()).isPresent();
    }

    /**
     * Lists every technology, function and mode, available or not.
     * @return the capabilities with the budget and the publication state
     */
    public CompositionCapabilitiesResponse capabilities() {
        List<Capability> all = new ArrayList<>();
        for (TechnologyDefinition definition : TechnologyDefinitions.all()) {
            if (!NOT_A_COMPONENT.contains(definition.id())) {
                for (ExecutionFunction function : ExecutionFunction.values()) {
                    addModes(definition, function, all);
                }
            }
        }
        return new CompositionCapabilitiesResponse(TechnologyDefinitions.CATALOG_VERSION, CompositionDocument.VERSION,
                limits.maxComponents(), limits.maxHttpServices(), "DISABLED_PENDING_SHARED_CONTRACT", List.copyOf(all),
                webStacks == null ? List.of() : webStacks.webStacks().stream()
                        .map(stack -> stack.withUnsupportedChallengeTypes(stackTypeProblems.apply(stack))).toList());
    }

    /**
     * Says why a component cannot use a combination.
     * @param technologyId catalog id
     * @param function the function
     * @param mode the mode
     * @return the reason; empty when it is available or unknown to the catalog
     */
    public Optional<String> unavailableReason(String technologyId, ExecutionFunction function, ExecutionMode mode) {
        return capabilities().capabilities().stream()
                .filter(item -> item.technologyId().equals(technologyId) && item.function().equals(function.name())
                        && item.mode().equals(mode.name()))
                .findFirst().map(Capability::unavailableReason);
    }

    /**
     * The approved runtime of one exact technology, function and mode. Both the initial composition and an added
     * component ask this same question, so a mode is never picked by the declaration order of {@link ExecutionMode}.
     * @param technologyId catalog id
     * @param function the function
     * @param mode the mode the component runs in
     * @return the runtime and mode, empty when the combination is unknown or unavailable here
     */
    public Optional<ComponentScaffoldPlanner.Chosen> chosen(String technologyId, ExecutionFunction function,
            ExecutionMode mode) {
        if (technologyId == null || function == null || mode == null) {
            return Optional.empty();
        }
        return capabilities().capabilities().stream()
                .filter(item -> item.available() && item.technologyId().equals(technologyId)
                        && item.function().equals(function.name()) && item.mode().equals(mode.name()))
                .findFirst().map(item -> new ComponentScaffoldPlanner.Chosen(item.runtimeRef(), mode));
    }

    /**
     * The mode a component added from the editor runs in, decided by what the request names: a FRONTEND is a browser
     * development server, a BACKEND that names a web stack is the HTTP service of that stack, and a BACKEND that names
     * none is the console program its technology template is.
     * @param function the function of the component
     * @param stackId the web stack the request names, null when it names none
     * @return the mode
     */
    public static ExecutionMode modeOf(ExecutionFunction function, String stackId) {
        if (function == ExecutionFunction.FRONTEND) {
            return ExecutionMode.BROWSER_DEV_SERVER;
        }
        return stackId == null ? ExecutionMode.CONSOLE : ExecutionMode.HTTP_SERVICE;
    }

    /**
     * The mode a component added from the editor runs in, taking the mode of its web stack from the stack contract
     * when the request names one, so the contract is the single source of the mode of a stack. A stack the contract
     * does not know, or a deployment that loads no contract, falls back to {@link #modeOf(ExecutionFunction, String)}.
     * @param function the function of the component
     * @param stackId the web stack the request names, null when it names none
     * @return the mode
     */
    public ExecutionMode modeFor(ExecutionFunction function, String stackId) {
        if (stackId != null && webStacks != null) {
            Optional<ExecutionMode> declared = webStacks.stackById(stackId).map(stack -> stack.mode())
                    .flatMap(CompositionCapabilityService::modeNamed);
            if (declared.isPresent()) {
                return declared.get();
            }
        }
        return modeOf(function, stackId);
    }

    private static Optional<ExecutionMode> modeNamed(String name) {
        for (ExecutionMode mode : ExecutionMode.values()) {
            if (mode.name().equals(name)) {
                return Optional.of(mode);
            }
        }
        return Optional.empty();
    }

    private void addModes(TechnologyDefinition definition, ExecutionFunction function, List<Capability> all) {
        if (!definition.executionRoles().contains(function.name()) && !definition.executionRoles().contains("BOTH")) {
            return;
        }
        for (ExecutionMode mode : ExecutionMode.values()) {
            if (mode.serves(function)) {
                all.add(describe(definition, function, mode));
            }
        }
    }

    private Capability describe(TechnologyDefinition definition, ExecutionFunction function, ExecutionMode mode) {
        String reason = technologyProblem.apply(definition).orElseGet(() -> modeProblem(definition, function, mode));
        return new Capability(definition.id(), function.name(), mode.name(), definition.runtime(), reason == null,
                reason);
    }

    private String modeProblem(TechnologyDefinition definition, ExecutionFunction function, ExecutionMode mode) {
        if (mode == ExecutionMode.HTTP_SERVICE) {
            return function == ExecutionFunction.BACKEND && httpService.test(definition) ? null
                    : "HTTP_SERVICE needs a " + definition.id() + " toolchain that serves RUN and declares http-port";
        }
        return VERIFIED.contains(definition.id() + "/" + function + "/" + mode) ? null
                : mode + " is not verified for " + definition.id()
                        + ": no stack publishes it and no template or runtime proves it";
    }
}
