package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.composition.application.ComponentScaffoldPlanner.ScaffoldDiagnostic;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Component;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionValidator;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.InvalidCompositionException;
import ar.edu.utn.frc.tup.p4.composition.domain.V1Projection;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingDescriptor;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.SuiteToComponentBlock;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Moves the project that lives in the repository root into its own folder when a composition with the component the
 * professor adds can no longer be expressed by composition version 1. A version 2 stack mounts every component in its
 * own folder, so the root {@code .} can only stay while version 1 expresses the composition; once it cannot, the
 * root project relocates to {@code components/<id>}, the folder every other component of a version 2 composition
 * already uses ({@link ComponentStackPolicy#rootOf}).
 *
 * <p>It is a pure function of the composition the proposal produced, the private evaluation and the files of the
 * draft: it reads nothing and writes nothing. What it returns is the new composition and evaluation, the files at
 * their new path and the old paths the editor must delete, so the ordinary template save applies it in one step.
 * The public files of the root project and its private tests move ({@link RootMoveLayout}); the grading descriptor
 * is rewritten when the folders now give its suite map.
 */
@SuppressWarnings("PMD.CommentSize")
final class RootComponentMove {

    /** Code of a draft that holds files the move cannot read. */
    static final String UNSAVED_FILES = "ROOT_MOVE_UNSAVED_FILES";

    /** Code of the warning that names binary files the move leaves where they are. */
    static final String BINARY_LEFT = "ROOT_MOVE_BINARY_FILES_LEFT";

    /** Extensions of files that hold bytes, not text, whatever their decoded content looks like. */
    private static final Set<String> BINARY_EXTENSIONS = Set.of("jar", "class", "war", "zip", "gz", "tar", "png", "jpg",
            "jpeg", "gif", "ico", "bmp", "webp", "pdf", "exe", "dll", "so", "woff", "woff2", "ttf", "eot", "mp3",
            "mp4");

    /** The NUL character, which text never holds. */
    private static final char NUL = (char) 0;

    /** What a decoder writes in place of bytes that are not valid UTF-8. */
    private static final char REPLACEMENT = '�';

    /** Field of the intent the root belongs to. */
    private static final String ROOT_FIELD = "root_path";

    /** The tests root a version 1 job ran its suites against. */
    private static final String TESTS_ROOT = "tests/";

    private RootComponentMove() {
    }

    /**
     * The files of the draft a move reads.
     * @param saved the files of the saved revision, public and private
     * @param edited the content of the files the editor holds, preferred over the saved one
     * @param draftPaths every path of the draft, which decides what exists
     */
    record Tree(List<WorkspaceFile> saved, Map<String, String> edited, Set<String> draftPaths) {

        String contentOf(String path) {
            if (edited.containsKey(path)) {
                return edited.get(path);
            }
            return saved.stream().filter(file -> file != null && path.equals(file.path()))
                    .map(WorkspaceFile::content).findFirst().orElse(null);
        }
    }

    /**
     * A proposal with the move applied, or as it was when no move is needed.
     * @param files the files of the proposal: the composition first, the evaluation when it changes, the rest after
     * @param deletedPaths the old paths of the moved project, empty when nothing moves
     * @param diagnostics why the move is refused, empty otherwise
     * @param warnings what the move leaves untouched without refusing, such as binary files
     */
    record Applied(List<WorkspaceFile> files, List<String> deletedPaths, List<ScaffoldDiagnostic> diagnostics,
            List<ScaffoldDiagnostic> warnings) {

        /** Copies the lists. */
        @SuppressWarnings("PMD.UnusedAssignment") // Compact record parameters initialize their implicit fields.
        Applied {
            files = List.copyOf(files);
            deletedPaths = List.copyOf(deletedPaths);
            diagnostics = List.copyOf(diagnostics);
            warnings = List.copyOf(warnings);
        }
    }

    /**
     * Applies the move to a proposal when its composition needs it. The first proposed file is the composition.
     * @param proposed the files the planner proposed
     * @param draftEvaluation the evaluation of the draft, the one the proposal rewrites when it carries none
     * @param tree the files of the draft
     * @return the proposal with the root project relocated and its old paths to delete, or why it cannot
     */
    static Applied apply(List<WorkspaceFile> proposed, String draftEvaluation, Tree tree) {
        CompositionDocument document = parse(proposed.get(0).content());
        if (document == null || !needed(document)) {
            return new Applied(proposed, List.of(), List.of(), List.of());
        }
        String evaluation = proposed.stream().filter(file -> EvaluationDocument.PATH.equals(file.path()))
                .map(WorkspaceFile::content).findFirst().orElse(draftEvaluation);
        Component root = rootComponent(document).orElseThrow();
        String target = ComponentStackPolicy.rootOf(root.id());
        List<Component> others = document.components().stream()
                .filter(component -> !root.id().equals(component.id())).toList();
        Moved moved = moved(root, target, others, tree, proposed);
        if (!moved.diagnostics().isEmpty()) {
            return new Applied(List.of(), List.of(), moved.diagnostics(), List.of());
        }
        Optional<String> newEvaluation = RootMoveDocuments.evaluationWith(evaluation, root.id(), target,
                moved.renames()::get);
        List<WorkspaceFile> files = new ArrayList<>();
        files.add(new WorkspaceFile(CompositionDocument.PATH,
                ComponentScaffoldPlanner.write(RootMoveDocuments.relocated(document, root, target))));
        boolean carriesEvaluation = proposed.stream().anyMatch(file -> EvaluationDocument.PATH.equals(file.path()));
        String evaluationText = newEvaluation.orElse(evaluation);
        if (newEvaluation.isPresent() || carriesEvaluation) {
            files.add(new WorkspaceFile(EvaluationDocument.PATH, evaluationText));
        }
        proposed.stream().skip(1).filter(file -> !EvaluationDocument.PATH.equals(file.path())).forEach(files::add);
        files.addAll(moved.files());
        suiteMapAfter(moved, tree, evaluationText).ifPresent(grading -> files.add(
                new WorkspaceFile(SuiteToComponentDerivation.GRADING_PATH, grading)));
        return new Applied(withFollowingSelectors(files, root.id(), moved.renames(), tree), moved.deleted(),
                List.of(), moved.warnings());
    }

    // The proposal with the Vitest files in select.classes of the root suites
    // following their hidden files. Version 1 ran them against the tests root
    // tests/; the Sandbox runs a component with a source root against
    // tests/components/<id>/ and Vitest reports a file by its path below it, so
    // hidden/index.spec.js of a frontend becomes tests/hidden/index.spec.js.
    // Java and C# class names never change.
    private static List<WorkspaceFile> withFollowingSelectors(List<WorkspaceFile> files, String rootId,
            Map<String, String> renames, Tree tree) {
        String testsRoot = EvaluationDocument.HIDDEN_ROOT + rootId + "/";
        Map<String, String> selectors = new LinkedHashMap<>();
        renames.forEach((from, to) -> {
            if (from.startsWith(TESTS_ROOT) && to.startsWith(testsRoot)) {
                selectors.put(from.substring(TESTS_ROOT.length()), to.substring(testsRoot.length()));
            }
        });
        selectors.entrySet().removeIf(entry -> entry.getKey().equals(entry.getValue()));
        int carried = indexOfGrading(files);
        String grading = carried >= 0 ? files.get(carried).content()
                : tree.draftPaths().contains(GradingDescriptor.PATH) ? tree.contentOf(GradingDescriptor.PATH) : null;
        if (selectors.isEmpty() || grading == null) {
            return files;
        }
        Optional<GradingDescriptor> descriptor = GradingDescriptor.read(grading).descriptor();
        if (descriptor.isEmpty()) {
            return files;
        }
        Set<String> suites = descriptor.get().suiteIds().stream().filter(suite -> !descriptor.get().hasMapping()
                || rootId.equals(descriptor.get().suiteToComponent().get(suite))).collect(Collectors.toSet());
        String followed = SuiteToComponentBlock.withVitestClassSelectors(grading, suites, selectors);
        if (followed.equals(grading)) {
            return files;
        }
        List<WorkspaceFile> result = new ArrayList<>(files);
        WorkspaceFile rewritten = new WorkspaceFile(GradingDescriptor.PATH, followed);
        if (carried >= 0) {
            result.set(carried, rewritten);
        } else {
            result.add(rewritten);
        }
        return result;
    }

    private static int indexOfGrading(List<WorkspaceFile> files) {
        for (int index = 0; index < files.size(); index++) {
            if (GradingDescriptor.PATH.equals(files.get(index).path())) {
                return index;
            }
        }
        return -1;
    }

    // The files that move, read from the editor first and from the saved revision otherwise.
    private record Moved(List<WorkspaceFile> files, List<String> deleted, Map<String, String> renames,
            List<ScaffoldDiagnostic> diagnostics, List<ScaffoldDiagnostic> warnings) {
    }

    private static Moved moved(Component root, String target, List<Component> others, Tree tree,
            List<WorkspaceFile> proposed) {
        Map<String, String> renames = new LinkedHashMap<>();
        for (String path : tree.draftPaths().stream().sorted().toList()) {
            RootMoveLayout.destination(path, target, root, others).ifPresent(to -> renames.put(path, to));
        }
        List<String> binaries = renames.keySet().stream().filter(path -> isBinary(path, tree.contentOf(path))).toList();
        binaries.forEach(renames::remove);
        Set<String> occupied = new HashSet<>(tree.draftPaths());
        proposed.forEach(file -> occupied.add(file.path()));
        Optional<ScaffoldDiagnostic> conflict = conflictOf(root, target, others, occupied, renames);
        if (conflict.isPresent()) {
            return new Moved(List.of(), List.of(), renames, List.of(conflict.get()), List.of());
        }
        List<String> unsaved = renames.keySet().stream().filter(path -> tree.contentOf(path) == null).toList();
        if (!unsaved.isEmpty()) {
            return new Moved(List.of(), List.of(), renames, List.of(new ScaffoldDiagnostic(UNSAVED_FILES, ROOT_FIELD,
                    root.id(), unsaved.size() + " file(s) of " + root.id() + " have no content the preview can read,"
                            + " for example " + unsaved.get(0) + ", and moving the project to " + target
                            + " would leave them behind; send their content in draft.files or save the draft first",
                    true)), List.of());
        }
        List<WorkspaceFile> files = renames.entrySet().stream()
                .map(entry -> new WorkspaceFile(entry.getValue(), tree.contentOf(entry.getKey()))).toList();
        return new Moved(files, List.copyOf(renames.keySet()), renames, List.of(),
                binaryWarning(root, target, binaries));
    }

    // The text pipeline of the template reads and writes files as text, so bytes cannot travel to a new path intact.
    private static List<ScaffoldDiagnostic> binaryWarning(Component root, String target, List<String> binaries) {
        if (binaries.isEmpty()) {
            return List.of();
        }
        return List.of(new ScaffoldDiagnostic(BINARY_LEFT, ROOT_FIELD, root.id(), binaries.size()
                + " binary file(s) of " + root.id() + " stay where they are because the editor cannot move bytes: "
                + String.join(", ", binaries) + "; move them to " + target + " by hand if the project needs them",
                false));
    }

    // Bytes decoded as text leave replacement or NUL characters; a known binary extension counts even without content.
    private static boolean isBinary(String path, String content) {
        int dot = path.lastIndexOf('.');
        String extension = dot < 0 ? "" : path.substring(dot + 1).toLowerCase(java.util.Locale.ROOT);
        return BINARY_EXTENSIONS.contains(extension) || content != null
                && (content.indexOf(NUL) >= 0 || content.indexOf(REPLACEMENT) >= 0);
    }

    private static Optional<ScaffoldDiagnostic> conflictOf(Component root, String target, List<Component> others,
            Set<String> occupied, Map<String, String> renames) {
        boolean nests = others.stream().anyMatch(component -> component.root() != null
                && RootMoveLayout.overlaps(target, component.root()));
        boolean taken = occupied.stream().anyMatch(path -> RootMoveLayout.inside(target, path))
                || renames.values().stream().anyMatch(occupied::contains);
        if (!nests && !taken) {
            return Optional.empty();
        }
        return Optional.of(new ScaffoldDiagnostic(ComponentScaffoldPlanner.ROOT_CONFLICT, ROOT_FIELD, root.id(),
                "The project of " + root.id() + " must move out of the repository root to " + target
                        + ", but that folder, or the private folder of the component, is used by another component"
                        + " or already holds files of the draft", false));
    }

    // Once the private tests sit in the folder of the component the folders give the suite map the descriptor needs.
    private static Optional<String> suiteMapAfter(Moved moved, Tree tree, String evaluation) {
        if (moved.renames().values().stream().noneMatch(path -> path.startsWith(TESTS_ROOT))) {
            return Optional.empty();
        }
        Map<String, WorkspaceFile> hidden = new LinkedHashMap<>();
        tree.draftPaths().stream().filter(path -> path.startsWith(TESTS_ROOT) && tree.contentOf(path) != null
                && !moved.renames().containsKey(path))
                .forEach(path -> hidden.put(path, new WorkspaceFile(path, tree.contentOf(path))));
        moved.files().stream().filter(file -> file.path().startsWith(TESTS_ROOT))
                .forEach(file -> hidden.put(file.path(), file));
        if (evaluation != null) {
            hidden.put(EvaluationDocument.PATH, new WorkspaceFile(EvaluationDocument.PATH, evaluation));
        }
        try {
            return SuiteToComponentDerivation.derive(new ArrayList<>(hidden.values()));
        } catch (GradingSuiteMappingException refused) {
            return Optional.empty();
        }
    }

    /**
     * Tells whether the proposed composition needs the move: it keeps a project in the repository root that
     * composition version 1 can no longer express.
     * @param proposed the composition the proposal produced
     * @return true when a component sits in the root and version 1 does not express the composition
     */
    static boolean needed(CompositionDocument proposed) {
        return rootComponent(proposed).isPresent() && !V1Projection.of(proposed).compatible();
    }

    private static Optional<Component> rootComponent(CompositionDocument document) {
        if (document.components() == null) {
            return Optional.empty();
        }
        return document.components().stream().filter(component -> component != null
                && CompositionValidator.LEGACY_ROOT.equals(component.root())).findFirst();
    }

    private static CompositionDocument parse(String text) {
        try {
            return CompositionParser.parsePublic(text.getBytes(StandardCharsets.UTF_8)).document();
        } catch (InvalidCompositionException unreadable) {
            return null;
        }
    }
}
