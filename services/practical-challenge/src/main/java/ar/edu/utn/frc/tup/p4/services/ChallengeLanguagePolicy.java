package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.RefactoringStaticAnalysis;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.exceptions.UnsupportedLanguageException;
import ar.edu.utn.frc.tup.p4.sql.application.SqlFeature;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.core.env.Environment;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * The rules that decide whether a challenge can be created in a
 * programming language. The creation of a challenge asks this class, so a
 * language that is switched off, a bug fixing or architecture modeling type
 * outside Java, or a refactoring type in a language without its analyzer, is
 * rejected.
 * Template configuration is checked by BaseTemplateResolver.
 *
 * <p>Java passes every rule unchanged: it is always enabled and the global base
 * template is its fallback. The code inline types (bug hunting and code
 * completion) are graded against an answer key, never run, so they are
 * creatable in every enabled language, SQL included.
 * SQL has no toolchain: besides the code inline types it only takes the
 * SQL_QUERY type, which is written in SQL alone, and every SQL challenge is
 * available only while {@code app.sql.enabled} is on.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class ChallengeLanguagePolicy {

    /** Switch of JavaScript bug fixing: the code is ready and stays off until the language is agreed with Sandbox. */
    static final String BUG_FIXING_JAVASCRIPT_PROPERTY = "app.challenge.bug-fixing.javascript.enabled";

    /**
     * Switch of C# console bug fixing: off until the .NET runner is confirmed to answer the baseline of a bug-fixing
     * challenge (the hidden project against the original code) with a result by test.
     */
    static final String BUG_FIXING_CSHARP_PROPERTY = "app.challenge.bug-fixing.csharp.enabled";

    /**
     * Switch of C# console refactoring, separate from the bug-fixing one so neither opens the other: off until the
     * .NET runner is confirmed to answer the regression run of a refactoring baseline and preview.
     */
    static final String REFACTORING_CSHARP_PROPERTY = "app.challenge.refactoring.csharp.enabled";

    /**
     * Switch of the graded frontend of a Java bug-fixing challenge: with it on, a Java challenge with a JavaScript or
     * TypeScript frontend is generated with both projects graded, so the bug can be planted in either. Off by default:
     * it needs the component stacks to travel and the publication freeze, which this switch does not turn on.
     */
    static final String BUG_FIXING_GRADED_FRONTEND_PROPERTY = "app.challenge.bug-fixing.graded-frontend.enabled";

    /**
     * The web stacks whose Java backend is seeded with a bug and can be graded next to a JavaScript or TypeScript
     * frontend: Spring Boot with and without the database.
     */
    public static final Set<String> SPRING_BOOT_STACKS = Set.of("spring-boot", "spring-boot-jpa-h2");

    /** Settings a graded frontend needs on, in the order the refusal names them. */
    private static final List<String> GRADED_FRONTEND_PREREQUISITES = List.of(
            "app.fullstack.dispatch-component-stacks", "app.publication.freeze-enabled");

    /**
     * Toolchains of the languages this deployment serves.
     */
    private final ToolchainRegistry toolchains;

    /**
     * The switch of the SQL challenges.
     */
    private final SqlFeature sql;
    /** Deployment mode used to validate C# grading at challenge creation. */
    private final Environment environment;

    /** Refactoring analyzers; absent in unit-built instances. */
    private RefactoringStaticAnalysis refactoringStaticAnalysis;

    /**
     * Creates the policy with the SQL challenges switched off.
     * @param registry the toolchains of the languages this deployment serves
     */
    public ChallengeLanguagePolicy(ToolchainRegistry registry) {
        this.toolchains = registry;
        this.sql = SqlFeature.disabled();
        this.environment = null;
    }

    /**
     * Creates the policy.
     * @param registry the toolchains of the languages this deployment serves
     * @param sqlFeature the switch of the SQL challenges; the challenges are off when the module is absent
     * @param deployment the deployment configuration
     */
    @Autowired
    public ChallengeLanguagePolicy(ToolchainRegistry registry, ObjectProvider<SqlFeature> sqlFeature,
            Environment deployment) {
        this.toolchains = registry;
        this.sql = sqlFeature.getIfAvailable(SqlFeature::disabled);
        this.environment = deployment;
    }

    /**
     * Creates a policy without deployment configuration for compatibility with unit-built instances.
     * @param registry the configured toolchains
     * @param sqlFeature the switch of the SQL challenges
     */
    public ChallengeLanguagePolicy(ToolchainRegistry registry, ObjectProvider<SqlFeature> sqlFeature) {
        this.toolchains = registry;
        this.sql = sqlFeature.getIfAvailable(SqlFeature::disabled);
        this.environment = null;
    }

    /**
     * Creates the policy with a known SQL switch.
     * @param registry the toolchains of the languages this deployment serves
     * @param sqlFeature the switch of the SQL challenges
     */
    public ChallengeLanguagePolicy(ToolchainRegistry registry, SqlFeature sqlFeature) {
        this.toolchains = registry;
        this.sql = sqlFeature;
        this.environment = null;
    }

    /**
     * Creates the policy with a known SQL switch and deployment configuration, without a Spring context.
     * @param registry the toolchains of the languages this deployment serves
     * @param sqlFeature the switch of the SQL challenges
     * @param deployment the deployment configuration
     */
    public ChallengeLanguagePolicy(ToolchainRegistry registry, SqlFeature sqlFeature, Environment deployment) {
        this.toolchains = registry;
        this.sql = sqlFeature;
        this.environment = deployment;
    }

    /**
     * Tells whether a challenge of a type can be created in a language, with the rule of {@link #requireCreatable}.
     * @param type the challenge type
     * @param language the language
     * @return true when creation would not be refused
     */
    public boolean allows(ChallengeType type, ProgrammingLanguage language) {
        try {
            requireCreatable(type, language);
            return true;
        } catch (UnsupportedLanguageException refused) {
            return false;
        }
    }

    /**
     * Wires the refactoring analyzers used to allow a refactoring language.
     * @param analysis the refactoring static-analysis capability
     */
    @Autowired(required = false)
    public void setRefactoringStaticAnalysis(RefactoringStaticAnalysis analysis) {
        this.refactoringStaticAnalysis = analysis;
    }

    /**
     * Checks that a challenge of a type can be created in a language, before
     * any row or repository exists.
     * @param type the challenge type of the request, may be null
     * @param language the language of the request
     * @throws UnsupportedLanguageException if the language is off or unknown, or
     *         the type is Java only and the language is not Java, or SQL is
     *         mixed with a type that is neither SQL_QUERY nor a code inline type
     */
    @SuppressWarnings("PMD.CognitiveComplexity")
    public void requireCreatable(ChallengeType type, ProgrammingLanguage language) {
        if (type == ChallengeType.VIRTUAL_PEER_CODE_REVIEW) {
            requireVpcrLanguage(language);
            return;
        }
        if (language == ProgrammingLanguage.CSHARP && type != ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS
                && !ChallengeType.isCodeInline(type) && !(type == ChallengeType.BUG_FIXING && csharpBugFixing())
                && !(type == ChallengeType.REFACTORING && csharpRefactoring())) {
            throw new UnsupportedLanguageException(language.name(), List.of(),
                    "C# currently supports ALGORITHMS_WITH_AUTOMATIC_TESTS, "
                            + (csharpBugFixing() ? "BUG_FIXING, " : "")
                            + (csharpRefactoring() ? "REFACTORING, " : "") + "BUG_HUNTING and CODE_COMPLETION only");
        }
        if (type == ChallengeType.SQL_QUERY || language == ProgrammingLanguage.SQL) {
            requireSqlCreatable(type, language);
            return;
        }
        if (type == ChallengeType.BUG_FIXING && !bugFixingLanguage(language)) {
            throw new UnsupportedLanguageException(String.valueOf(language),
                    bugFixingLanguages().stream().map(ProgrammingLanguage::name).toList(),
                    "The challenge type " + type + " is not available in " + language);
        }
        if (type == ChallengeType.REFACTORING && language != ProgrammingLanguage.JAVA
                && (refactoringStaticAnalysis == null || !refactoringStaticAnalysis.supports(language))) {
            throw new UnsupportedLanguageException(String.valueOf(language),
                    List.of(ProgrammingLanguage.JAVA.name()),
                    "The challenge type " + type + " is not available in " + language);
        }
        toolchains.require(language);
        requireCsharpGrading(language);
        requireSandboxForScriptRuns(type, language);
        if (type != null && isJavaOnly(type) && language != ProgrammingLanguage.JAVA) {
            throw new UnsupportedLanguageException(language.name(),
                    List.of(ProgrammingLanguage.JAVA.name()),
                    "The challenge type " + type + " is only available in " + ProgrammingLanguage.JAVA);
        }
    }

    private boolean enabled(String property) {
        return Boolean.parseBoolean(environment.getProperty(property, Boolean.FALSE.toString()));
    }

    private List<ProgrammingLanguage> bugFixingLanguages() {
        boolean javascript = environment != null
                && enabled(BUG_FIXING_JAVASCRIPT_PROPERTY);
        List<ProgrammingLanguage> languages = new java.util.ArrayList<>(
                List.of(ProgrammingLanguage.JAVA, ProgrammingLanguage.TYPESCRIPT));
        if (javascript) {
            languages.add(ProgrammingLanguage.JAVASCRIPT);
        }
        if (csharpBugFixing()) {
            languages.add(ProgrammingLanguage.CSHARP);
        }
        return List.copyOf(languages);
    }

    private boolean csharpBugFixing() {
        return environment != null && enabled(BUG_FIXING_CSHARP_PROPERTY);
    }

    private boolean csharpRefactoring() {
        return environment != null
                && enabled(REFACTORING_CSHARP_PROPERTY);
    }

    /**
     * Why a challenge cannot be created with a frontend or a web stack in a language whose type is only open to the
     * console project. C# bug fixing and refactoring are judged on the console layout alone: a frontend or an
     * ASP.NET stack adds components whose private tests, runs and measured sources these types do not read yet.
     * @param type the challenge type of the request, may be null
     * @param language the language of the request
     * @param frontendKind the frontend next to the backend, null means none
     * @param stackNamed whether the request names a web stack
     * @return the reason, empty when the combination is inside the console scope
     */
    public Optional<String> consoleScopeProblem(ChallengeType type, ProgrammingLanguage language,
            FrontendKind frontendKind, boolean stackNamed) {
        boolean consoleOnly = type == ChallengeType.BUG_FIXING || type == ChallengeType.REFACTORING;
        if (!consoleOnly || language != ProgrammingLanguage.CSHARP) {
            return Optional.empty();
        }
        String subject = type == ChallengeType.BUG_FIXING ? "C# bug fixing" : "C# refactoring";
        if (frontendKind != null && frontendKind != FrontendKind.NONE) {
            return Optional.of(subject + " takes no frontend yet: only the console project is supported");
        }
        return stackNamed ? Optional.of(subject + " takes no web stack yet: only the console project is supported")
                : Optional.empty();
    }

    /**
     * Tells whether a Java bug-fixing challenge with a JavaScript or TypeScript frontend is generated with its
     * frontend graded too.
     * @return true when {@value #BUG_FIXING_GRADED_FRONTEND_PROPERTY} is on
     */
    public boolean gradesBugFixingFrontend() {
        return environment != null
                && enabled(BUG_FIXING_GRADED_FRONTEND_PROPERTY);
    }

    /**
     * Tells whether a combination is the one whose frontend is graded: Java bug fixing, a JavaScript or TypeScript
     * frontend and either no web stack or a Spring Boot one ({@link #SPRING_BOOT_STACKS}), whose backend module is
     * seeded with a bug like the console project. Angular has no runner, so its bug can only be in the Java project,
     * and any other web stack keeps grading its own backend only.
     * @param type the challenge type, may be null
     * @param language the language
     * @param frontendKind the frontend next to the backend, null means none
     * @param stackId the web stack the challenge names, null or blank when it names none
     * @return true when, with the switch on, both projects are graded
     */
    public boolean isGradedFrontendBugFixing(ChallengeType type, ProgrammingLanguage language,
            FrontendKind frontendKind, String stackId) {
        boolean stackAllows = stackId == null || stackId.isBlank() || SPRING_BOOT_STACKS.contains(stackId);
        return gradesBugFixingFrontend() && type == ChallengeType.BUG_FIXING && language == ProgrammingLanguage.JAVA
                && stackAllows && (frontendKind == FrontendKind.JAVASCRIPT || frontendKind == FrontendKind.TYPESCRIPT);
    }

    /**
     * Why a graded frontend cannot be created in this deployment, for a challenge that names its web stack by id:
     * the prerequisites are the same with no stack and with a Spring Boot one.
     * @param type the challenge type, may be null
     * @param language the language
     * @param frontendKind the frontend next to the backend, null means none
     * @param stackId the web stack the challenge names, null or blank when it names none
     * @return the reason, empty when the combination is not the graded one or the deployment serves it
     */
    public Optional<String> gradedFrontendProblem(ChallengeType type, ProgrammingLanguage language,
            FrontendKind frontendKind, String stackId) {
        if (!isGradedFrontendBugFixing(type, language, frontendKind, stackId)) {
            return Optional.empty();
        }
        String stack = frontendKind.name().toLowerCase(java.util.Locale.ROOT) + "-frontend";
        List<String> off = new java.util.ArrayList<>(GRADED_FRONTEND_PREREQUISITES.stream()
                .filter(key -> !enabled(key)).toList());
        if (!enabled("app.fullstack.stacks." + stack + ".enabled")) {
            off.add("app.fullstack.stacks." + stack + ".enabled");
        }
        return off.isEmpty() ? Optional.empty()
                : Optional.of("Bug fixing with a graded " + frontendKind.name().toLowerCase(java.util.Locale.ROOT)
                        + " frontend needs " + String.join(", ", off) + " on");
    }

    private boolean bugFixingLanguage(ProgrammingLanguage language) {
        return bugFixingLanguages().contains(language);
    }

    /**
     * Bug fixing and refactoring run the tests of the exercise, and the local runner only runs Java and, when
     * {@code app.engine.local-node-runner.enabled} is on, JavaScript. TypeScript, and JavaScript without that
     * runner, need the Sandbox, so creating them anywhere else would end every baseline and preview as failed.
     * @param type the challenge type of the request, may be null
     * @param language the language of the request
     * @throws UnsupportedLanguageException when the run could not be served in this deployment
     */
    private void requireSandboxForScriptRuns(ChallengeType type, ProgrammingLanguage language) {
        boolean runsTests = type == ChallengeType.BUG_FIXING || type == ChallengeType.REFACTORING;
        boolean script = language == ProgrammingLanguage.TYPESCRIPT || language == ProgrammingLanguage.JAVASCRIPT;
        if (!runsTests || !script || environment == null
                || "kafka".equals(environment.getProperty("app.engine.sandbox.mode"))) {
            return;
        }
        boolean localNode = language == ProgrammingLanguage.JAVASCRIPT
                && enabled("app.engine.local-node-runner.enabled");
        if (!localNode) {
            throw new UnsupportedLanguageException(language.name(), List.of(),
                    type + " in " + language
                            + " requires the Sandbox in kafka mode (app.engine.sandbox.mode=kafka)");
        }
    }

    /**
     * A VPCR never runs code, so it only needs its language to be served: the
     * toolchain for Java, JavaScript, TypeScript and C#, and the SQL switch for
     * SQL. It does not need the C# Sandbox profile or a base template.
     * @param language the language of the VPCR challenge
     */
    private void requireVpcrLanguage(ProgrammingLanguage language) {
        if (language == ProgrammingLanguage.SQL) {
            sql.requireEnabled();
            return;
        }
        toolchains.require(language);
    }

    private void requireCsharpGrading(ProgrammingLanguage language) {
        if (language != ProgrammingLanguage.CSHARP) {
            return;
        }
        if (environment != null && !"kafka".equals(environment.getProperty("app.engine.sandbox.mode"))) {
            throw new UnsupportedLanguageException(language.name(), List.of(),
                    "C# grading requires the Sandbox in kafka mode (app.engine.sandbox.mode=kafka)");
        }
        if (toolchains.find(language).orElseThrow().descriptor().sandboxProfileId().endsWith("-proposed")) {
            throw new UnsupportedLanguageException(language.name(), List.of(),
                    "C# requires app.toolchain.csharp.sandbox-profile-id agreed with Sandbox");
        }
    }

    /**
     * The SQL switch this policy judges.
     * @return the switch
     */
    SqlFeature sqlFeature() {
        return sql;
    }

    /**
     * The challenge types a language can create in this deployment.
     * @param language the language
     * @return the creatable types, in catalog order
     */
    public List<ChallengeType> creatableTypes(ProgrammingLanguage language) {
        if (language == ProgrammingLanguage.SQL) {
            return sql.isEnabled()
                    ? List.of(ChallengeType.SQL_QUERY, ChallengeType.BUG_HUNTING, ChallengeType.CODE_COMPLETION,
                            ChallengeType.VIRTUAL_PEER_CODE_REVIEW)
                    : List.of();
        }
        if (language == null || !toolchains.isEnabled(language)) {
            return List.of();
        }
        List<ChallengeType> types = new java.util.ArrayList<>();
        types.add(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS);
        // Asked to the same rule as the creation, so the two answers cannot disagree.
        for (ChallengeType runType : List.of(ChallengeType.BUG_FIXING, ChallengeType.REFACTORING)) {
            if (allows(runType, language)) {
                types.add(runType);
            }
        }
        if (language == ProgrammingLanguage.JAVA) {
            types.add(ChallengeType.ARCHITECTURE_AND_MICROSERVICES_MODELING);
        }
        // The code inline types are graded against the answer key, never run, so every enabled language takes them.
        types.add(ChallengeType.BUG_HUNTING);
        types.add(ChallengeType.CODE_COMPLETION);
        // VPCR never runs code either, so every language the creation rule serves it in lists it.
        if (allows(ChallengeType.VIRTUAL_PEER_CODE_REVIEW, language)) {
            types.add(ChallengeType.VIRTUAL_PEER_CODE_REVIEW);
        }
        return List.copyOf(types);
    }

    // SQL_QUERY is only written in SQL; SQL takes SQL_QUERY and the code inline types, which are never run.
    private void requireSqlCreatable(ChallengeType type, ProgrammingLanguage language) {
        if (language != ProgrammingLanguage.SQL
                || (type != ChallengeType.SQL_QUERY && !ChallengeType.isCodeInline(type))) {
            throw new UnsupportedLanguageException(String.valueOf(language),
                    List.of(ProgrammingLanguage.SQL.name()),
                    "The language SQL takes the challenge types " + ChallengeType.SQL_QUERY + ", "
                            + ChallengeType.BUG_HUNTING + " and " + ChallengeType.CODE_COMPLETION
                            + ", and " + ChallengeType.SQL_QUERY + " is only available in SQL");
        }
        sql.requireEnabled();
    }

    /**
     * Tells whether a type can only be created in Java: the architecture
     * modeling type, whose hidden tests are written with ArchUnit and so run on
     * the JVM only.
     * @param type the challenge type of the request
     * @return true when the type can only be created in Java
     */
    private static boolean isJavaOnly(ChallengeType type) {
        return type == ChallengeType.ARCHITECTURE_AND_MICROSERVICES_MODELING;
    }
}
