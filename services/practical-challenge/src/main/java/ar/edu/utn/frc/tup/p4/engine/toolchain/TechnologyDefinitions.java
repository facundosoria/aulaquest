package ar.edu.utn.frc.tup.p4.engine.toolchain;

import ar.edu.utn.frc.tup.p4.engine.toolchain.TechnologyDefinition.Availability;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import java.util.List;
import java.util.Optional;

/**
 * The source-controlled, versioned inventory of practical technologies.
 * Adding or changing an entry is a code change reviewed with its contract tests.
 */
@SuppressWarnings("PMD.CommentSize")
public final class TechnologyDefinitions {

    /** Contract version of the catalog. */
    public static final int CATALOG_VERSION = 1;
    /** Authorization roles allowed to read the catalog. */
    static final List<String> SUPPORTED_ROLES = List.of("PROFESSOR", "STUDENT");
    /** Version shared by the current entries. */
    private static final String ENTRY_VERSION = "1.0";
    /** Node.js runtime, which executes JavaScript, TypeScript and Angular. */
    private static final String NODE = "node";
    /** Frontend execution role and capability. */
    private static final String FRONTEND = "FRONTEND";
    /** TypeScript language identity. */
    private static final String TYPESCRIPT = "typescript";
    /** Backend execution role. */
    private static final String BACKEND = "BACKEND";
    /** Java runtime identity. */
    private static final String JAVA = "java";
    /** Plain code capability. */
    private static final String CODE = "CODE";

    /** Every definition, in catalog order. */
    private static final List<TechnologyDefinition> DEFINITIONS = List.of(
            new TechnologyDefinition(JAVA, ENTRY_VERSION, JAVA, null, JAVA, List.of(BACKEND),
                    List.of(CODE), ProgrammingLanguage.JAVA, Availability.TOOLCHAIN,
                    "Java runtime resolver is unavailable"),
            new TechnologyDefinition("javascript", ENTRY_VERSION, "javascript", null, NODE, List.of("BOTH"),
                    List.of(CODE, FRONTEND), ProgrammingLanguage.JAVASCRIPT, Availability.TOOLCHAIN,
                    "JavaScript runtime resolver is unavailable"),
            new TechnologyDefinition("sql-query", ENTRY_VERSION, "sql", null, "sql-query", List.of(BACKEND),
                    List.of("SQL_QUERY"), ProgrammingLanguage.SQL, Availability.SQL_QUERY_FEATURE,
                    "SQL query resolver is disabled in this deployment"),
            new TechnologyDefinition(TYPESCRIPT, ENTRY_VERSION, TYPESCRIPT, null, NODE, List.of("BOTH"),
                    List.of(CODE, FRONTEND), ProgrammingLanguage.TYPESCRIPT, Availability.TOOLCHAIN,
                    "TypeScript toolchain is unavailable"),
            new TechnologyDefinition("csharp", ENTRY_VERSION, "csharp", null, "dotnet", List.of(BACKEND),
                    List.of(CODE), ProgrammingLanguage.CSHARP, Availability.TOOLCHAIN,
                    "C# runtime resolver is unavailable"),
            new TechnologyDefinition("angular", ENTRY_VERSION, TYPESCRIPT, "angular", NODE, List.of(FRONTEND),
                    List.of(FRONTEND, "ANGULAR"), null, Availability.ANGULAR_COMPOSITION,
                    "Angular frontend stack is not configured for composition"),
            // A persistence capability of the Java process, not a framework: it has neither framework nor language.
            new TechnologyDefinition("h2", ENTRY_VERSION, JAVA, null, JAVA, List.of(BACKEND),
                    List.of("PERSISTENCE", "H2"), null, Availability.H2_COMPOSITION,
                    "H2 persistence needs a verified Java plus H2 base template, and none is configured"));

    private TechnologyDefinitions() {
    }

    /**
     * Lists every definition in catalog order.
     * @return the immutable inventory
     */
    public static List<TechnologyDefinition> all() {
        return DEFINITIONS;
    }

    /**
     * Finds a definition by its stable identity.
     * @param id the identity
     * @return the definition, if any
     */
    public static Optional<TechnologyDefinition> byId(String id) {
        return DEFINITIONS.stream().filter(definition -> definition.id().equals(id)).findFirst();
    }

    /**
     * Finds the standalone definition of an execution language.
     * @param language the language
     * @return its definition, if any
     */
    public static Optional<TechnologyDefinition> standaloneOf(ProgrammingLanguage language) {
        return DEFINITIONS.stream().filter(definition -> definition.isStandaloneLanguage()
                && definition.language() == language).findFirst();
    }
}
