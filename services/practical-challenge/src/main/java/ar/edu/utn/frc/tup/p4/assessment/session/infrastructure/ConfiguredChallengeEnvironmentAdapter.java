package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.AiPolicy;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.ChallengeEnvironmentPort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.ChallengeStackResolver;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKindPort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendStackAvailabilityPort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.PublishedCompositionPort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.PublishedCompositionPort.PublishedComposition;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentMisconfiguredException;
import ar.edu.utn.frc.tup.p4.composition.application.WebStackAvailabilityService;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionValidator;
import ar.edu.utn.frc.tup.p4.composition.domain.ExecutionMode;
import ar.edu.utn.frc.tup.p4.composition.domain.TaskKind;
import ar.edu.utn.frc.tup.p4.composition.domain.V1Projection;
import ar.edu.utn.frc.tup.p4.composition.domain.WebStackContract;
import ar.edu.utn.frc.tup.p4.composition.web.CompositionCapabilitiesResponse.WebStack;
import ar.edu.utn.frc.tup.p4.engine.toolchain.CompositeProjectLayout;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.StackTemplateLayout;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.env.Environment;
import org.springframework.core.env.StandardEnvironment;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Locale;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * The challenge environment (T02) read from {@code app.assessment.stack.*} while the mocks
 * are off: the Java stack stays flat; other languages require their own section.
 *
 * <p>It fails closed. A missing alias or image, an image that is not pinned as
 * {@code <name>@sha256:<64 hex>}, or any other value outside CON-400 raises an
 * {@link AssessmentMisconfiguredException} (503) naming the setting; it never fills a gap
 * with an invented value.
 */
@Component
@ConditionalOnProperty(prefix = "app.assessment.mock", name = "enabled", havingValue = "false",
        matchIfMissing = true)
@EnableConfigurationProperties(StackProperties.class)
// Supresión puntual: contrato de dominio, sin cambiar la conducta.
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass", "PMD.PreserveStackTrace", "PMD.AvoidInstantiatingObjectsInLoops"})
public final class ConfiguredChallengeEnvironmentAdapter
        implements ChallengeEnvironmentPort, FrontendStackAvailabilityPort {

    /** Policy every challenge has until it declares another (CON-403, CON-404). */
    public static final String SOCRATIC_TUTOR = AiPolicy.SOCRATIC_TUTOR.name();

    /** AI policy when LLM assistance is disabled for the attempt (CON-403). */
    public static final String NONE = AiPolicy.NONE.name();

    /** Prefix of every setting this adapter reads. */
    private static final String PREFIX = "app.assessment.stack.";

    /** An alias of a toolchain. */
    private static final Pattern ALIAS = Pattern.compile("^[a-z0-9][a-z0-9_-]{0,31}$");

    /** A hostname as the desktop accepts it in an allowlist: no scheme, port, wildcard or blank. */
    private static final Pattern HOSTNAME = Pattern.compile(
            "^(?=.{1,253}$)[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?(?:\\.[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?)*$",
            Pattern.CASE_INSENSITIVE);

    /**
     * A host whose last label is a number (decimal or {@code 0x} hex): a dotted quad, a single integer or a
     * short form such as {@code 1.2.3}. Resolvers read these as IP addresses and a real top-level label is
     * never numeric (RFC 3696), so they are never an allowlist entry.
     */
    private static final Pattern NUMERIC_LAST_LABEL = Pattern.compile("(?:^|\\.)(?:\\d+|0x[0-9a-f]*)$",
            Pattern.CASE_INSENSITIVE);

    /** The kinds of run a toolchain can serve. */
    private static final Set<String> ALLOWED_KINDS = Set.of("BUILD", "RUN", "TEST");

    /** Egress policies a challenge may declare. Free egress is not one of them (CON-400). */
    private static final Set<String> EGRESS = Set.of("ALLOWLIST", "NONE");

    /** Egress policy that closes the network. */
    private static final String NO_EGRESS = "NONE";

    /** Setting that names the alias of a toolchain. */
    private static final String ALIAS_SETTING = "toolchain-alias";

    /**
     * Ceilings of the toolchain limits. CON-400 shows example values (2 CPUs, 2048 MB, 600 s,
     * 512 pids) but states no maximum, so these are platform ceilings chosen here: a value
     * above one is delivered to students' machines as-is, so it fails closed instead.
     */
    static final int MAX_CPUS = 8;

    /** Largest memory limit, in MB (see {@link #MAX_CPUS}). */
    static final int MAX_MEMORY_MB = 16_384;

    /** Largest time limit of one run, in seconds (see {@link #MAX_CPUS}). */
    static final int MAX_TIMEOUT_SEC = 3_600;

    /** Largest number of processes (see {@link #MAX_CPUS}). */
    static final int MAX_PIDS = 4_096;

    /** Memory of a Maven toolchain, in MB, when limits.memory-mb is not configured: two JVMs and their overhead. */
    static final int DEFAULT_MAVEN_MEMORY_MB = 1_536;

    /** Memory of a Node toolchain, in MB, when limits.memory-mb is not configured. */
    static final int DEFAULT_NODE_MEMORY_MB = 1_024;

    /** Memory of a .NET toolchain, in MB, when limits.memory-mb is not configured: MSBuild, compiler and test host. */
    static final int DEFAULT_DOTNET_MEMORY_MB = 1_280;

    /** Version of the stack schema this adapter writes. */
    private static final int SCHEMA_VERSION = 1;

    /** Version of the stack schema of a frozen multi-component composition. */
    private static final int COMPONENT_SCHEMA_VERSION = 2;

    /** Setting that declares the container port of an HTTP service. */
    private static final String HTTP_PORT_SETTING = "http-port";

    /** Highest TCP port. */
    private static final int MAX_PORT = 65_535;

    /** Desktop runner profile of every Node toolchain. */
    private static final String NODE_PROFILE = "node";

    /** Name of the port of the frontend dev server. */
    private static final String FRONTEND_PORT_NAME = "frontend";

    /** Key of the alias of a toolchain in the stack wire format. */
    private static final String ALIAS_KEY = "alias";

    /** Key of the working folder of a toolchain in the stack wire format. */
    private static final String WORKDIR_KEY = "workdir";

    /** Key of the image of a toolchain in the stack wire format. */
    private static final String IMAGE_KEY = "image";

    /** Key of the kinds of run a toolchain serves, in the stack wire format. */
    private static final String KINDS_KEY = "kinds";

    /** Key of the command a toolchain runs to start its server, in the stack wire format. */
    private static final String COMMAND_KEY = "command";

    /** Key of the readiness probe of a server, in the stack wire format. */
    private static final String READINESS_KEY = "readiness";

    /** Kind a toolchain must serve to start a server. */
    private static final String RUN_KIND = "RUN";

    /** Name of the port of the backend service of a stack. */
    private static final String BACKEND_PORT_NAME = "http";

    /** Folder a challenge scaffolded from a web stack keeps its backend project in. */
    private static final String STACK_BACKEND_ROOT = "/workspace/" + StackTemplateLayout.BACKEND_ROOT;

    /** Folder a composed challenge keeps its frontend project in. */
    private static final String FRONTEND_ROOT = "/workspace/" + CompositeProjectLayout.FRONTEND_PREFIX;

    /**
     * Setting that adds display name, technology, framework and API members to every component of a version 2
     * stack. It is off by default because a Desktop that validates the stack strictly rejects unknown members.
     */
    static final String COMPONENT_LABELS_SETTING = "app.assessment.stack.component-labels.enabled";

    /** The configured stack. */
    private final StackProperties properties;

    /** Language settings from the deployment. */
    private final Environment environment;

    /** Optional registry when running outside the application. */
    private final ToolchainRegistry toolchains;

    /** Prefix used in validation errors. */
    private final String settingPrefix;

    /** Gives the frontend a challenge declares. */
    private final FrontendKindPort frontendKinds;

    /** Gives the frozen composition an attempt is pinned to. */
    private final PublishedCompositionPort publishedCompositions;

    /**
     * The stack contract and its availability in this deployment; the supplier answers {@code null} when none is
     * loaded. It is resolved on use, not when the adapter is built, because the availability depends on the catalog,
     * which reads this adapter as the frontend availability, so resolving it early is a bean cycle.
     */
    private final Supplier<WebStackAvailabilityService> webStacks;
    /** Resolves a challenge-specific stack when available. */
    private final ChallengeStackResolver challengeStacks;

    /**
     * Optional stack services used when deriving an adapter.
     * @param web the web stack availability supplier
     * @param challenge the challenge stack resolver
     */
    private record StackServices(Supplier<WebStackAvailabilityService> web, ChallengeStackResolver challenge) { }

    /**
     * Egress policy and hosts of one configuration, before it joins the network of a stack.
     * @param egress {@code ALLOWLIST} or {@code NONE}
     * @param hosts the additional hosts, trimmed and never blank
     */
    private record Network(String egress, List<String> hosts) {

        Map<String, Object> asWire() {
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("egress", egress);
            result.put("hosts", hosts);
            return result;
        }
    }

    /**
     * Creates the adapter.
     * @param stackProperties the configured stack
     */
    public ConfiguredChallengeEnvironmentAdapter(StackProperties stackProperties) {
        this(stackProperties, new StandardEnvironment(), null, PREFIX, attempt -> FrontendKind.NONE,
                attempt -> Optional.empty(), new StackServices(() -> null, null));
    }

    /**
     * Creates the language-aware adapter.
     * @param stackProperties legacy Java settings
     * @param settings environment
     * @param registry available toolchains
     * @param kinds the frontend of each challenge; none is declared when the port is absent
     * @param published the frozen composition of each attempt; every attempt is unpinned when the port is absent
     * @param stacks the web stack contract and availability; a frozen component that names a stack fails closed
     *        when it is absent
     * @param challengeResolver the optional challenge stack resolver
     */
    @Autowired
    @SuppressWarnings("PMD.ExcessiveParameterList")
    public ConfiguredChallengeEnvironmentAdapter(StackProperties stackProperties, Environment settings,
            ObjectProvider<ToolchainRegistry> registry, ObjectProvider<FrontendKindPort> kinds,
            ObjectProvider<PublishedCompositionPort> published, ObjectProvider<WebStackAvailabilityService> stacks,
            ObjectProvider<ChallengeStackResolver> challengeResolver) {
        this(stackProperties, settings, registry.getIfAvailable(), PREFIX,
                kinds.getIfAvailable(() -> attempt -> FrontendKind.NONE),
                published.getIfAvailable(() -> attempt -> Optional.empty()),
                new StackServices(stacks::getIfAvailable, challengeResolver.getIfAvailable()));
    }

    @SuppressWarnings("PMD.ExcessiveParameterList")
    private ConfiguredChallengeEnvironmentAdapter(StackProperties stackProperties, Environment settings,
            ToolchainRegistry registry, String prefix, FrontendKindPort kinds, PublishedCompositionPort published,
            StackServices stackServices) {
        this.webStacks = stackServices.web();
        this.properties = stackProperties;
        this.environment = settings;
        this.toolchains = registry;
        this.settingPrefix = prefix;
        this.frontendKinds = kinds;
        this.publishedCompositions = published;
        this.challengeStacks = stackServices.challenge();
    }

    /**
     * Builds the stack of an attempt. It has three branches, in this order: an attempt pinned to a publication
     * whose frozen composition version 1 cannot express gets a version 2 stack built from that frozen composition;
     * a challenge created with a web stack gets the stack it declares, with its component folder, port, run command
     * and readiness; every other attempt (legacy, never published, or a composition isomorphic to version 1) keeps
     * its version 1 stack unchanged.
     * @param attempt the attempt being paired
     * @return the stack in the CON-400 snake_case wire shape
     */
    @Override
    public Map<String, Object> stackOf(AttemptEntity attempt) {
        Optional<PublishedComposition> published = publishedCompositions.compositionToPairOf(attempt);
        if (published.isPresent() && !V1Projection.of(published.get().document()).compatible()) {
            return componentStack(published.get());
        }
        if (challengeStacks != null && attempt.getPracticalChallenge() != null) {
            Optional<StackProperties> challengeStack = challengeStacks.resolve(
                    attempt.getPracticalChallenge().getId());
            if (challengeStack.isPresent()) {
                return new ConfiguredChallengeEnvironmentAdapter(challengeStack.get(), environment, toolchains,
                        settingPrefix, frontendKinds, publishedCompositions, new StackServices(webStacks, challengeStacks))
                        .configuredStack();
            }
        }
        ProgrammingLanguage language = AttemptStackLanguage.of(attempt);
        if (toolchains != null) {
            toolchains.require(language);
        }
        Optional<WebStackContract.Stack> declared = declaredStackOf(attempt);
        if (declared.isPresent()) {
            return declaredStack(attempt, language, declared.get());
        }
        if (language == ProgrammingLanguage.JAVA) {
            FrontendKind kind = frontendKinds.frontendKindOf(attempt);
            return kind.toolchainLanguage()
                    .map(frontend -> composedStack(languageAdapterOf(frontend, true), kind))
                    .orElseGet(this::configuredStack);
        }
        ConfiguredChallengeEnvironmentAdapter languageStack = languageAdapterOf(language, false);
        if (language == ProgrammingLanguage.CSHARP) {
            FrontendKind kind = frontendKinds.frontendKindOf(attempt);
            return kind.toolchainLanguage()
                    .map(frontend -> languageStack.composedStack(languageAdapterOf(frontend, true), kind))
                    .orElseGet(languageStack::configuredStack);
        }
        return language == ProgrammingLanguage.JAVASCRIPT
                ? languageStack.standaloneJavascriptStack(attempt)
                : languageStack.configuredStack();
    }

    /**
     * The stack the challenge itself declares, when it was created with one. It is read from the contract and
     * refused when this deployment cannot run it, so an attempt never receives a stack made up from the language
     * alone: the tree of such a challenge lives under the root of its backend component and the service the
     * contract declares is the only thing that starts there.
     * @param attempt the attempt being paired
     * @return the declared stack, empty when the challenge names none
     * @throws AssessmentMisconfiguredException when the stack is unknown, unavailable or incomplete
     */
    private Optional<WebStackContract.Stack> declaredStackOf(AttemptEntity attempt) {
        String stackId = attempt.getPracticalChallenge() == null ? null
                : attempt.getPracticalChallenge().getStackId();
        if (stackId == null || stackId.isBlank()) {
            return Optional.empty();
        }
        String id = stackId.trim();
        WebStackAvailabilityService availability = webStacks.get();
        if (availability == null) {
            throw new AssessmentMisconfiguredException("challenge.stack_id",
                    "names the stack " + id + " but no stack contract is loaded");
        }
        WebStackContract.Stack stack = availability.stackById(id).orElseThrow(() -> new AssessmentMisconfiguredException(
                "challenge.stack_id", "names the stack " + id + ", which is not in the stack contract"));
        // Only a planned web stack carries the port, command and readiness the desktop needs; a console entry of the
        // contract is not one and would fail later with a misleading reason.
        WebStack declared = availability.availabilityOf(id).orElseThrow(() -> new AssessmentMisconfiguredException(
                "challenge.stack_id", "names the stack " + id + ", which is not a web stack of the stack contract"));
        if (!declared.available()) {
            throw new AssessmentMisconfiguredException("app.fullstack.stacks." + id,
                    "is unavailable: " + declared.unavailableReason());
        }
        if (stack.internalPort() == null || stack.commands() == null || stack.commands().run() == null
                || stack.commands().run().isEmpty() || stack.readiness() == null || stack.readiness().path() == null) {
            throw new AssessmentMisconfiguredException("app.fullstack.stacks." + id,
                    "declares no port, run command or readiness");
        }
        return Optional.of(stack);
    }

    /**
     * Builds the stack of a challenge created with a web stack: the backend toolchain runs in the folder the
     * provisioning laid its project out in, starts with the command the contract declares and answers the readiness
     * probe there, and its container port is published for the student.
     * @param attempt the attempt being paired
     * @param language the language of the challenge
     * @param stack the declared stack
     * @return the stack in the CON-400 snake_case wire shape
     */
    private Map<String, Object> declaredStack(AttemptEntity attempt, ProgrammingLanguage language,
            WebStackContract.Stack stack) {
        ConfiguredChallengeEnvironmentAdapter backend = language == ProgrammingLanguage.JAVA ? this
                : languageAdapterOf(language, false);
        Map<String, Object> backendToolchain = backend.toolchain();
        backendToolchain.put(WORKDIR_KEY, backendWorkdirOf(stack, attempt, backendToolchain));
        if (!backend.kinds().contains(RUN_KIND)) {
            throw backend.invalid(KINDS_KEY, "must include RUN, so the service of " + stack.id() + " can start");
        }
        backendToolchain.put(COMMAND_KEY, List.copyOf(stack.commands().run()));
        backendToolchain.put(READINESS_KEY, readinessOf(stack));
        List<Map<String, Object>> ports = new ArrayList<>();
        ports.add(declaredPort(stack, backendToolchain));
        FrontendKind kind = frontendKinds.frontendKindOf(attempt);
        return kind.toolchainLanguage()
                .map(frontend -> backend.composedStack(backendToolchain, languageAdapterOf(frontend, true), kind,
                        ports))
                .orElseGet(() -> backend.configuredStack(backendToolchain, ports));
    }

    /**
     * The folder the backend project of a stack challenge lives in: the root of its backend component when the
     * provisioning moved it there, the configured workdir when the challenge was provisioned before that move, and,
     * when the contract declares a {@code project_root} below the component, that folder. The contract is
     * source-controlled, so a value that could leave the component is refused instead of being normalized.
     * @param stack the declared stack
     * @param attempt the attempt being paired, whose challenge records the layout it was provisioned with
     * @param backendToolchain the toolchain of the deployment, whose workdir a legacy challenge keeps using
     * @return the absolute folder inside the container
     * @throws AssessmentMisconfiguredException when the contract declares a project root outside the component
     */
    private static String backendWorkdirOf(WebStackContract.Stack stack, AttemptEntity attempt,
            Map<String, Object> backendToolchain) {
        boolean componentLayout = attempt.getPracticalChallenge() != null
                && attempt.getPracticalChallenge().isComponentsLayout();
        String root = componentLayout ? STACK_BACKEND_ROOT
                : String.valueOf(backendToolchain.getOrDefault(WORKDIR_KEY, STACK_BACKEND_ROOT));
        String declared = stack.projectRoot() == null ? "" : stack.projectRoot().trim();
        if (declared.isEmpty() || ".".equals(declared)) {
            return root;
        }
        String normalized = declared.startsWith("./") ? declared.substring(2) : declared;
        if (normalized.startsWith("/") || normalized.contains("..") || normalized.endsWith("/")) {
            throw new AssessmentMisconfiguredException("app.fullstack.stacks." + stack.id() + ".project_root",
                    "is invalid: it must be a relative folder below the backend component");
        }
        return root + "/" + normalized;
    }

    /**
     * The published port of the backend service of a stack. It names the toolchain that serves it, so the desktop
     * validates it against the stack and its own run publishes it on loopback.
     * @param stack the declared stack
     * @param toolchain the toolchain that serves it
     * @return the port entry, with the CON-400 snake_case keys
     */
    private static Map<String, Object> declaredPort(WebStackContract.Stack stack, Map<String, Object> toolchain) {
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("name", BACKEND_PORT_NAME);
        entry.put("container_port", stack.internalPort());
        entry.put("host_port", stack.internalPort());
        entry.put("protocol", "tcp");
        entry.put("toolchain", toolchain.get(ALIAS_KEY));
        return entry;
    }

    /**
     * Lists only frontend kinds whose complete backend plus frontend stack is valid for this
     * deployment. A missing or invalid frontend section is omitted instead of being advertised
     * and failing later.
     * @param language the primary challenge language
     * @return deployable frontend kinds in domain order
     */
    @Override
    public List<FrontendKind> availableFrontendKinds(ProgrammingLanguage language) {
        if (language != ProgrammingLanguage.JAVA && language != ProgrammingLanguage.CSHARP) {
            return List.of(FrontendKind.NONE);
        }
        return Arrays.stream(FrontendKind.values())
                .filter(kind -> kind == FrontendKind.NONE || canCompose(language, kind))
                .toList();
    }

    private boolean canCompose(ProgrammingLanguage language, FrontendKind kind) {
        try {
            backendAdapterOf(language)
                    .composedStack(languageAdapterOf(kind.toolchainLanguage().orElseThrow(), true), kind);
            return true;
        } catch (AssessmentMisconfiguredException ignored) {
            return false;
        }
    }

    /**
     * The adapter that reads the toolchain of the challenge backend. Java keeps its flat settings;
     * every other language reads its own section.
     * @param language the challenge language
     * @return the adapter of the backend
     * @throws AssessmentMisconfiguredException naming the missing or invalid section
     */
    private ConfiguredChallengeEnvironmentAdapter backendAdapterOf(ProgrammingLanguage language) {
        return language == ProgrammingLanguage.JAVA ? this : languageAdapterOf(language, false);
    }

    /**
     * Reads and validates the toolchain of a challenge frontend. It reads the section of the
     * kind's language and never asks the {@link ToolchainRegistry}, so a frontend does not
     * enable the toolchain of its language. It answers the deployment's section unchanged,
     * including its workdir; the folder a frontend actually runs in is decided by the composed
     * stack of its challenge, which places {@code /workspace/frontend}.
     * @param kind the frontend the challenge declares
     * @return the toolchain entry of the stack; empty when the challenge has no frontend
     * @throws AssessmentMisconfiguredException naming the setting that is missing or invalid
     */
    public Optional<Map<String, Object>> frontendToolchainOf(FrontendKind kind) {
        return kind.toolchainLanguage().map(language -> languageAdapterOf(language, true).toolchain());
    }

    private ConfiguredChallengeEnvironmentAdapter languageAdapterOf(ProgrammingLanguage language,
            boolean javaFrontend) {
        String prefix = PREFIX + "languages." + language.name().toLowerCase(Locale.ROOT);
        StackProperties selected = languageSettings(prefix);
        if (javaFrontend && language == ProgrammingLanguage.TYPESCRIPT) {
            selected = inheritJavascriptHosts(selected, prefix);
        }
        ConfiguredChallengeEnvironmentAdapter adapter = new ConfiguredChallengeEnvironmentAdapter(
                selected, environment, toolchains, prefix + ".", frontendKinds, publishedCompositions,
                new StackServices(webStacks, challengeStacks));
        String expectedAlias = language == ProgrammingLanguage.CSHARP ? "dotnet" : "node";
        if (!expectedAlias.equals(selected.toolchainAlias())) {
            throw adapter.invalid(ALIAS_SETTING, "must be " + expectedAlias);
        }
        return adapter;
    }

    StackProperties inheritJavascriptHosts(StackProperties selected, String typescriptPrefix) {
        Binder binder = Binder.get(environment);
        if (selected.network() != null && NO_EGRESS.equals(selected.network().egress())) {
            return selected;
        }
        // Bind the list after configuration loading: scalar placeholders lose indexed YAML values.
        if (binder.bind(typescriptPrefix + ".network.hosts", Bindable.listOf(String.class)).isBound()) {
            return selected;
        }
        List<String> javascriptHosts = binder.bind(PREFIX + "languages.javascript.network.hosts",
                Bindable.listOf(String.class)).orElse(List.of());
        String egress = selected.network() == null ? null : selected.network().egress();
        return new StackProperties(selected.toolchainAlias(), selected.image(), selected.workdir(),
                selected.kinds(), selected.limits(),
                new StackProperties.Network(egress, javascriptHosts), selected.services());
    }

    private StackProperties languageSettings(String prefix) {
        try {
            return Binder.get(environment).bind(prefix, StackProperties.class)
                    .orElseThrow(() -> new AssessmentMisconfiguredException(prefix, "is not configured"));
        } catch (org.springframework.boot.context.properties.bind.BindException failure) {
            throw new AssessmentMisconfiguredException(prefix, "contains invalid settings", failure);
        }
    }

    /**
     * Uses the persisted function, never source extensions or toolchain order, to select preview.
     * @param attempt the attempt whose challenge declares the function
     * @return the configured Node stack with only the supported preview, if any
     */
    private Map<String, Object> standaloneJavascriptStack(AttemptEntity attempt) {
        ExecutionFunction function = AttemptStackLanguage.executionFunctionOf(attempt);
        if (function == null) {
            return configuredPreviewStack(FrontendKind.JAVASCRIPT);
        }
        return switch (function) {
            case FRONTEND -> configuredPreviewStack(FrontendKind.JAVASCRIPT);
            // Current standalone backend support is console/test execution, not an HTTP application.
            case BACKEND -> configuredStack();
            default -> throw invalid("challenge.execution_function", "is unsupported");
        };
    }

    private Map<String, Object> configuredStack() {
        return configuredStack(toolchain(), List.of());
    }

    private Map<String, Object> configuredPreviewStack(FrontendKind kind) {
        Map<String, Object> previewToolchain = toolchain();
        return configuredStack(previewToolchain, List.of(frontendPort(kind, previewToolchain)));
    }

    private Map<String, Object> configuredStack(Map<String, Object> configuredToolchain,
            List<Map<String, Object>> ports) {
        Map<String, Object> stack = new LinkedHashMap<>();
        stack.put("schema_version", SCHEMA_VERSION);
        stack.put("toolchains", List.of(configuredToolchain));
        stack.put("services", List.of());
        stack.put("ports", ports);
        stack.put("network", network().asWire());
        return stack;
    }

    /**
     * Joins the backend stack and a frontend toolchain: the backend toolchain first, then
     * the frontend's. A stack has one network block, so the hosts of both
     * configurations are united and egress is {@code NONE} only when both
     * configurations declare it. The frontend declares one port, the dev server of
     * its kind on the frontend toolchain (HU24-A); a stack without a frontend
     * declares none.
     * @param frontend the adapter that reads the section of the frontend
     * @param kind the frontend the challenge declares
     * @return the stack, with both toolchains, the frontend port and one network block
     */
    private Map<String, Object> composedStack(ConfiguredChallengeEnvironmentAdapter frontend, FrontendKind kind) {
        return composedStack(toolchain(), frontend, kind, List.of());
    }

    private Map<String, Object> composedStack(Map<String, Object> backendToolchain,
            ConfiguredChallengeEnvironmentAdapter frontend, FrontendKind kind,
            List<Map<String, Object>> backendPorts) {
        Map<String, Object> frontendToolchain = frontend.toolchain();
        // The frontend project of a composed challenge lives in its own folder, next to the backend project.
        frontendToolchain.put(WORKDIR_KEY, FRONTEND_ROOT);
        if (backendToolchain.get(ALIAS_KEY).toString().equalsIgnoreCase(
                frontendToolchain.get(ALIAS_KEY).toString())) {
            throw frontend.invalid(ALIAS_SETTING, "duplicates the alias of the backend toolchain");
        }
        Network backendNetwork = network();
        Network frontendNetwork = frontend.network();
        Map<String, String> hosts = new LinkedHashMap<>();
        for (String host : backendNetwork.hosts()) {
            hosts.putIfAbsent(host.toLowerCase(Locale.ROOT), host);
        }
        for (String host : frontendNetwork.hosts()) {
            hosts.putIfAbsent(host.toLowerCase(Locale.ROOT), host);
        }
        boolean closed = NO_EGRESS.equals(backendNetwork.egress()) && NO_EGRESS.equals(frontendNetwork.egress());
        List<Map<String, Object>> ports = new ArrayList<>(backendPorts);
        ports.add(frontendPort(kind, frontendToolchain));
        Map<String, Object> stack = new LinkedHashMap<>();
        stack.put("schema_version", SCHEMA_VERSION);
        stack.put("toolchains", List.of(backendToolchain, frontendToolchain));
        stack.put("services", List.of());
        stack.put("ports", List.copyOf(ports));
        stack.put("network", new Network(closed ? NO_EGRESS : "ALLOWLIST", List.copyOf(hosts.values())).asWire());
        return stack;
    }

    /**
     * The port of the frontend dev server. It names the frontend toolchain, so the
     * desktop validates it against the stack and its own run publishes it; host and
     * container ports are the same number.
     * @param kind the frontend the challenge declares
     * @param frontendToolchain the toolchain entry of the frontend
     * @return the port entry, with the CON-400 snake_case keys
     */
    private static Map<String, Object> frontendPort(FrontendKind kind, Map<String, Object> frontendToolchain) {
        int port = kind.devServerPort().orElseThrow(() -> new IllegalStateException(
                "The frontend kind " + kind + " has a toolchain but no dev server port"));
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("name", FRONTEND_PORT_NAME);
        entry.put("container_port", port);
        entry.put("host_port", port);
        entry.put("protocol", "tcp");
        entry.put("toolchain", frontendToolchain.get(ALIAS_KEY));
        return entry;
    }

    /**
     * The container port this section's toolchain declares for an HTTP service: {@code http-port} of its stack
     * section, the flat section for Java. It is read when the stack of a server component is built, so an absent
     * port still fails closed instead of being invented; whether a language runs an HTTP service in this
     * deployment is answered by {@link ConfiguredHttpServicePort}.
     * @return the port
     * @throws AssessmentMisconfiguredException when the setting is malformed or outside the TCP range
     */
    private OptionalInt declaredHttpPort() {
        String setting = settingPrefix + HTTP_PORT_SETTING;
        Optional<Integer> port;
        try {
            port = Binder.get(environment).bind(setting, Integer.class).map(Optional::of).orElse(Optional.empty());
        } catch (org.springframework.boot.context.properties.bind.BindException malformed) {
            throw invalid(HTTP_PORT_SETTING, "must be a port number");
        }
        if (port.isEmpty()) {
            return OptionalInt.empty();
        }
        if (port.get() < 1 || port.get() > MAX_PORT) {
            throw invalid(HTTP_PORT_SETTING, "must be between 1 and " + MAX_PORT);
        }
        return OptionalInt.of(port.get());
    }

    /**
     * The version 2 stack of a frozen composition, in the shape Desktop parses ({@code docs/stack-v2-components.md}
     * of the Desktop repository): one toolchain per component, aliased by its id, in the component's own folder
     * under {@code /workspace}. Each component takes the image, kinds, limits and network of the stack section
     * of its technology, and the image must still be the one whose digest the publication froze. Servers publish
     * their container port with {@code host_publication: AUTO}, so two components never fight for a host port.
     *
     * <p>An {@code HTTP_SERVICE} component whose stack declares a Swagger UI carries that route as
     * {@code preview_path} and marks its port {@code preview: true}, so Desktop knows it can open the API there.
     * The route always comes from the contract, never from a default: a stack without one advertises no preview.
     *
     * <p>Dependencies go through an explicit adapter: Desktop carries only {@code {component_id}} and refuses
     * {@code kind} and {@code proxy_prefix}, so every frozen dependency becomes "start after this server is
     * ready". The kind and the proxy prefix stay in the frozen composition, which is still the authority.
     * Each server component carries its persisted {@code RUN} argv as {@code command}, which Desktop requires to
     * start it: the composition stores none, so {@link ComponentRunCommand} resolves it from the technology and
     * the mode. A console component carries none, because Desktop never starts it as a server.
     * @param published the verified frozen composition
     * @return the stack
     * @throws AssessmentMisconfiguredException when the deployment cannot run the frozen composition faithfully
     */
    private Map<String, Object> componentStack(PublishedComposition published) {
        List<Map<String, Object>> stackToolchains = new ArrayList<>();
        List<Map<String, Object>> ports = new ArrayList<>();
        Map<String, String> hosts = new LinkedHashMap<>();
        boolean closed = true;
        boolean labels = environment.getProperty(COMPONENT_LABELS_SETTING, Boolean.class, false);
        for (CompositionDocument.Component component : published.document().components()) {
            ComponentRuntime runtime = ComponentRuntime.of(component);
            ConfiguredChallengeEnvironmentAdapter section = runtime.language() == ProgrammingLanguage.JAVA ? this
                    : languageAdapterOf(runtime.language(), component.function() == ExecutionFunction.FRONTEND);
            boolean server = component.mode() != ExecutionMode.CONSOLE;
            WebStackContract.Stack stack = serverStackOf(component);
            int serverPort = stack != null ? stack.internalPort()
                    : server ? section.serverPort(component, runtime) : 0;
            String previewPath = previewPathOf(component, stack);
            Map<String, Object> toolchain = section.componentToolchain(component, runtime,
                    published.runtimeDigests().get(component.id()), serverPort, stack, previewPath);
            if (labels) {
                toolchain.putAll(componentLabels(component, stack));
            }
            stackToolchains.add(toolchain);
            if (server) {
                ports.add(componentPort(component, serverPort, previewPath != null));
            }
            Network network = section.network();
            network.hosts().forEach(host -> hosts.putIfAbsent(host.toLowerCase(Locale.ROOT), host));
            closed = closed && NO_EGRESS.equals(network.egress());
        }
        Map<String, Object> stack = new LinkedHashMap<>();
        stack.put("schema_version", COMPONENT_SCHEMA_VERSION);
        stack.put("toolchains", List.copyOf(stackToolchains));
        stack.put("services", List.of());
        stack.put("ports", List.copyOf(ports));
        stack.put("network", new Network(closed ? NO_EGRESS : "ALLOWLIST", List.copyOf(hosts.values())).asWire());
        return stack;
    }

    /**
     * The route Desktop opens to preview a component: the Swagger UI its stack contract declares. It is never a
     * default, so a stack that declares none, a console component and a component without a stack carry no
     * preview at all.
     * @param component the frozen component
     * @param stack the contract stack of the component, {@code null} when it names none
     * @return the route, or {@code null} when the component is not a previewable HTTP service
     */
    private static String previewPathOf(CompositionDocument.Component component, WebStackContract.Stack stack) {
        if (stack == null || component.mode() != ExecutionMode.HTTP_SERVICE
                || stack.swaggerUiPath() == null || stack.swaggerUiPath().isBlank()) {
            return null;
        }
        return stack.swaggerUiPath();
    }

    /**
     * The contract stack a frozen component runs on. Every component that names a stack fails closed when the stack
     * is unknown or the deployment cannot run it. A browser dev server is held to the frontend rules of the contract:
     * it must exist and be available, but it need not declare a port, run command or readiness, because its port and
     * command come from its frontend kind. When its stack does declare them they are used, never silently ignored.
     * A console component is never started as a server: its image, runner and network come from its language, and
     * nothing of its stack (a console stack declares no port, run command or readiness) reaches Desktop, so it runs
     * exactly as the same console without a stack.
     * @param component the frozen component
     * @return the contract stack to run it with, {@code null} when the component names none, is a console, or is a
     *         browser dev server whose stack declares no server of its own
     */
    private WebStackContract.Stack serverStackOf(CompositionDocument.Component component) {
        if (component.stackId() == null || component.mode() == ExecutionMode.CONSOLE) {
            return null;
        }
        if (component.mode() != ExecutionMode.BROWSER_DEV_SERVER) {
            return stackOf(component);
        }
        String setting = "composition.components." + component.id() + ".stack_id";
        WebStackAvailabilityService availability = webStacks.get();
        if (availability == null) {
            throw new AssessmentMisconfiguredException(setting, "names a stack but no stack contract is loaded");
        }
        WebStack frontend = availability.frontendStackAvailability(component.stackId()).orElseThrow(
                () -> new AssessmentMisconfiguredException(setting, "is not a frontend stack of the stack contract"));
        if (!frontend.available()) {
            throw new AssessmentMisconfiguredException(setting, "is unavailable: " + frontend.unavailableReason());
        }
        WebStackContract.Stack stack = availability.stackById(component.stackId()).orElseThrow(
                () -> new AssessmentMisconfiguredException(setting, "is not a stack of the stack contract"));
        return declaresServer(stack) ? stack : null;
    }

    private static boolean declaresServer(WebStackContract.Stack stack) {
        return stack.internalPort() != null && stack.commands() != null && stack.commands().run() != null
                && stack.readiness() != null;
    }

    /**
     * Resolves the stack a frozen component names. It fails closed: an unknown stack, a stack the deployment no
     * longer makes available, or a missing contract is never replaced by a guess from the technology.
     * @param component the frozen component that names the stack
     * @return the stack of the contract
     */
    private WebStackContract.Stack stackOf(CompositionDocument.Component component) {
        String setting = "composition.components." + component.id() + ".stack_id";
        WebStackAvailabilityService availability = webStacks.get();
        if (availability == null) {
            throw new AssessmentMisconfiguredException(setting, "names a stack but no stack contract is loaded");
        }
        WebStackContract.Stack stack = availability.stackById(component.stackId()).orElseThrow(
                () -> new AssessmentMisconfiguredException(setting, "is not a stack of the stack contract"));
        Optional<WebStack> resolved = availability.availabilityOf(component.stackId());
        String problem = resolved.filter(item -> !item.available())
                .map(WebStack::unavailableReason)
                .orElseGet(() -> resolved.isEmpty()
                        && ExecutionMode.HTTP_SERVICE.name().equals(stack.mode())
                                ? "this deployment cannot run the stack " + component.stackId() : null);
        if (problem != null || !declaresServer(stack)) {
            throw new AssessmentMisconfiguredException(setting, "is unavailable: "
                    + (problem == null ? "the contract declares no port, run command or readiness" : problem));
        }
        return stack;
    }

    /**
     * The optional descriptive members of a component toolchain, each present only when Practical really knows it:
     * the legacy console stacks (framework {@code none}) and a missing contract name no framework, and the API
     * block exists only for an HTTP service whose stack contract declares the OpenAPI route. Nothing is defaulted.
     * @param component the frozen component
     * @param stack the contract stack of the component, {@code null} when it names none
     * @return the members to add, possibly empty
     */
    static Map<String, Object> componentLabels(CompositionDocument.Component component,
            WebStackContract.Stack stack) {
        Map<String, Object> labels = new LinkedHashMap<>();
        if (component.displayName() != null) {
            labels.put("display_name", component.displayName());
        }
        if (component.technologyId() != null) {
            labels.put("technology_id", component.technologyId());
        }
        if (stack != null && stack.framework() != null && !"none".equals(stack.framework())) {
            labels.put("framework", stack.framework());
        }
        if (stack != null && component.mode() == ExecutionMode.HTTP_SERVICE && stack.openapiPath() != null
                && !stack.openapiPath().isBlank()) {
            labels.put("api", Map.of("openapi_path", stack.openapiPath()));
        }
        return labels;
    }

    private Map<String, Object> componentToolchain(CompositionDocument.Component component, ComponentRuntime runtime,
            String frozenDigest, int serverPort, WebStackContract.Stack stack, String previewPath) {
        String componentSetting = "components." + component.id();
        if (component.root() == null || CompositionValidator.LEGACY_ROOT.equals(component.root())) {
            throw invalid(componentSetting, "is at the repository root, which a version 2 stack cannot mount as a "
                    + "component folder");
        }
        Map<String, Object> toolchain = new LinkedHashMap<>(toolchain());
        String image = toolchain.get(IMAGE_KEY).toString();
        if (frozenDigest == null || !image.endsWith("@" + frozenDigest)) {
            throw invalid(IMAGE_KEY, "is not the runtime digest frozen for component " + component.id());
        }
        toolchain.put(ALIAS_KEY, component.id());
        toolchain.put(WORKDIR_KEY, "/workspace/" + component.root());
        toolchain.put("runner_profile", runtime.runnerProfile());
        Map<String, Object> role = new LinkedHashMap<>();
        role.put("function", component.function().name());
        role.put("mode", component.mode().name());
        toolchain.put("component", role);
        if (previewPath != null) {
            toolchain.put("preview_path", previewPath);
        }
        if (component.dependsOn() != null && !component.dependsOn().isEmpty()) {
            toolchain.put("depends_on", component.dependsOn().stream()
                    .map(dependency -> Map.<String, Object>of("component_id", dependency.componentId()))
                    .distinct().toList());
        }
        List<String> runCommand = List.of();
        if (component.mode() != ExecutionMode.CONSOLE) {
            runCommand = addServerRun(toolchain, component, serverPort, stack);
        }
        List<Map<String, Object>> tasks = componentTasksOf(component, runCommand);
        if (!tasks.isEmpty()) {
            toolchain.put("tasks", tasks);
        }
        return toolchain;
    }

    /**
     * Projects the tasks the composition declares into the stack Desktop reads. The composition
     * names only what a task does; the command is resolved here from the technology and the kind,
     * exactly like the RUN command of a server. A console component has no RUN argv, but its TEST
     * task still runs inside its component folder.
     * @param component the frozen component
     * @param runCommand the RUN argv already persisted on the toolchain, empty for a console
     * @return the tasks of the stack contract, empty when the component declares none
     */
    private List<Map<String, Object>> componentTasksOf(CompositionDocument.Component component,
            List<String> runCommand) {
        if (component.tasks() == null) {
            return List.of();
        }
        List<Map<String, Object>> tasks = new ArrayList<>();
        for (CompositionDocument.Task task : component.tasks()) {
            if (task == null || task.kind() == null) {
                continue;
            }
            List<String> command = task.kind() == TaskKind.RUN ? runCommand
                    : ComponentRunCommand.of(component.technologyId(), task.kind(), component.mode(), 0);
            if (command.isEmpty()) {
                // A technology may not map a command for this task kind (a console has no server
                // argv; a BUILD/TEST on an unmapped technology has no argv either). Omit the task,
                // as the RUN branch already does: adding one must not break the pairing of stacks
                // that worked before.
                continue;
            }
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("kind", task.kind().name());
            entry.put("command", command);
            tasks.add(entry);
        }
        return List.copyOf(tasks);
    }

    private List<String> addServerRun(Map<String, Object> toolchain, CompositionDocument.Component component,
            int serverPort, WebStackContract.Stack stack) {
        if (!kinds().contains("RUN")) {
            throw invalid(KINDS_KEY, "must include RUN, so component " + component.id() + " can start as a server");
        }
        List<String> command = stack != null ? List.copyOf(stack.commands().run())
                : ComponentRunCommand.of(component.technologyId(), component.mode(), serverPort);
        if (command.isEmpty()) {
            throw invalid("components." + component.id(), "has no RUN command for " + component.technologyId()
                    + " as " + component.mode());
        }
        toolchain.put("command", command);
        if (stack != null) {
            toolchain.put("readiness", readinessOf(stack));
        }
        toolchain.put("host_publication", "AUTO");
        return command;
    }

    private static Map<String, Object> readinessOf(WebStackContract.Stack stack) {
        Map<String, Object> readiness = new LinkedHashMap<>();
        readiness.put("kind", stack.readiness().kind());
        readiness.put("path", stack.readiness().path());
        readiness.put("timeout_sec", stack.readiness().timeoutSec());
        return readiness;
    }

    private int serverPort(CompositionDocument.Component component, ComponentRuntime runtime) {
        if (component.mode() == ExecutionMode.BROWSER_DEV_SERVER) {
            return runtime.frontendKind().devServerPort().orElseThrow(() -> invalid("components." + component.id(),
                    "has no dev server port"));
        }
        return declaredHttpPort().orElseThrow(() -> invalid(HTTP_PORT_SETTING,
                "is not configured, so component " + component.id() + " cannot run as an HTTP service"));
    }

    /**
     * The port entry of a server component: its container port and, when Desktop can preview the service there,
     * {@code preview: true}. The flag is only set for the port that maps the {@code internal_port} of a stack
     * whose contract also declares the route to open.
     * @param component the frozen component
     * @param port the container port of the service
     * @param preview whether the port carries the preview route of its stack
     * @return the port entry
     */
    private static Map<String, Object> componentPort(CompositionDocument.Component component, int port,
            boolean preview) {
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("name", component.id());
        entry.put("container_port", port);
        entry.put("protocol", "tcp");
        entry.put("toolchain", component.id());
        if (preview) {
            entry.put("preview", true);
        }
        return entry;
    }

    /**
     * How a component technology runs: the stack section it takes, the Desktop runner profile and, for a
     * frontend, the dev server it is.
     * @param language the language of the stack section
     * @param runnerProfile {@code maven}, {@code node} or {@code dotnet}
     * @param frontendKind the dev server of a frontend, {@link FrontendKind#NONE} for a backend
     */
    private record ComponentRuntime(ProgrammingLanguage language, String runnerProfile, FrontendKind frontendKind) {

        static ComponentRuntime of(CompositionDocument.Component component) {
            boolean frontend = component.function() == ExecutionFunction.FRONTEND;
            String technology = component.technologyId() == null ? "" : component.technologyId();
            return switch (technology) {
                case "java" -> new ComponentRuntime(ProgrammingLanguage.JAVA, "maven", FrontendKind.NONE);
                case "csharp" -> new ComponentRuntime(ProgrammingLanguage.CSHARP, "dotnet", FrontendKind.NONE);
                case "javascript" -> new ComponentRuntime(ProgrammingLanguage.JAVASCRIPT, NODE_PROFILE,
                        frontend ? FrontendKind.JAVASCRIPT : FrontendKind.NONE);
                case "typescript" -> new ComponentRuntime(ProgrammingLanguage.TYPESCRIPT, NODE_PROFILE,
                        FrontendKind.TYPESCRIPT);
                case "angular" -> new ComponentRuntime(ProgrammingLanguage.TYPESCRIPT, NODE_PROFILE,
                        FrontendKind.ANGULAR);
                default -> throw new AssessmentMisconfiguredException("composition.components." + component.id(),
                        "names a technology no stack runs");
            };
        }
    }

    /**
     * Checks the hosts the way the desktop does before it receives any stack.
     * @param network the network of one configuration
     * @return the same network, once every host is a hostname
     */
    private Network strict(Network network) {
        for (String host : network.hosts()) {
            if (!HOSTNAME.matcher(host).matches() || NUMERIC_LAST_LABEL.matcher(host).find()) {
                throw invalid("network.hosts", "must list hostnames only, without spaces, schemes, ports "
                        + "or IP addresses");
            }
        }
        return network;
    }

    private Map<String, Object> toolchain() {
        String alias = require(properties.toolchainAlias(), ALIAS_SETTING);
        if (!ALIAS.matcher(alias).matches()) {
            throw invalid(ALIAS_SETTING, "must be lowercase letters, digits, '-' or '_'");
        }
        String image = require(properties.image(), IMAGE_KEY);
        if (!PinnedImageRefs.isRepositoryDigest(image)) {
            throw invalid(IMAGE_KEY, "must be pinned by digest as <name>@sha256:<64 hex>");
        }
        String workdir = require(properties.workdir(), WORKDIR_KEY);
        if (!workdir.startsWith("/")) {
            throw invalid(WORKDIR_KEY, "must be an absolute path");
        }
        Map<String, Object> toolchain = new LinkedHashMap<>();
        toolchain.put(ALIAS_KEY, alias);
        toolchain.put(IMAGE_KEY, image);
        toolchain.put(WORKDIR_KEY, workdir);
        toolchain.put(KINDS_KEY, kinds());
        toolchain.put("limits", limits());
        return toolchain;
    }

    @Override
    public String aiPolicyOf(AttemptEntity attempt) {
        return AiPolicy.of(attempt);
    }

    private List<String> kinds() {
        List<String> kinds = properties.kinds() == null ? List.of() : properties.kinds().stream()
                .map(String::trim).toList();
        if (kinds.isEmpty()) {
            throw invalid(KINDS_KEY, "must list at least one of BUILD, RUN, TEST");
        }
        if (!ALLOWED_KINDS.containsAll(kinds) || kinds.stream().distinct().count() != kinds.size()) {
            throw invalid(KINDS_KEY, "must contain each of BUILD, RUN, TEST at most once and nothing else");
        }
        return kinds;
    }

    private Map<String, Object> limits() {
        StackProperties.Limits limits = properties.limits();
        bounded(limits.cpus(), MAX_CPUS, "limits.cpus");
        int memoryMb = memoryMbOf(limits);
        bounded(memoryMb, MAX_MEMORY_MB, "limits.memory-mb");
        bounded(limits.timeoutSec(), MAX_TIMEOUT_SEC, "limits.timeout-sec");
        bounded(limits.pids(), MAX_PIDS, "limits.pids");
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("cpus", limits.cpus());
        result.put("memory_mb", memoryMb);
        result.put("timeout_sec", limits.timeoutSec());
        result.put("pids", limits.pids());
        return result;
    }

    private int memoryMbOf(StackProperties.Limits limits) {
        if (limits.memoryMb() != null) {
            return limits.memoryMb();
        }
        return switch (String.valueOf(properties.toolchainAlias())) {
            case "node" -> DEFAULT_NODE_MEMORY_MB;
            case "dotnet" -> DEFAULT_DOTNET_MEMORY_MB;
            default -> DEFAULT_MAVEN_MEMORY_MB;
        };
    }

    private Network network() {
        String egress = require(properties.network().egress(), "network.egress");
        if (!EGRESS.contains(egress)) {
            throw invalid("network.egress", "must be ALLOWLIST or NONE");
        }
        List<String> hosts = properties.network().hosts() == null ? List.of() : properties.network().hosts().stream()
                .map(String::trim).toList();
        if (hosts.stream().anyMatch(String::isEmpty)) {
            throw invalid("network.hosts", "must not contain blank entries");
        }
        if (NO_EGRESS.equals(egress) && !hosts.isEmpty()) {
            throw invalid("network.hosts", "must be empty when network.egress is NONE");
        }
        return strict(new Network(egress, hosts));
    }

    private String require(String value, String setting) {
        if (value == null || value.isBlank()) {
            throw new AssessmentMisconfiguredException(settingPrefix + setting, "is not configured");
        }
        return value.trim();
    }

    private void bounded(int value, int ceiling, String setting) {
        if (value <= 0) {
            throw invalid(setting, "must be greater than zero");
        }
        if (value > ceiling) {
            throw invalid(setting, "must not exceed " + ceiling);
        }
    }

    private AssessmentMisconfiguredException invalid(String setting, String problem) {
        return new AssessmentMisconfiguredException(settingPrefix + setting, "is invalid: it " + problem);
    }
}
