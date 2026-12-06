package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.InvalidCompositionException;
import ar.edu.utn.frc.tup.p4.engine.toolchain.CSharpSourceTypes;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.parsing.DescriptorRejectedException;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.parsing.SafeYaml;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Derives the {@code suite_to_component} block of {@code tests/grading.yml} from where the hidden tests live: a class
 * belongs to the component whose folder under {@code tests/components/} holds its source. The professor writes
 * nothing new, and points stay per suite, so the weight of a component is the sum of the points of its suites.
 *
 * <p>It only applies to an evaluation with {@code selected_components}. A malformed evaluation or grading file is left
 * alone here: the validators that already read them report it. The rest of the grading file is never reformatted,
 * because a changed byte becomes a new tests commit, which makes attempts look outdated.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.TooManyMethods", "PMD.CyclomaticComplexity", "PMD.GodClass",
        "PMD.AvoidInstantiatingObjectsInLoops"})
public final class SuiteToComponentDerivation {

    /** Path of the grading file on the tests branch. */
    public static final String GRADING_PATH = "tests/grading.yml";

    /** The folders a suite may have its classes in. */
    private static final int ONE_FOLDER = 1;

    /** Root key of the map in the grading file. */
    private static final String MAP_KEY = "suite_to_component";

    /** Start of the top-level block of the map. */
    private static final Pattern MAP_LINE = Pattern.compile("^[\"']?" + MAP_KEY + "[\"']?[ \\t]*:", Pattern.MULTILINE);

    /** An id YAML reads back as the same text without quotes, unless it is one of {@link #YAML_WORDS}. */
    private static final Pattern PLAIN_ID = Pattern.compile("[A-Za-z][A-Za-z0-9_-]*");

    /** Words YAML resolves to a boolean or to null. */
    private static final Set<String> YAML_WORDS = Set.of("y", "n", "yes", "no", "on", "off", "true", "false", "null");

    private SuiteToComponentDerivation() {
    }

    /**
     * Computes the grading file a save must store.
     * @param testsBranch the files of the tests branch the save would leave
     * @return the new content of the grading file; empty when its bytes must not change
     * @throws GradingSuiteMappingException when a suite cannot belong to exactly one evaluated component
     */
    public static Optional<String> derive(List<WorkspaceFile> testsBranch) {
        return pending(testsBranch).map(SuiteToComponentDerivation::spliced);
    }

    /**
     * The map the hidden test folders give, whether or not the stored block already matches it, so a caller can make
     * the folder rule the source of the decision instead of re-deriving it with a weaker one.
     * @param testsBranch the files of the tests branch the save would leave
     * @return the derived map; empty when no suite resolves to a folder (the legacy layout)
     * @throws GradingSuiteMappingException when a suite cannot belong to exactly one evaluated component
     */
    public static Optional<Map<String, String>> mapping(List<WorkspaceFile> testsBranch) {
        return resolved(testsBranch).map(Resolution::derived);
    }

    /**
     * Checks a push, which cannot be rewritten: the map it carries must already be the derived one.
     * @param testsBranch the files of the tests branch the push would leave
     * @return why the push is refused; empty when it is acceptable
     */
    public static Optional<String> pushProblem(List<WorkspaceFile> testsBranch) {
        try {
            return pending(testsBranch).map(change -> GRADING_PATH + " must declare " + MAP_KEY
                    + " as the folders under " + EvaluationDocument.HIDDEN_ROOT
                    + " give it, because a push cannot be rewritten. Expected: " + describe(change.derived()));
        } catch (GradingSuiteMappingException refused) {
            return Optional.of(refused.getMessage());
        }
    }

    /**
     * Requires a composed draft to give every suite of its grading file to exactly one selected component. Unlike
     * {@link #derive}, which leaves a legacy layout alone, a draft that carries {@code .tpi/composition.json} and an
     * evaluation file is composed: an unreadable evaluation, or one that names source roots and selects nothing, is
     * refused here, and so is a suite that matches no selected component folder. A draft without a composition, or
     * whose version 1 composition is graded implicitly (no evaluation file, or an evaluation without source roots),
     * is not judged.
     * @param draft every file of the editor draft
     * @throws GradingSuiteMappingException when the draft is composed and a suite cannot be given to one selected
     *         component, or the evaluation that decides it is unreadable or selects nothing
     */
    public static void requireAssignedToSelected(List<WorkspaceFile> draft) {
        // Without a composition the draft is legacy; without an evaluation file a version 1 composition is graded
        // implicitly through its root project (ImplicitEvaluation). Neither is judged here.
        if (contentOf(draft, CompositionDocument.PATH) == null || contentOf(draft, EvaluationDocument.PATH) == null) {
            return;
        }
        Optional<EvaluationDocument> evaluation = parsedEvaluation(draft);
        if (evaluation.isPresent() && !declaresSourceRoots(evaluation.get())) {
            return;
        }
        Set<String> selected = evaluation.map(SuiteToComponentDerivation::selectedIds).orElse(Set.of());
        if (selected.isEmpty()) {
            throw new GradingSuiteMappingException(PracticalErrorCode.PRACTICAL_GRADING_SUITE_WITHOUT_COMPONENT,
                    "The draft has a composition but " + EvaluationDocument.PATH + " is unreadable or selects"
                            + " no component, so its suites cannot be assigned to a component. Select at least one"
                            + " component in the evaluation.");
        }
        String grading = contentOf(draft, GRADING_PATH);
        if (grading != null && parsed(grading) instanceof Map<?, ?> root) {
            checked(foldersBySuite(root.get("suites"), componentFiles(draft)), selected);
        }
    }

    /**
     * Reads the components the evaluation selects.
     * @param testsBranch the files of the tests branch
     * @return their ids; empty without a readable evaluation or without a selection
     */
    public static Set<String> selectedComponents(List<WorkspaceFile> testsBranch) {
        return parsedEvaluation(testsBranch).map(SuiteToComponentDerivation::selectedIds).orElse(Set.of());
    }

    /**
     * Reads the components the evaluation declares, which is the set the Sandbox accepts a dispatched stack for:
     * the ids of its {@code components} entries plus its {@code selected_components}, in that order.
     * @param testsBranch the files of the tests branch
     * @return the ids; empty when the evaluation is missing, unreadable or declares none, which a caller must treat
     *         as unknown and never as "no component is declared"
     */
    public static Optional<List<String>> declaredComponents(List<WorkspaceFile> testsBranch) {
        return parsedEvaluation(testsBranch).map(document -> {
            Set<String> declared = new LinkedHashSet<>();
            if (document.components() != null) {
                document.components().stream().filter(java.util.Objects::nonNull)
                        .map(EvaluationDocument.ComponentEvaluation::componentId)
                        .filter(id -> id != null && !id.isBlank()).forEach(declared::add);
            }
            declared.addAll(selectedIds(document));
            return declared;
        }).filter(declared -> !declared.isEmpty()).map(List::copyOf);
    }

    /**
     * Parses the evaluation of the tests branch.
     * @param testsBranch the files of the tests branch
     * @return the evaluation, empty when it is missing or cannot be read
     */
    private static Optional<EvaluationDocument> parsedEvaluation(List<WorkspaceFile> testsBranch) {
        String evaluation = contentOf(testsBranch, EvaluationDocument.PATH);
        if (evaluation == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(CompositionParser.parseEvaluation(evaluation.getBytes(StandardCharsets.UTF_8))
                    .document());
        } catch (InvalidCompositionException malformed) {
            return Optional.empty();
        }
    }

    private static Set<String> selectedIds(EvaluationDocument document) {
        return document.selectedComponents() == null ? Set.of()
                : document.selectedComponents().stream().filter(id -> id != null && !id.isBlank())
                        .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    // An evaluation that names no source root keeps the single-project grading of the Sandbox, where suites are not
    // assigned to components.
    private static boolean declaresSourceRoots(EvaluationDocument document) {
        return document.components() != null && document.components().stream()
                .anyMatch(component -> component != null && component.sourceRoot() != null
                        && !component.sourceRoot().isBlank());
    }

    private static Optional<PendingChange> pending(List<WorkspaceFile> testsBranch) {
        return resolved(testsBranch)
                .filter(resolution -> !resolution.derived().equals(textMap(resolution.root().get(MAP_KEY))))
                .map(resolution -> new PendingChange(resolution.text(), resolution.root(), resolution.derived()));
    }

    private static Optional<Resolution> resolved(List<WorkspaceFile> testsBranch) {
        Set<String> selected = selectedComponents(testsBranch);
        String text = contentOf(testsBranch, GRADING_PATH);
        if (selected.isEmpty() || text == null) {
            return Optional.empty();
        }
        Object document = parsed(text);
        if (!(document instanceof Map<?, ?> root)) {
            return Optional.empty();
        }
        Map<String, Set<String>> folders = foldersBySuite(root.get("suites"), componentFiles(testsBranch));
        if (folders.values().stream().allMatch(Set::isEmpty)) {
            return Optional.empty();
        }
        return Optional.of(new Resolution(text, root, checked(folders, selected)));
    }

    /**
     * The grading file, its parsed document and the map the folders give.
     * @param text the text of the grading file
     * @param root its parsed document
     * @param derived the map the hidden test folders give
     */
    private record Resolution(String text, Map<?, ?> root, Map<String, String> derived) {
    }

    private static Object parsed(String text) {
        try {
            return SafeYaml.parse(text);
        } catch (DescriptorRejectedException malformed) {
            return null;
        }
    }

    /**
     * Finds the folders that hold the classes of each suite. {@code select.methods} needs no reading: the Sandbox only
     * accepts it next to exactly one class in {@code select.classes}, and it names methods of that class.
     * @param suites the {@code suites} value of the grading file
     * @param files the files under the component folders
     * @return the folders of each suite in file order; empty when the file does not have the expected shape
     */
    private static Map<String, Set<String>> foldersBySuite(Object suites, List<ComponentFile> files) {
        Map<String, Set<String>> folders = new LinkedHashMap<>();
        if (!(suites instanceof List<?> entries)) {
            return folders;
        }
        for (Object entry : entries) {
            if (!(entry instanceof Map<?, ?> suite) || suite.get("id") == null) {
                return new LinkedHashMap<>();
            }
            Set<String> found = new LinkedHashSet<>();
            for (String selector : classesOf(suite)) {
                files.stream().filter(file -> file.holds(selector)).forEach(file -> found.add(file.component()));
            }
            folders.put(String.valueOf(suite.get("id")), found);
        }
        return folders;
    }

    private static List<String> classesOf(Map<?, ?> suite) {
        if (suite.get("select") instanceof Map<?, ?> select && select.get("classes") instanceof List<?> classes) {
            return classes.stream().filter(java.util.Objects::nonNull).map(String::valueOf).toList();
        }
        return List.of();
    }

    private static Map<String, String> checked(Map<String, Set<String>> folders, Set<String> selected) {
        Map<String, String> derived = new LinkedHashMap<>();
        folders.forEach((suite, found) -> {
            if (found.size() > ONE_FOLDER) {
                throw new GradingSuiteMappingException(PracticalErrorCode.PRACTICAL_GRADING_SUITE_SPANS_COMPONENTS,
                        "Suite '" + suite + "' has classes in more than one component: " + folderList(found)
                                + ". A suite belongs to one component: move its classes, or split it into one suite"
                                + " per component.");
            }
            if (found.isEmpty()) {
                throw new GradingSuiteMappingException(PracticalErrorCode.PRACTICAL_GRADING_SUITE_WITHOUT_COMPONENT,
                        "Suite '" + suite + "' selects classes outside every component folder. Move them under "
                                + EvaluationDocument.HIDDEN_ROOT + "<component id>/.");
            }
            String component = found.iterator().next();
            if (!selected.contains(component)) {
                throw new GradingSuiteMappingException(PracticalErrorCode.PRACTICAL_GRADING_SUITE_IN_SUPPORT_COMPONENT,
                        "Suite '" + suite + "' has its classes in " + folder(component) + ", a component that is"
                                + " not selected for evaluation. Select that component or move the classes.");
            }
            derived.put(suite, component);
        });
        return derived;
    }

    private static String folderList(Set<String> components) {
        return components.stream().map(SuiteToComponentDerivation::folder).collect(Collectors.joining(" and "));
    }

    private static String folder(String component) {
        return EvaluationDocument.HIDDEN_ROOT + component + "/";
    }

    private static String describe(Map<String, String> derived) {
        return derived.entrySet().stream().map(entry -> entry.getKey() + ": " + entry.getValue())
                .collect(Collectors.joining(", "));
    }

    private static Map<String, String> textMap(Object value) {
        Map<String, String> map = new LinkedHashMap<>();
        if (value instanceof Map<?, ?> existing) {
            existing.forEach((key, entry) -> map.put(String.valueOf(key), String.valueOf(entry)));
        }
        return map;
    }

    private static String contentOf(List<WorkspaceFile> files, String path) {
        return files.stream().filter(file -> path.equals(file.path()) && file.content() != null)
                .map(WorkspaceFile::content).findFirst().orElse(null);
    }

    private static List<ComponentFile> componentFiles(List<WorkspaceFile> testsBranch) {
        List<ComponentFile> files = new ArrayList<>();
        for (WorkspaceFile file : testsBranch) {
            String path = file.path() == null ? "" : file.path().replace('\\', '/');
            if (!path.startsWith(EvaluationDocument.HIDDEN_ROOT)) {
                continue;
            }
            String below = path.substring(EvaluationDocument.HIDDEN_ROOT.length());
            int slash = below.indexOf('/');
            if (slash > 0 && slash < below.length() - 1) {
                files.add(new ComponentFile(below.substring(0, slash), below.substring(slash),
                        path.endsWith(".cs") ? CSharpSourceTypes.declaredTypes(file.content()) : Set.of()));
            }
        }
        return files;
    }

    private static String spliced(PendingChange change) {
        String text = change.text();
        String eol = text.contains("\r\n") ? "\r\n" : "\n";
        String block = block(change.derived(), eol);
        Matcher start = MAP_LINE.matcher(text);
        String result;
        if (start.find()) {
            result = text.substring(0, start.start()) + block + text.substring(blockEnd(text, start.start()));
        } else {
            result = text + (text.isEmpty() || text.endsWith("\n") ? "" : eol) + block;
        }
        requireOnlyTheMapChanged(change, result);
        return result;
    }

    private static int blockEnd(String text, int start) {
        int end = lineEnd(text, start);
        int cursor = end;
        while (cursor < text.length()) {
            int next = lineEnd(text, cursor);
            String line = text.substring(cursor, next);
            if (!line.isBlank()) {
                if (!Character.isWhitespace(line.charAt(0))) {
                    break;
                }
                end = next;
            }
            cursor = next;
        }
        return end;
    }

    private static int lineEnd(String text, int from) {
        int newline = text.indexOf('\n', from);
        return newline < 0 ? text.length() : newline + 1;
    }

    private static String block(Map<String, String> derived, String eol) {
        StringBuilder block = new StringBuilder(MAP_KEY).append(':').append(eol);
        derived.forEach((suite, component) -> block.append("  ").append(scalar(suite)).append(": ")
                .append(scalar(component)).append(eol));
        return block.toString();
    }

    private static String scalar(String value) {
        if (PLAIN_ID.matcher(value).matches() && !YAML_WORDS.contains(value.toLowerCase(Locale.ROOT))) {
            return value;
        }
        return '"' + value.replace("\\", "\\\\").replace("\"", "\\\"") + '"';
    }

    // A map written in a shape the block scan does not follow must not damage the file: refuse instead of storing it.
    private static void requireOnlyTheMapChanged(PendingChange change, String result) {
        Object reread = parsed(result);
        boolean intact = false;
        if (reread instanceof Map<?, ?> after) {
            Map<Object, Object> others = new LinkedHashMap<>(after);
            Object written = others.remove(MAP_KEY);
            Map<Object, Object> before = new LinkedHashMap<>(change.document());
            before.remove(MAP_KEY);
            intact = others.equals(before) && change.derived().equals(textMap(written));
        }
        if (!intact) {
            throw new GradingSuiteMappingException(PracticalErrorCode.PRACTICAL_GRADING_SUITE_MAP_UNWRITABLE,
                    GRADING_PATH + " has a " + MAP_KEY + " entry in a shape that cannot be updated safely. Write it"
                            + " as a plain top-level block or remove it. Expected: " + describe(change.derived()));
        }
    }

    /**
     * A map that differs from the derived one, with what is needed to write it.
     * @param text the grading file as stored
     * @param document the grading file as parsed
     * @param derived the map the folders give
     */
    private record PendingChange(String text, Map<?, ?> document, Map<String, String> derived) {
    }

    /**
     * A file under a component folder.
     * @param component the id of the folder
     * @param relative its path below the folder, with a leading slash so a suffix always starts at a segment
     * @param dotNetClasses the qualified types it declares, for a C# source
     */
    private record ComponentFile(String component, String relative, Set<String> dotNetClasses) {

        boolean holds(String rawSelector) {
            String selector = rawSelector.trim().replace('\\', '/');
            String path = selector.startsWith("./") ? selector.substring(2) : selector;
            int nested = selector.indexOf('$');
            String topLevel = nested < 0 ? selector : selector.substring(0, nested);
            return relative.endsWith("/" + path) || relative.endsWith("/" + topLevel.replace('.', '/') + ".java")
                    || dotNetClasses.contains(selector);
        }
    }
}

