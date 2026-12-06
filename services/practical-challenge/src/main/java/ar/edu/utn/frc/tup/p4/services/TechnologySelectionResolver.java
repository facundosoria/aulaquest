package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.composition.application.StackBaseTemplates;
import ar.edu.utn.frc.tup.p4.composition.domain.WebStackContract.Stack;
import ar.edu.utn.frc.tup.p4.dtos.TechnologySelectionRequest;
import ar.edu.utn.frc.tup.p4.dtos.TechnologySelectionResponse;
import ar.edu.utn.frc.tup.p4.dtos.TechnologySelectionResponse.Component;
import ar.edu.utn.frc.tup.p4.dtos.TechnologySelectionResponse.Question;
import ar.edu.utn.frc.tup.p4.engine.toolchain.TechnologyDefinition;
import ar.edu.utn.frc.tup.p4.engine.toolchain.TechnologyDefinitions;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import ar.edu.utn.frc.tup.p4.enums.PersistenceKind;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.exceptions.CompositionException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.services.PracticalTechnologyCatalogService.PersistenceRefusal;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Turns an unordered selection of catalog technologies into the fields challenge creation already takes (language,
 * frontend kind, composition version, execution function), or says why it cannot, or what to ask.
 *
 * <p>It is a pure function of the set: the ids are canonicalised in catalog order, so the order in which they were
 * picked never matters. It reads the catalog and per-type availability and persists nothing; creation calls it again,
 * so a client cannot bypass it by sending fields that disagree with the selection.
 */
@Service
// Supresión puntual: contrato de dominio, sin cambiar la conducta.
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass", "PMD.CognitiveComplexity"})
public class TechnologySelectionResolver {

    /** Status of a selection that maps to creation fields. */
    public static final String RESOLVED = "RESOLVED";
    /** Status of a selection that needs one more answer. */
    public static final String NEEDS_CLARIFICATION = "NEEDS_CLARIFICATION";
    /** Status of a selection that cannot be created. */
    public static final String UNSUPPORTED = "UNSUPPORTED";

    /** Size of a selection of one technology. */
    private static final int ONE_TECHNOLOGY = 1;
    /** Size of a selection of two technologies. */
    private static final int TWO_TECHNOLOGIES = 2;
    /** Catalog id of Java. */
    private static final String JAVA = "java";
    /** Catalog id of JavaScript. */
    private static final String JAVASCRIPT = "javascript";
    /** Catalog id of TypeScript. */
    private static final String TYPESCRIPT = "typescript";
    /** Catalog id of Angular. */
    private static final String ANGULAR = "angular";
    /** Catalog id of C#. */
    private static final String CSHARP = "csharp";
    /** Catalog id of H2 persistence. */
    private static final String H2 = "h2";
    /** Component role of application persistence. */
    private static final String PERSISTENCE = "PERSISTENCE";
    /** Catalog id of SQL queries. */
    private static final String SQL_QUERY = "sql-query";
    /** Component role of server-side code. */
    private static final String BACKEND = "BACKEND";
    /** Component role of browser-facing code. */
    private static final String FRONTEND = "FRONTEND";
    /** Stable code of a selection with more than one frontend. */
    private static final String SINGLE_FRONTEND_ONLY = "single_frontend_only";
    /** Stable code of a selection that names more than one backend language. */
    private static final String SINGLE_BACKEND_ONLY = "single_backend_only";
    /** Stable code of a bug hunting or code completion selection that is not one standalone language. */
    private static final String INLINE_SINGLE_TECHNOLOGY_ONLY = "inline_single_technology_only";

    /** The catalog, which owns technology and combination availability. */
    private final PracticalTechnologyCatalogService catalog;

    /** Resolves the web stack a selection names, as creation does; absent only in a context that never names one. */
    private StackBaseTemplates stackBaseTemplates;

    /**
     * Creates the resolver.
     * @param catalogService the catalog that answers availability
     */
    public TechnologySelectionResolver(PracticalTechnologyCatalogService catalogService) {
        this.catalog = catalogService;
    }

    /**
     * Wires the resolver of the web stacks, the same one creation asks.
     * @param stacks the stack resolver
     */
    @Autowired(required = false)
    public void setStackBaseTemplates(StackBaseTemplates stacks) {
        this.stackBaseTemplates = stacks;
    }

    /**
     * Resolves a selection.
     * @param request the selection, with the optional answers to earlier clarifications
     * @return the answer; never persisted
     * @throws CompositionException if the selection is empty, names an unknown technology or an unknown version
     */
    public TechnologySelectionResponse resolve(TechnologySelectionRequest request) {
        if (request.getCompositionVersion() != null
                && request.getCompositionVersion() != ChallengeCompositionRules.CURRENT_VERSION) {
            throw new CompositionException(PracticalErrorCode.COMPOSITION_VERSION_UNSUPPORTED,
                    "composition_version " + request.getCompositionVersion() + " is not supported; supported: "
                            + ChallengeCompositionRules.CURRENT_VERSION);
        }
        List<String> selection = canonical(request.getTechnologies());
        ChallengeType type = request.getChallengeType();
        if (ChallengeType.isCodeInline(type) && !isOneStandaloneLanguage(selection)) {
            return refused(selection, INLINE_SINGLE_TECHNOLOGY_ONLY, "A " + type + " challenge shows the student "
                    + "one file, so it is written in one standalone language, without a frontend or a persistence");
        }
        if (selection.size() == ONE_TECHNOLOGY) {
            return single(selection, request.getExecutionFunction(), request.getChallengeType(),
                    request.getStackId());
        }
        Set<String> ids = new HashSet<>(selection);
        if (ids.contains(SQL_QUERY)) {
            return refused(selection, "sql_query_is_distinct",
                    "A SQL query challenge is distinct from application persistence and is selected alone");
        }
        boolean javaSelected = ids.contains(JAVA);
        boolean csharpSelected = ids.contains(CSHARP);
        if (javaSelected && csharpSelected) {
            return refused(selection, SINGLE_BACKEND_ONLY, "A challenge has one backend language at most");
        }
        if (!javaSelected && !csharpSelected) {
            return withoutJava(selection, ids);
        }
        ProgrammingLanguage backend = javaSelected ? ProgrammingLanguage.JAVA : ProgrammingLanguage.CSHARP;
        ids.remove(javaSelected ? JAVA : CSHARP);
        boolean persistent = ids.remove(H2);
        if (persistent && backend != ProgrammingLanguage.JAVA) {
            return refused(selection, "h2_requires_java",
                    "H2 is the persistence of a Java challenge and needs Java");
        }
        if (ids.size() > ONE_TECHNOLOGY) {
            return refused(selection, SINGLE_FRONTEND_ONLY, "A challenge has one frontend at most");
        }
        if (request.getExecutionFunction() != null) {
            return notApplicable(selection);
        }
        List<Component> components = new ArrayList<>(
                List.of(component(javaSelected ? JAVA : CSHARP, BACKEND)));
        if (persistent) {
            components.add(component(H2, PERSISTENCE));
        }
        FrontendKind kind = FrontendKind.NONE;
        if (!ids.isEmpty()) {
            String frontend = ids.iterator().next();
            kind = frontendOf(frontend);
            components.add(component(frontend, FRONTEND));
        }
        return finish(selection, backend, kind, null, components, request.getChallengeType(),
                new Backing(persistent ? PersistenceKind.H2 : null, request.getStackId()));
    }

    private TechnologySelectionResponse withoutJava(List<String> selection, Set<String> ids) {
        if (ids.contains(H2)) {
            return refused(selection, "h2_requires_java", "H2 is the persistence of a Java challenge and needs Java");
        }
        if (ids.size() == TWO_TECHNOLOGIES && ids.contains(JAVASCRIPT)) {
            return refused(selection, "js_backend_with_frontend_not_supported",
                    "JavaScript plus a fixed frontend means a JavaScript backend, which has no composition, "
                            + "template or runtime yet");
        }
        return refused(selection, SINGLE_FRONTEND_ONLY, "A challenge has one frontend at most");
    }

    private TechnologySelectionResponse single(List<String> selection, ExecutionFunction function,
            ChallengeType type, String stackId) {
        String id = selection.get(0);
        if (H2.equals(id)) {
            return needs(selection, new Question("backend", selection, List.of(JAVA),
                    "H2 is the persistence of a Java challenge; only Java can host it today"),
                    "Pick the backend that goes with H2");
        }
        if (ANGULAR.equals(id)) {
            return needs(selection, new Question("backend", selection, List.of(JAVA, CSHARP),
                    "Angular is a frontend framework and needs a backend; Java and C# can host it"),
                    "Pick the backend that goes with Angular");
        }
        // A type that never runs neither turns SQL into a SQL query challenge nor asks how JavaScript
        // executes, and the type stays.
        boolean keepsInlineType = ChallengeType.isNeverRun(type);
        if (JAVASCRIPT.equals(id) && !keepsInlineType) {
            if (function == null) {
                return needs(selection, new Question("execution_function", selection,
                        Arrays.stream(ExecutionFunction.values()).map(Enum::name).toList(),
                        "A standalone JavaScript challenge executes as either backend or frontend"),
                        "Say whether the JavaScript challenge executes as BACKEND or FRONTEND");
            }
            return finish(selection, ProgrammingLanguage.JAVASCRIPT, FrontendKind.NONE, function,
                    List.of(component(JAVASCRIPT, function.name())), type, new Backing(null, stackId));
        }
        if (function != null && keepsInlineType) {
            return refused(selection, "execution_function_not_applicable", "A " + type
                    + " challenge is never run, so execution_function does not apply to it");
        }
        if (function != null) {
            return notApplicable(selection);
        }
        ProgrammingLanguage language = TechnologyDefinitions.byId(id).orElseThrow().language();
        String role = TYPESCRIPT.equals(id) ? FRONTEND : BACKEND;
        return finish(selection, language, FrontendKind.NONE, null, List.of(component(id, role)),
                SQL_QUERY.equals(id) && !keepsInlineType ? ChallengeType.SQL_QUERY : type,
                new Backing(null, stackId));
    }

    // The last gate: every technology must be available, and creation itself must accept the combination, its
    // persistence and the stack it names, judged by the same rule creation applies.
    private TechnologySelectionResponse finish(List<String> selection, ProgrammingLanguage language,
            FrontendKind frontend, ExecutionFunction function, List<Component> components, ChallengeType type,
            Backing backing) {
        for (String id : selection) {
            Optional<String> reason = catalog.unavailableReason(TechnologyDefinitions.byId(id).orElseThrow());
            if (reason.isPresent()) {
                return refused(selection, "technology_unavailable", id + ": " + reason.get());
            }
        }
        ChallengeType effective = type == null ? ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS : type;
        Optional<String> problem = catalog.combinationProblem(effective, language, frontend,
                backing.stackId());
        if (problem.isPresent()) {
            return refused(selection, "combination_unavailable", problem.get());
        }
        Optional<PersistenceRefusal> refusal = catalog.persistenceProblem(effective, language, frontend,
                backing.persistence(),
                stackOf(backing.stackId()), selection);
        if (refusal.isPresent()) {
            return refused(selection, refusal.get().code(), refusal.get().message());
        }
        return new TechnologySelectionResponse(TechnologyDefinitions.CATALOG_VERSION, selection, RESOLVED, language,
                frontend, ChallengeCompositionRules.CURRENT_VERSION, function, components, null, null, null,
                backing.persistence());
    }

    /**
     * The stack a selection names, resolved as creation resolves it, so an unknown stack or one this deployment
     * cannot run is refused with the code creation answers.
     * @param stackId the stack id, null or blank when the selection names none
     * @return the stack of the contract, null when it names none
     * @throws CompositionException with STACK_ID_UNKNOWN or STACK_UNAVAILABLE when it cannot be resolved
     */
    private Stack stackOf(String stackId) {
        if (stackId == null || stackId.isBlank()) {
            return null;
        }
        if (stackBaseTemplates == null) {
            throw new CompositionException(PracticalErrorCode.STACK_UNAVAILABLE,
                    "this deployment cannot resolve the web stacks, so it cannot run " + stackId.trim());
        }
        return stackBaseTemplates.requireStack(stackId.trim()).stack();
    }

    private static TechnologySelectionResponse needs(List<String> selection, Question question, String message) {
        return new TechnologySelectionResponse(TechnologyDefinitions.CATALOG_VERSION, selection, NEEDS_CLARIFICATION,
                null, null, null, null, null, List.of(question), null, message, null);
    }

    private static TechnologySelectionResponse notApplicable(List<String> selection) {
        return refused(selection, "execution_function_not_applicable",
                "execution_function applies to a standalone JavaScript selection only");
    }

    private static TechnologySelectionResponse refused(List<String> selection, String code, String message) {
        return new TechnologySelectionResponse(TechnologyDefinitions.CATALOG_VERSION, selection, UNSUPPORTED, null,
                null, null, null, null, null, code, message, null);
    }

    // A frontend framework or a persistence alone is not a language: it needs a host, so it is never one file.
    private static boolean isOneStandaloneLanguage(List<String> selection) {
        return selection.size() == ONE_TECHNOLOGY && !ANGULAR.equals(selection.get(0)) && !H2.equals(selection.get(0));
    }

    private static Component component(String id, String role) {
        return new Component(id, role, TechnologyDefinitions.byId(id).orElseThrow().runtime());
    }

    private static FrontendKind frontendOf(String id) {
        return switch (id) {
            case ANGULAR -> FrontendKind.ANGULAR;
            case TYPESCRIPT -> FrontendKind.TYPESCRIPT;
            default -> FrontendKind.JAVASCRIPT;
        };
    }

    // Unknown ids are an error, not an unsupported combination: there is no canonical selection to answer with.
    private static List<String> canonical(List<String> requested) {
        if (requested == null || requested.isEmpty()) {
            throw new CompositionException(PracticalErrorCode.TECHNOLOGY_SELECTION_INVALID,
                    "technologies must name at least one catalog technology");
        }
        Set<String> wanted = new HashSet<>();
        for (String id : requested) {
            if (id == null || id.isBlank()) {
                throw new CompositionException(PracticalErrorCode.TECHNOLOGY_SELECTION_INVALID,
                        "technologies must not contain blank ids");
            }
            wanted.add(id.trim());
        }
        List<String> known = TechnologyDefinitions.all().stream().map(TechnologyDefinition::id).toList();
        List<String> unknown = wanted.stream().filter(id -> !known.contains(id)).sorted().toList();
        if (!unknown.isEmpty()) {
            throw new CompositionException(PracticalErrorCode.TECHNOLOGY_UNKNOWN,
                    "Unknown technologies " + unknown + "; known: " + known);
        }
        return known.stream().filter(wanted::contains).toList();
    }

    /**
     * What backs the application: the persistence the selection asks for and the web stack it names.
     * @param persistence the application persistence, null for none
     * @param stackId the web stack id, null when the selection names none
     */
    private record Backing(PersistenceKind persistence, String stackId) {
    }
}
