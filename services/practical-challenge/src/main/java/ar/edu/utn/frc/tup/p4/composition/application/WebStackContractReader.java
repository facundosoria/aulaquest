package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDiagnostic;
import ar.edu.utn.frc.tup.p4.composition.domain.InvalidCompositionException;
import ar.edu.utn.frc.tup.p4.composition.domain.WebStackContract;
import ar.edu.utn.frc.tup.p4.composition.domain.WebStackContract.Commands;
import ar.edu.utn.frc.tup.p4.composition.domain.WebStackContract.Readiness;
import ar.edu.utn.frc.tup.p4.composition.domain.WebStackContract.Stack;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Reads and validates the stack contract. It is structurally strict like {@link CompositionParser}: unknown
 * members (so any camelCase spelling of an owned key), duplicate keys, coerced scalars, an unreadable runtime
 * contract and a duplicated id or combination are refused. Capability values are read tolerantly: a contract
 * that publishes a stack before this build supports it (an Angular frontend stack, a new framework, a persistence or a
 * technology) is read instead of breaking startup, and {@link #isResolvable} answers whether this build runs it, so
 * an unknown stack is never offered; a mode this build does not run is accepted only with the members that mode
 * declares, so a service contract on an unknown mode is still refused. The grading profile is checked only for the
 * combinations this build runs. A
 * failure never echoes the content.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.PreserveStackTrace", "PMD.GodClass"})
public final class WebStackContractReader {

    /** The document cannot be read. */
    private static final String CODE_DOCUMENT = "STACK_DOCUMENT_INVALID";

    /** The document declares another version. */
    private static final String CODE_VERSION = "STACK_VERSION_UNSUPPORTED";

    /** A readiness probe outside the closed list. */
    private static final String CODE_UNKNOWN = "STACK_CAPABILITY_UNKNOWN";

    /** The grading profile does not run the technology. */
    private static final String CODE_PROFILE = "STACK_PROFILE_MISMATCH";

    /** The service members are missing, invalid, or present on a stack that does not run as a service. */
    private static final String CODE_RUNTIME = "STACK_RUNTIME_INCOMPLETE";

    /** An id or a combination is declared twice. */
    private static final String CODE_DUPLICATED = "STACK_DUPLICATED";

    /** Stack of a frontend served by a dev server and graded by Vitest; it declares no service contract. */
    private static final String BROWSER_DEV_SERVER = "BROWSER_DEV_SERVER";

    /** Stack that runs to completion and is graded by its tests; it declares no service contract. */
    private static final String CONSOLE = "CONSOLE";

    /** Stack that runs as an HTTP service; only it declares the runtime contract of a service. */
    private static final String HTTP_SERVICE = "HTTP_SERVICE";

    /** Largest document accepted, in bytes. */
    private static final int MAX_BYTES = 64 * 1024;

    /** Lowest port a non-root container process may bind. */
    private static final int MIN_PORT = 1024;

    /** Highest TCP port. */
    private static final int MAX_PORT = 65_535;

    /** Longest readiness wait, in seconds. */
    private static final int MAX_READINESS_SEC = 300;

    /** Technologies this contract knows. */
    private static final Set<String> TECHNOLOGIES = Set.of("java", "csharp", "javascript", "typescript");

    /** Frameworks this contract knows. */
    private static final Set<String> FRAMEWORKS = Set.of("none", "spring_boot", "aspnet_core");

    /** Embedded persistence kinds this contract knows. */
    private static final Set<String> PERSISTENCES = Set.of("none", "jpa_h2", "efcore_sqlite");

    /** Execution modes this contract knows. */
    private static final Set<String> MODES = Set.of(CONSOLE, HTTP_SERVICE, BROWSER_DEV_SERVER);

    /** Lifecycle states of a stack; a value outside them is a malformed contract, not a new capability. */
    private static final Set<String> STATUSES = Set.of(WebStackContract.STATUS_LEGACY,
            WebStackContract.STATUS_PLANNED);

    /** The only technology, framework and persistence triples the platform runs. */
    private static final Set<String> SUPPORTED = Set.of("java/none/none", "csharp/none/none",
            "java/spring_boot/none", "java/spring_boot/jpa_h2", "csharp/aspnet_core/none",
            "csharp/aspnet_core/efcore_sqlite");

    /** The only triples a frontend stack runs: a framework-free JavaScript or TypeScript app graded by Vitest. */
    private static final Set<String> SUPPORTED_FRONTEND = Set.of("javascript/none/none", "typescript/none/none");

    /** The triples a console stack of a framework-free script language runs: its component is graded by Vitest. */
    private static final Set<String> SUPPORTED_SCRIPT_CONSOLE = Set.of("javascript/none/none",
            "typescript/none/none");

    /** Grading profile that runs each technology and framework pair: the console stack keeps plain Java. */
    private static final Map<String, String> PROFILE_OF = Map.of("java/none", "java21-junit",
            "java/spring_boot", "java21-spring", "csharp/aspnet_core", "dotnet10-mstest",
            "csharp/none", "dotnet10-mstest", "javascript/none", "node22-vitest",
            "typescript/none", "node22-vitest");

    /** A route: a slash and URL-safe segments, no query, fragment, dot segment or space. */
    private static final Pattern ROUTE_PATTERN = Pattern.compile("/[A-Za-z0-9._~/-]*");

    /** Strict reader: unknown members, duplicate keys, trailing text and coerced scalars are refused. */
    private static final ObjectMapper JSON = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, true)
            .configure(DeserializationFeature.FAIL_ON_TRAILING_TOKENS, true)
            .configure(DeserializationFeature.ACCEPT_FLOAT_AS_INT, false)
            .configure(MapperFeature.ALLOW_COERCION_OF_SCALARS, false)
            .configure(JsonParser.Feature.STRICT_DUPLICATE_DETECTION, true);

    private WebStackContractReader() {
    }

    /**
     * Reads and validates the contract.
     * @param raw the stored bytes
     * @return the validated contract
     * @throws InvalidCompositionException when the bytes are not a supported version 1 contract
     */
    public static WebStackContract parse(byte[] raw) {
        if (raw == null || raw.length == 0 || raw.length > MAX_BYTES) {
            throw invalid(CODE_DOCUMENT, "the file must hold between 1 and " + MAX_BYTES + " bytes");
        }
        try {
            JsonNode tree = JSON.readTree(raw);
            requireVersion(tree);
            WebStackContract contract = JSON.treeToValue(tree, WebStackContract.class);
            validate(contract);
            return contract;
        } catch (IOException | IllegalArgumentException malformed) {
            throw invalid(CODE_DOCUMENT, "the file is not a valid stack contract");
        }
    }

    private static void requireVersion(JsonNode tree) {
        if (tree == null || !tree.isObject()) {
            throw invalid(CODE_DOCUMENT, "the file must hold one JSON object");
        }
        JsonNode version = tree.get("contract_version");
        if (version == null || !version.isInt()) {
            throw invalid(CODE_DOCUMENT, "contract_version must be an integer");
        }
        if (version.intValue() != WebStackContract.VERSION) {
            throw invalid(CODE_VERSION, "contract_version " + version.intValue() + " is not supported");
        }
    }

    private static void validate(WebStackContract contract) {
        if (contract.stacks() == null || contract.stacks().isEmpty()) {
            throw invalid(CODE_DOCUMENT, "stacks must not be empty");
        }
        Set<String> ids = new HashSet<>();
        Set<String> triples = new HashSet<>();
        for (Stack stack : contract.stacks()) {
            validate(stack);
            if (!ids.add(stack.id()) || !triples.add(tripleOf(stack) + "/" + stack.mode())) {
                throw invalid(CODE_DUPLICATED, of(stack.id()) + " repeats an id or a combination");
            }
        }
    }

    private static void validate(Stack stack) {
        if (stack == null || isBlank(stack.id()) || isBlank(stack.technologyId()) || isBlank(stack.framework())
                || isBlank(stack.persistence()) || isBlank(stack.mode()) || isBlank(stack.status())
                || isBlank(stack.gradingProfile())) {
            throw invalid(CODE_DOCUMENT, "every stack needs an id, a technology_id, a framework, a persistence,"
                    + " a mode, a grading_profile and a status");
        }
        if (!STATUSES.contains(stack.status())) {
            throw invalid(CODE_UNKNOWN, of(stack.id()) + " names a status this contract does not know");
        }
        boolean service = HTTP_SERVICE.equals(stack.mode());
        if (service ? !validService(stack) : hasServiceMembers(stack)) {
            throw invalid(CODE_RUNTIME, of(stack.id()) + " has an incomplete or unexpected runtime contract");
        }
        if (isResolvable(stack) && !profileOf(stack).equals(stack.gradingProfile())) {
            throw invalid(CODE_PROFILE, of(stack.id()) + " names a profile that does not run its technology");
        }
    }

    private static boolean validService(Stack stack) {
        return stack.internalPort() != null && stack.internalPort() >= MIN_PORT && stack.internalPort() <= MAX_PORT
                && "HTTP".equals(readinessKind(stack.readiness())) && validCommands(stack.commands())
                && isRoute(stack.projectRoot(), "[A-Za-z0-9._-]+|\\.") && isRoute(stack.readiness().path())
                && isRoute(stack.openapiPath()) && isRoute(stack.swaggerUiPath())
                && !stack.openapiPath().equals(stack.swaggerUiPath())
                && stack.readiness().timeoutSec() != null && stack.readiness().timeoutSec() >= 1
                && stack.readiness().timeoutSec() <= MAX_READINESS_SEC;
    }

    private static String readinessKind(Readiness readiness) {
        if (readiness == null) {
            return null;
        }
        if (readiness.kind() != null && !"HTTP".equals(readiness.kind())) {
            throw invalid(CODE_UNKNOWN, "readiness kind is not known to this contract");
        }
        return readiness.kind();
    }

    private static boolean validCommands(Commands commands) {
        return commands != null && validArgv(commands.build()) && validArgv(commands.test())
                && validArgv(commands.run());
    }

    private static boolean validArgv(List<String> argv) {
        return argv != null && !argv.isEmpty() && argv.stream().noneMatch(WebStackContractReader::isBlank);
    }

    private static boolean hasServiceMembers(Stack stack) {
        return stack.projectRoot() != null || stack.internalPort() != null || stack.commands() != null
                || stack.readiness() != null || stack.openapiPath() != null || stack.swaggerUiPath() != null;
    }

    private static boolean isRoute(String value) {
        return value != null && ROUTE_PATTERN.matcher(value).matches() && !value.contains("..") && !value.contains("//");
    }

    private static boolean isRoute(String value, String pattern) {
        return value != null && value.matches(pattern) && !"..".equals(value);
    }

    private static String of(String id) {
        return "stack " + id;
    }

    private static String tripleOf(Stack stack) {
        return stack.technologyId() + "/" + stack.framework() + "/" + stack.persistence();
    }

    private static String profileOf(Stack stack) {
        return PROFILE_OF.get(stack.technologyId() + "/" + stack.framework());
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    /**
     * Whether this build can resolve the combination of a declared stack, so it may be offered. A stack the
     * contract publishes before this build supports it is read all the same; it is simply never offered.
     * @param stack a declared stack, may be null
     * @return true when its technology, framework, persistence and mode are ones this build runs
     */
    public static boolean isResolvable(Stack stack) {
        return stack != null && TECHNOLOGIES.contains(stack.technologyId())
                && FRAMEWORKS.contains(stack.framework()) && PERSISTENCES.contains(stack.persistence())
                && MODES.contains(stack.mode())
                && triplesOf(stack.mode()).contains(tripleOf(stack));
    }

    // A console stack of JavaScript or TypeScript is resolvable next to the Java and C# ones; a service of them is not.
    private static Set<String> triplesOf(String mode) {
        if (BROWSER_DEV_SERVER.equals(mode)) {
            return SUPPORTED_FRONTEND;
        }
        if (!CONSOLE.equals(mode)) {
            return SUPPORTED;
        }
        Set<String> console = new HashSet<>(SUPPORTED);
        console.addAll(SUPPORTED_SCRIPT_CONSOLE);
        return console;
    }

    private static InvalidCompositionException invalid(String code, String message) {
        return new InvalidCompositionException(List.of(new CompositionDiagnostic(code, null, message)));
    }
}
