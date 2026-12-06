package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.authoring.domain.RepositoryPathPolicy;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentTemplateSources.TemplateSource;
import ar.edu.utn.frc.tup.p4.composition.domain.ComponentGradability;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDiagnostic;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Component;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Task;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionLimits;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionValidator;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.ExecutionMode;
import ar.edu.utn.frc.tup.p4.composition.domain.InvalidCompositionException;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Proposes the files of a new component. It is a pure function of the draft, the intent and the template files:
 * it never reads Git by itself, never writes, never overwrites a draft file and never invents content that is not
 * in the pinned template. The caller saves the proposal through the ordinary template save, so the existing
 * compare-and-swap on the refs stays the only way anything reaches Git.
 */
// Supresión puntual: contrato de dominio, sin cambiar la conducta.
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
public final class ComponentScaffoldPlanner {

    /** Draft has no composition file. */
    static final String ABSENT_LEGACY = "COMPOSITION_ABSENT_LEGACY";

    /** A root is occupied by draft files or by another component. */
    static final String ROOT_CONFLICT = "ROOT_PATH_CONFLICT";

    /** A file the template would create already exists. */
    static final String PATH_EXISTS = "PATH_EXISTS";

    /** The template lacks files its toolchain layout requires. */
    static final String LAYOUT_INCOMPLETE = "TEMPLATE_LAYOUT_INCOMPLETE";

    /** The template cannot be read, or contributes nothing a component could receive. */
    static final String SOURCE_UNAVAILABLE = "TEMPLATE_SOURCE_UNAVAILABLE";

    /** The new component repeats an id. */
    private static final String ID_CONFLICT = "COMPONENT_ID_CONFLICT";

    /** Field of the intent the dialog names the component in. */
    private static final String NAME_FIELD = "name";

    /** Field of the intent the dialog names the root in. */
    private static final String ROOT_FIELD = "root_path";

    /** Field of the request that names the web stack chosen. */
    private static final String STACK_FIELD = "stack_id";

    /** Field of the intent the template problems belong to when the component names no stack. */
    private static final String TECHNOLOGY_FIELD = "technology_id";

    /** Document is unreadable. */
    private static final String DOCUMENT_INVALID = "COMPOSITION_DOCUMENT_INVALID";

    /** Folders and files that are never scaffolded: private tests and platform metadata. */
    private static final Set<String> PRIVATE_TOP = Set.of("tests", ".tpi");

    /** Serializer of the proposed composition: stable member order, no nulls. */
    private static final ObjectMapper WRITER = new ObjectMapper()
            .setSerializationInclusion(JsonInclude.Include.NON_NULL)
            .enable(SerializationFeature.INDENT_OUTPUT);

    /** Execution budget. */
    private final CompositionLimits limits;

    /**
     * Creates the planner.
     * @param executionLimits the execution budget
     */
    public ComponentScaffoldPlanner(CompositionLimits executionLimits) {
        this.limits = executionLimits;
    }

    /**
     * What the professor asked for.
     * @param technologyId catalog technology
     * @param function BACKEND or FRONTEND
     * @param name the component id
     * @param rootPath the directory the component lives in, the folder of its stack when one is chosen
     * @param includeExamples whether the files the pinned template stages under {@code examples/} are copied to
     *        the component root; authoring only, so it never reaches the composition document
     * @param stackId web stack the professor picked, null for a component without one
     * @param displayName optional human-readable name of the component, null when none was typed
     */
    public record ScaffoldIntent(String technologyId, ExecutionFunction function, String name, String rootPath,
            boolean includeExamples, String stackId, String displayName) {

        /**
         * Creates an intent that asks for no examples and picks no stack.
         * @param catalogTechnology catalog technology
         * @param executionFunction BACKEND or FRONTEND
         * @param componentId the component id
         * @param componentRoot the directory the component lives in
         */
        public ScaffoldIntent(String catalogTechnology, ExecutionFunction executionFunction, String componentId,
                String componentRoot) {
            this(catalogTechnology, executionFunction, componentId, componentRoot, false, null, null);
        }

        /**
         * Creates an intent that picks no stack.
         * @param catalogTechnology catalog technology
         * @param executionFunction BACKEND or FRONTEND
         * @param componentId the component id
         * @param componentRoot the directory the component lives in
         * @param examples whether the examples the template stages are copied to the component root
         */
        public ScaffoldIntent(String catalogTechnology, ExecutionFunction executionFunction, String componentId,
                String componentRoot, boolean examples) {
            this(catalogTechnology, executionFunction, componentId, componentRoot, examples, null, null);
        }

        /**
         * Creates an intent without a display name.
         * @param catalogTechnology catalog technology
         * @param executionFunction BACKEND or FRONTEND
         * @param componentId the component id
         * @param componentRoot the directory the component lives in
         * @param examples whether the examples the template stages are copied to the component root
         * @param pickedStack web stack the professor picked, null for none
         */
        @SuppressWarnings("PMD.ExcessiveParameterList")
        public ScaffoldIntent(String catalogTechnology, ExecutionFunction executionFunction, String componentId,
                String componentRoot, boolean examples, String pickedStack) {
            this(catalogTechnology, executionFunction, componentId, componentRoot, examples, pickedStack, null);
        }
    }

    /**
     * Runtime and mode the capabilities allow for the intent.
     * @param runtimeRef approved runtime of the technology
     * @param mode execution mode
     */
    public record Chosen(String runtimeRef, ExecutionMode mode) {
    }

    /**
     * A problem, addressed to a field of the intent.
     * @param code stable code
     * @param field intent field it belongs to, {@code technology_id}, {@code name}, {@code root_path}
     * @param componentId component it is about, if any
     * @param message explanation without file content
     * @param repairable whether the professor can fix it by changing the intent or the draft
     */
    public record ScaffoldDiagnostic(String code, String field, String componentId, String message,
            boolean repairable) {
    }

    /**
     * The outcome.
     * @param proposed whether files are proposed
     * @param files the files to add to the draft, the updated composition first, then the private evaluation when
     *        it changes; empty when rejected
     * @param diagnostics the problems; empty when proposed
     * @param warnings what the professor must know about a proposal that does not block it
     */
    public record ScaffoldProposal(boolean proposed, List<WorkspaceFile> files,
            List<ScaffoldDiagnostic> diagnostics, List<ScaffoldDiagnostic> warnings) {

        /** Copies the lists. */
        @SuppressWarnings("PMD.UnusedAssignment") // Compact record parameters initialize their implicit fields.
        public ScaffoldProposal {
            files = List.copyOf(files);
            diagnostics = List.copyOf(diagnostics);
            warnings = warnings == null ? List.of() : List.copyOf(warnings);
        }

        /**
         * Creates an outcome without warnings.
         * @param isProposed whether files are proposed
         * @param proposedFiles the files to add to the draft
         * @param problems the problems
         */
        public ScaffoldProposal(boolean isProposed, List<WorkspaceFile> proposedFiles,
                List<ScaffoldDiagnostic> problems) {
            this(isProposed, proposedFiles, problems, List.of());
        }

        static ScaffoldProposal rejected(List<ScaffoldDiagnostic> diagnostics) {
            return new ScaffoldProposal(false, List.of(), diagnostics);
        }
    }

    /**
     * Everything one plan needs, grouped so the planner keeps a single entry point.
     * @param intent what was asked, including whether the examples the template stages are copied
     * @param draftComposition the composition text of the draft, null when the draft has none
     * @param draftPaths every path of the draft
     * @param chosen the runtime and mode the capabilities allow
     * @param source the pinned template, or why there is none
     * @param templateFiles reads the template files; called only when everything else is acceptable
     * @param requiredFiles files, relative to the component, its toolchain layout requires
     * @param stackCheck problems of the stack ids of a document; empty when every stack is usable
     * @param draftEvaluation the private evaluation text of the draft, null when the challenge has none
     * @param httpPorts the port an HTTP service backend listens on, so a new frontend can proxy to it; null when
     *        unknown, which leaves the frontend as its template wrote it
     * @param challengeTechnologyId catalog technology of the language of the challenge, null when unknown; a console
     *        backend of that language needs no console stack of its own
     */
    public record PlanContext(ScaffoldIntent intent, String draftComposition, Set<String> draftPaths,
            Chosen chosen, TemplateSource source, Supplier<List<WorkspaceFile>> templateFiles,
            List<String> requiredFiles, Function<CompositionDocument, List<CompositionDiagnostic>> stackCheck,
            String draftEvaluation, Function<Component, OptionalInt> httpPorts, String challengeTechnologyId) {
    }

    /**
     * Plans the component, optionally with the example files its template stages and never with a web stack.
     * @param intent what was asked, including whether the examples the template stages are copied
     * @param draftComposition the composition text of the draft, null when the draft has none
     * @param draftPaths every path of the draft
     * @param chosen the runtime and mode the capabilities allow
     * @param source the pinned template, or why there is none
     * @param templateFiles reads the template files; called only when everything else is acceptable
     * @param requiredFiles files, relative to the component, its toolchain layout requires
     * @return the proposed files, or the problems that must be repaired
     */
    @SuppressWarnings("PMD.ExcessiveParameterList")
    public ScaffoldProposal plan(ScaffoldIntent intent, String draftComposition, Set<String> draftPaths,
            Chosen chosen, TemplateSource source, Supplier<List<WorkspaceFile>> templateFiles,
            List<String> requiredFiles) {
        return plan(new PlanContext(intent, draftComposition, draftPaths, chosen, source, templateFiles,
                requiredFiles, document -> List.of(), null, null, null));
    }

    /**
     * Plans the component of a {@link PlanContext}, optionally with the web stack the professor picked. A stack
     * component runs as the stack does and lives in the folder the stack template is scaffolded to, so its root
     * is {@code components/<id>} whatever the dialog asked for. The stack itself (known, matching, available) is
     * judged by the context's {@code stackCheck}, which the service layer supplies, so this planner stays pure.
     * Without a stack the output is the same as before.
     * @param context everything one plan needs
     * @return the proposed files, or the problems that must be repaired
     */
    public ScaffoldProposal plan(PlanContext context) {
        ScaffoldIntent intent = context.intent();
        String draftComposition = context.draftComposition();
        Set<String> draftPaths = context.draftPaths();
        Chosen chosen = context.chosen();
        TemplateSource source = context.source();
        Supplier<List<WorkspaceFile>> templateFiles = context.templateFiles();
        List<String> requiredFiles = context.requiredFiles();
        Function<CompositionDocument, List<CompositionDiagnostic>> stackCheck = context.stackCheck();
        if (draftComposition == null || draftComposition.isBlank()) {
            return rejected(ABSENT_LEGACY, null, null, "The draft has no .tpi/composition.json; a project without a"
                    + " composition is not adopted implicitly", false);
        }
        CompositionDocument current;
        try {
            current = CompositionParser.parsePublic(draftComposition.getBytes(StandardCharsets.UTF_8)).document();
        } catch (InvalidCompositionException unreadable) {
            return rejected(DOCUMENT_INVALID, null, null, "The composition of the draft cannot be read; repair it"
                    + " first", true);
        }
        String root = rootOf(intent);
        List<ScaffoldDiagnostic> conflicts = conflicts(intent, root, current, draftPaths);
        if (!conflicts.isEmpty()) {
            return ScaffoldProposal.rejected(conflicts);
        }
        List<Component> others = current.components() == null ? List.of() : current.components();
        Component added = withDefaultStack(intent, newComponent(intent, chosen, root), others, stackCheck,
                context.challengeTechnologyId());
        CompositionDocument proposed = withComponent(current, added);
        List<ScaffoldDiagnostic> structural = introducedBy(current, proposed);
        if (!structural.isEmpty()) {
            return ScaffoldProposal.rejected(structural);
        }
        List<ScaffoldDiagnostic> stackProblems = introducedStackProblems(intent, current, proposed, stackCheck);
        if (!stackProblems.isEmpty()) {
            return ScaffoldProposal.rejected(stackProblems);
        }
        if (!source.verified()) {
            return rejected(source.unavailableCode(), templateField(intent), null, source.reason(), false);
        }
        List<WorkspaceFile> relative = componentFiles(source, templateFiles.get());
        List<WorkspaceFile> project = StackTemplateScaffold.projectFiles(rootPrefix(root), relative);
        if (project.isEmpty()) {
            return emptyTemplate(intent, source);
        }
        List<String> missing = missing(requiredFiles, project, root);
        if (!missing.isEmpty()) {
            return rejected(LAYOUT_INCOMPLETE, templateField(intent), null, "The pinned template lacks required"
                    + " files: " + String.join(", ", missing), false);
        }
        List<WorkspaceFile> scaffold = StackTemplateScaffold.files(rootPrefix(root), relative,
                intent.includeExamples());
        List<String> existing = scaffold.stream().map(WorkspaceFile::path).filter(draftPaths::contains).toList();
        if (!existing.isEmpty()) {
            return rejected(PATH_EXISTS, ROOT_FIELD, intent.name(), existing.size() + " file(s) of the template"
                    + " already exist in the draft and are never overwritten, for example " + existing.get(0), true);
        }
        FrontendProxy.Wired wired = FrontendProxy.wire(added, others, ".".equals(root) ? "" : root + "/", scaffold,
                context.httpPorts());
        if (wiringApplies(current, added, wired)) {
            added = wired.frontend();
            proposed = withComponent(current, added);
            scaffold = wired.files();
        }
        List<WorkspaceFile> files = new ArrayList<>();
        files.add(new WorkspaceFile(CompositionDocument.PATH, write(proposed)));
        List<ScaffoldDiagnostic> warnings = new ArrayList<>();
        ScaffoldEvaluationEntry.adding(context.draftEvaluation(), current, proposed, added,
                limits.maxSelectedComponents())
                .ifPresent(entry -> {
                    files.add(new WorkspaceFile(EvaluationDocument.PATH, entry.json()));
                    entry.notSelected().ifPresent(message -> warnings.add(new ScaffoldDiagnostic(
                            ScaffoldEvaluationEntry.NOT_SELECTED, null, intent.name(), message, true)));
                });
        files.addAll(scaffold);
        return new ScaffoldProposal(true, files, List.of(), warnings);
    }

    // The wired frontend replaces the plain one only when it changes something and introduces no problem.
    private boolean wiringApplies(CompositionDocument current, Component added, FrontendProxy.Wired wired) {
        return !wired.frontend().equals(added)
                && introducedBy(current, withComponent(current, wired.frontend())).isEmpty();
    }

    /**
     * Refuses a template that contributes no public file. A stack template is judged by the stack the professor
     * picked; a technology template has no field of its own to point at, so the cause is the template itself and is
     * reported as an unavailable source naming it, never as a layout problem listing every slot it would need.
     * @param intent what was asked
     * @param source the pinned template that was read
     * @return the refusal
     */
    private static ScaffoldProposal emptyTemplate(ScaffoldIntent intent, TemplateSource source) {
        if (intent.stackId() != null) {
            return rejected(LAYOUT_INCOMPLETE, STACK_FIELD, null, "The pinned template has no public files", false);
        }
        return rejected(SOURCE_UNAVAILABLE, TECHNOLOGY_FIELD, null, "The template " + source.repository() + "@"
                + source.commitSha() + " contributes no public file, so there is nothing to scaffold from", false);
    }

    /**
     * Problems the new component would introduce in the stack contract; those the draft already had do not block
     * adding it. The check runs with or without a stack: a backend without one still counts as an HTTP service
     * when it runs as one, so the second one is refused here instead of only at validation, while a console
     * backend is not a service and is still accepted. The problem is reported under the field the professor
     * would change: the stack when the component names one, its technology otherwise.
     * @param intent what was asked
     * @param before the composition of the draft
     * @param after the composition with the new component
     * @param stackCheck the check the service layer supplies
     * @return the problems, empty when every one of them is already in the draft
     */
    private static List<ScaffoldDiagnostic> introducedStackProblems(ScaffoldIntent intent,
            CompositionDocument before, CompositionDocument after,
            Function<CompositionDocument, List<CompositionDiagnostic>> stackCheck) {
        List<CompositionDiagnostic> already = stackCheck.apply(before);
        return stackCheck.apply(after).stream().filter(item -> !already.contains(item))
                .map(item -> new ScaffoldDiagnostic(item.code(), templateField(intent), item.componentId(),
                        item.message(), ComponentStackPolicy.isRepairable(item.code()))).toList();
    }

    /**
     * The folder of the new component: the folder of its stack when one is chosen, the one the dialog asked for
     * otherwise. A stack template is scaffolded under {@code components/<id>}, so that is where it must live.
     * @param intent what was asked
     * @return the repository folder of the component
     */
    private static String rootOf(ScaffoldIntent intent) {
        return intent.stackId() == null || intent.name() == null ? intent.rootPath()
                : ComponentStackPolicy.rootOf(intent.name());
    }

    private static List<ScaffoldDiagnostic> conflicts(ScaffoldIntent intent, String root, CompositionDocument current,
            Set<String> draftPaths) {
        List<ScaffoldDiagnostic> found = new ArrayList<>();
        List<Component> components = current.components() == null ? List.of() : current.components();
        if (components.stream().anyMatch(component -> component != null && intent.name() != null
                && intent.name().equals(component.id()))) {
            found.add(new ScaffoldDiagnostic(ID_CONFLICT, NAME_FIELD, intent.name(),
                    "A component with this id already exists", true));
        }
        if (root != null && !".".equals(root) && RepositoryPathPolicy.ALL_REPOSITORY_EXCEPT_GIT.isAllowed(root)) {
            boolean nests = components.stream().filter(component -> component != null && component.root() != null
                    && !".".equals(component.root())).anyMatch(component -> overlaps(root, component.root()));
            boolean occupied = draftPaths.stream().anyMatch(path -> path.equals(root) || path.startsWith(root + "/"));
            if (nests || occupied) {
                found.add(new ScaffoldDiagnostic(ROOT_CONFLICT, ROOT_FIELD, intent.name(),
                        "The root is used by another component or already holds files of the draft", true));
            }
        }
        return found;
    }

    private static boolean overlaps(String first, String second) {
        return first.equals(second) || first.startsWith(second + "/") || second.startsWith(first + "/");
    }

    private static Component newComponent(ScaffoldIntent intent, Chosen chosen, String root) {
        List<Task> tasks = ComponentGradability.defaultTasks(intent.function(), intent.technologyId(),
                intent.stackId());
        // The mode is the one the capabilities chose, which already comes from the stack contract for a stack.
        return new Component(intent.name(), intent.technologyId(), chosen.runtimeRef(), intent.function(),
                chosen.mode(), root,
                tasks, List.of(), List.of(), intent.stackId(), intent.displayName());
    }

    // A component added without a stack takes the stack the Sandbox grades its technology with, when it is usable:
    // the frontend stack of a frontend, the console stack of a script-language console backend.
    private static Component withDefaultStack(ScaffoldIntent intent, Component component, List<Component> others,
            Function<CompositionDocument, List<CompositionDiagnostic>> stackCheck,
            String challengeTechnologyId) {
        if (intent.stackId() != null) {
            return component;
        }
        return ComponentStackPolicy.withUsableConsoleStack(
                ComponentStackPolicy.withUsableFrontendStack(component, others, stackCheck), others, stackCheck,
                challengeTechnologyId);
    }

    private static CompositionDocument withComponent(CompositionDocument current, Component added) {
        List<Component> all = new ArrayList<>(current.components() == null ? List.of() : current.components());
        all.add(added);
        return new CompositionDocument(current.compositionVersion(), current.catalogVersion(), all);
    }

    // Problems the new component introduces; those the draft already had do not block adding it.
    private List<ScaffoldDiagnostic> introducedBy(CompositionDocument before, CompositionDocument after) {
        List<CompositionDiagnostic> already = CompositionValidator.validate(before, limits);
        return CompositionValidator.validate(after, limits).stream().filter(item -> !already.contains(item))
                .map(item -> new ScaffoldDiagnostic(item.code(), fieldOf(item.code()), item.componentId(),
                        item.message(), true)).toList();
    }

    static String fieldOf(String code) {
        return switch (code) {
            case "COMPONENT_ID_INVALID", ID_CONFLICT -> NAME_FIELD;
            case "COMPONENT_ROOT_INVALID" -> ROOT_FIELD;
            case "STACK_ID_INVALID" -> STACK_FIELD;
            case "DISPLAY_NAME_INVALID" -> "display_name";
            default -> TECHNOLOGY_FIELD;
        };
    }

    /**
     * Field the problems of the template belong to: the stack the professor picked, so the dialog can point at it,
     * or the technology when the component names no stack.
     * @param intent what was asked
     * @return {@code stack_id} or {@code technology_id}
     */
    private static String templateField(ScaffoldIntent intent) {
        return intent.stackId() == null ? TECHNOLOGY_FIELD : STACK_FIELD;
    }

    /**
     * Reads the template files as component-relative files: the subtree prefix is stripped and only what may be
     * published is kept, so the shared scaffold places the same content the component would receive.
     * @param source the pinned template
     * @param templateFiles the files of the repository at the pinned commit
     * @return the public files relative to the component
     */
    private static List<WorkspaceFile> componentFiles(TemplateSource source, List<WorkspaceFile> templateFiles) {
        String subtree = source.subtree() == null ? "" : source.subtree();
        return templateFiles.stream().filter(file -> file.path() != null && file.path().startsWith(subtree))
                .map(file -> new WorkspaceFile(file.path().substring(subtree.length()), file.content()))
                .filter(file -> isPublic(file.path())).toList();
    }

    /**
     * The prefix of the paths under a component: nothing for the legacy repository root.
     * @param root the root of the component
     * @return the folder of the component, empty for {@code .}
     */
    private static String rootPrefix(String root) {
        return ".".equals(root) ? "" : root;
    }

    private static boolean isPublic(String path) {
        if (path.isEmpty() || !RepositoryPathPolicy.ALL_REPOSITORY_EXCEPT_GIT.isAllowed(path)
                || "grading.yml".equals(path)) {
            return false;
        }
        return !PRIVATE_TOP.contains(path.substring(0, path.indexOf('/') < 0 ? path.length() : path.indexOf('/')));
    }

    private static List<String> missing(List<String> requiredFiles, List<WorkspaceFile> scaffold, String root) {
        String prefix = ".".equals(root) ? "" : root + "/";
        Set<String> present = Set.copyOf(scaffold.stream().map(file -> file.path().substring(prefix.length()))
                .toList());
        return requiredFiles.stream().filter(path -> !present.contains(path)).toList();
    }

    /**
     * Writes a composition document the way every proposal of the composition module writes it.
     * @param document the document
     * @return the JSON text, ending in a newline
     */
    public static String write(CompositionDocument document) {
        try {
            return WRITER.writeValueAsString(document) + "\n";
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Cannot serialize the composition", failure);
        }
    }

    private static ScaffoldProposal rejected(String code, String field, String componentId, String message,
            boolean repairable) {
        return ScaffoldProposal.rejected(List.of(new ScaffoldDiagnostic(code, field, componentId, message,
                repairable)));
    }
}
