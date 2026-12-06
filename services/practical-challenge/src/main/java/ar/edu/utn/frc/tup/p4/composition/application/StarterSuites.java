package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.composition.application.ComponentStarterTests.Starter;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Component;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingDescriptor;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.parsing.DescriptorRejectedException;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.parsing.SafeYaml;

import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Appends to {@code tests/grading.yml} one suite per starter hidden test no
 * suite selects yet, so the component it belongs to scores. The file is
 * edited as text: every other byte, comment, layout and line ending stays,
 * each added line takes the ending of the line it follows, and the edit is
 * dropped, with a debug log that says why, when it is unsafe or does not
 * read back as exactly the added suites.
 *
 * <p>The suite selects the starter the way the Sandbox reads it: the class
 * name for JUnit and MSTest, the path below the component tests root for
 * Vitest, always in {@code select.classes}. Its points are
 * {@link #DEFAULT_POINTS}: suites weigh relative to each other, and the
 * professor sets the real weight later.
 */
@Slf4j
@SuppressWarnings({"PMD.CommentSize", "PMD.TooManyMethods", "PMD.GodClass"})
public final class StarterSuites {

    /** Points of a starter suite: the smallest weight the Sandbox accepts. */
    public static final int DEFAULT_POINTS = 1;

    /** Root key of the suite list. */
    private static final String SUITES = "suites";

    /** Root key of the ids a suite may never take again. */
    private static final String RETIRED = "retiredIds";

    /** A {@code suites} key line with no inline value. */
    private static final Pattern BLOCK_KEY = Pattern.compile("^suites\\s*:\\s*(#.*)?$");

    /** A {@code suites} key line with an empty flow list. */
    private static final Pattern EMPTY_KEY = Pattern.compile("^suites\\s*:\\s*\\[\\s*]\\s*(#.*)?$");

    /** Any top-level {@code suites} key line. */
    private static final Pattern ANY_KEY = Pattern.compile("^[\"']?suites[\"']?\\s*:.*$");

    /** A suite id the Sandbox accepts. */
    private static final Pattern SUITE_ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,63}");

    /** Folder of JUnit sources below a component tests root. */
    private static final String JAVA_SOURCES = "src/test/java/";

    /** Namespace of the C# hidden tests of a component. */
    private static final String CSHARP_NAMESPACE = "Exercise.Hidden.";

    /** Suffix of the id of a starter suite. */
    private static final String ID_SUFFIX = "-starter";

    /** Indentation of a suite item when the list has none to copy. */
    private static final String DEFAULT_INDENT = "  ";

    private StarterSuites() {
    }

    /**
     * Appends the starter suites a tests branch needs. A suite is added only
     * when the folder rule of {@link SuiteToComponentDerivation} maps it to
     * the component of its starter; a tree whose suites it cannot map (the
     * legacy layout) is left alone.
     * @param testsBranch the files of the tests branch, starters included
     * @param starters the starter tests of the save
     * @return the new grading file; empty when it must not change
     */
    public static Optional<String> forTree(List<WorkspaceFile> testsBranch, List<Starter> starters) {
        String grading = contentOf(testsBranch, SuiteToComponentDerivation.GRADING_PATH);
        Set<String> selected = SuiteToComponentDerivation.selectedComponents(testsBranch);
        Optional<String> edited = adding(grading, starters, selected);
        if (edited.isEmpty()) {
            return edited;
        }
        List<WorkspaceFile> after = new ArrayList<>();
        testsBranch.stream().filter(file -> !SuiteToComponentDerivation.GRADING_PATH.equals(file.path()))
                .forEach(after::add);
        after.add(new WorkspaceFile(SuiteToComponentDerivation.GRADING_PATH, edited.get()));
        try {
            Map<String, String> mapped = SuiteToComponentDerivation.mapping(after).orElse(Map.of());
            if (addedIds(grading, edited.get()).stream().allMatch(mapped::containsKey)) {
                return edited;
            }
            log.debug("Starter suite dropped: the hidden test folders map no component to it");
        } catch (GradingSuiteMappingException unmappable) {
            log.debug("Starter suite dropped: the suites cannot be mapped to components: {}",
                    unmappable.getMessage());
        }
        return Optional.empty();
    }

    /**
     * Appends one suite per starter of a selected component that no suite
     * selects yet.
     * @param gradingYaml the text of {@code tests/grading.yml}
     * @param starters the starter tests
     * @param selected the components the evaluation selects
     * @return the new text; empty when nothing is added or it is unsafe
     */
    public static Optional<String> adding(String gradingYaml, List<Starter> starters,
            Collection<String> selected) {
        Map<?, ?> before = root(gradingYaml);
        if (before == null || !(before.get(SUITES) == null || before.get(SUITES) instanceof List<?>)) {
            log.debug("Starter suite dropped: the grading file is missing, unreadable or its suites are no list");
            return Optional.empty();
        }
        List<Map<String, Object>> added = suitesFor(before, starters, selected);
        if (added.isEmpty()) {
            return Optional.empty();
        }
        Optional<String> edited = inserted(gradingYaml, added).filter(text -> readsBack(before, text, added));
        if (edited.isEmpty()) {
            log.debug("Starter suite dropped: its suites key is not a block list the text edit can extend"
                    + " (quoted key, flow list) or the edited file does not read back as the added suites");
        }
        return edited;
    }

    /**
     * The selector a suite uses for a starter, from its path and the
     * technology of its component.
     * @param starter the starter test
     * @return the class name or Vitest path; empty for an unknown shape
     */
    public static Optional<String> selector(Starter starter) {
        Component component = starter.component();
        String folder = EvaluationDocument.HIDDEN_ROOT + component.id() + "/";
        String path = starter.file().path() == null ? "" : starter.file().path().replace('\\', '/');
        if (!path.startsWith(folder)) {
            return Optional.empty();
        }
        String relative = path.substring(folder.length());
        String technology = Objects.requireNonNullElse(component.technologyId(), "");
        if ("java".equals(technology) && relative.startsWith(JAVA_SOURCES) && relative.endsWith(".java")) {
            String type = relative.substring(JAVA_SOURCES.length(), relative.length() - ".java".length());
            return Optional.of(type.replace('/', '.'));
        }
        if ("csharp".equals(technology) && relative.endsWith(".cs")) {
            String file = relative.substring(relative.lastIndexOf('/') + 1);
            return Optional.of(CSHARP_NAMESPACE + file.substring(0, file.length() - ".cs".length()));
        }
        boolean vitest = "javascript".equals(technology) && relative.endsWith(".test.js")
                || "typescript".equals(technology) && relative.endsWith(".test.ts");
        return vitest ? Optional.of(relative) : Optional.empty();
    }

    private static List<Map<String, Object>> suitesFor(Map<?, ?> root, List<Starter> starters,
            Collection<String> selected) {
        List<?> existing = root.get(SUITES) instanceof List<?> list ? list : List.of();
        Set<String> taken = new HashSet<>();
        Set<String> selectors = new HashSet<>();
        for (Object item : existing) {
            if (item instanceof Map<?, ?> suite) {
                Optional.ofNullable(suite.get("id")).ifPresent(id -> taken.add(lower(String.valueOf(id))));
                classesOf(suite).forEach(selectors::add);
            }
        }
        if (root.get(RETIRED) instanceof List<?> retired) {
            retired.stream().filter(Objects::nonNull).forEach(id -> taken.add(lower(String.valueOf(id))));
        }
        List<Map<String, Object>> added = new ArrayList<>();
        for (Starter starter : starters) {
            String component = starter.component().id();
            Optional<String> selector = selector(starter);
            if (!selected.contains(component) || selector.isEmpty()) {
                continue;
            }
            if (!selectors.add(selector.get())) {
                log.debug("Starter suite of {} skipped: a suite already selects {}", component, selector.get());
                continue;
            }
            Optional<String> id = freeId(component + ID_SUFFIX, taken);
            id.ifPresent(free -> added.add(suite(free, component, selector.get())));
        }
        return added;
    }

    private static Optional<String> freeId(String base, Set<String> taken) {
        String id = base;
        for (int next = 2; taken.contains(lower(id)); next++) {
            id = base + "-" + next;
        }
        if (!SUITE_ID.matcher(id).matches()) {
            return Optional.empty();
        }
        taken.add(lower(id));
        return Optional.of(id);
    }

    private static Map<String, Object> suite(String id, String component, String selector) {
        Map<String, Object> suite = new LinkedHashMap<>();
        suite.put("id", id);
        suite.put("name", component + " starter");
        suite.put("points", DEFAULT_POINTS);
        suite.put("visibility", "score");
        suite.put("scoring", "proportional");
        suite.put("select", Map.of("classes", List.of(selector)));
        return suite;
    }

    // Every line keeps its own ending; the added lines take the ending of the line they follow.
    private static Optional<String> inserted(String yaml, List<Map<String, Object>> added) {
        String newline = yaml.contains("\r\n") ? "\r\n" : "\n";
        List<String> lines = new ArrayList<>();
        List<String> endings = new ArrayList<>();
        split(yaml, lines, endings);
        int key = keyLine(lines, ANY_KEY);
        if (key < 0) {
            List<String> block = new ArrayList<>(List.of(SUITES + ":"));
            block.addAll(rendered(added, DEFAULT_INDENT));
            insert(lines, endings, block, newline, true);
            return Optional.of(joined(lines, endings));
        }
        if (EMPTY_KEY.matcher(lines.get(key)).matches()) {
            lines.set(key, SUITES + ":");
        } else if (!BLOCK_KEY.matcher(lines.get(key)).matches()) {
            return Optional.empty();
        }
        String indent = itemIndent(lines, key);
        int end = blockEnd(lines, key, indent.isEmpty());
        List<String> block = rendered(added, indent);
        if (end < lines.size()) {
            lines.addAll(end, block);
            endings.addAll(end, Collections.nCopies(block.size(), endings.get(end - 1)));
        } else {
            insert(lines, endings, block, newline, false);
        }
        return Optional.of(joined(lines, endings));
    }

    // The lines of a text and, apart, the ending of each: "\r\n", "\n", or "" for a last line without one.
    private static void split(String text, List<String> lines, List<String> endings) {
        int start = 0;
        while (start < text.length()) {
            int newline = text.indexOf('\n', start);
            if (newline < 0) {
                lines.add(text.substring(start));
                endings.add("");
                return;
            }
            int content = newline > start && text.charAt(newline - 1) == '\r' ? newline - 1 : newline;
            lines.add(text.substring(start, content));
            endings.add(text.substring(content, newline + 1));
            start = newline + 1;
        }
    }

    /*
     * Appends lines at the end of a text. They take the ending of the last line; after a last line without one,
     * that line gets the dominant ending and the text keeps ending without a newline, unless finalNewline asks
     * for one.
     */
    private static void insert(List<String> lines, List<String> endings, List<String> block, String newline,
            boolean finalNewline) {
        int last = lines.size() - 1;
        String ending = last < 0 || endings.get(last).isEmpty() ? newline : endings.get(last);
        String closing = ending;
        if (last >= 0 && endings.get(last).isEmpty()) {
            endings.set(last, newline);
            closing = finalNewline ? newline : "";
        }
        for (int index = 0; index < block.size(); index++) {
            lines.add(block.get(index));
            endings.add(index == block.size() - 1 ? closing : ending);
        }
    }

    private static String joined(List<String> lines, List<String> endings) {
        StringBuilder text = new StringBuilder();
        for (int index = 0; index < lines.size(); index++) {
            text.append(lines.get(index)).append(endings.get(index));
        }
        return text.toString();
    }

    private static int keyLine(List<String> lines, Pattern key) {
        for (int index = 0; index < lines.size(); index++) {
            if (key.matcher(lines.get(index)).matches()) {
                return index;
            }
        }
        return -1;
    }

    private static String itemIndent(List<String> lines, int key) {
        int first = key + 1;
        while (first < lines.size() && (lines.get(first).isBlank() || lines.get(first).stripLeading().startsWith("#"))) {
            first++;
        }
        if (first == lines.size()) {
            return DEFAULT_INDENT;
        }
        String line = lines.get(first);
        String stripped = line.stripLeading();
        return stripped.startsWith("-") ? line.substring(0, line.length() - stripped.length()) : DEFAULT_INDENT;
    }

    // The block ends after its last item line; trailing blank lines and comments stay outside it.
    private static int blockEnd(List<String> lines, int key, boolean itemsAtColumnZero) {
        int end = key + 1;
        for (int index = key + 1; index < lines.size(); index++) {
            String line = lines.get(index);
            boolean item = !line.isBlank() && (Character.isWhitespace(line.charAt(0))
                    || itemsAtColumnZero && line.charAt(0) == '-');
            if (item) {
                end = index + 1;
            } else if (!line.isBlank() && line.charAt(0) != '#') {
                break;
            }
        }
        return end;
    }

    private static List<String> rendered(List<Map<String, Object>> added, String indent) {
        List<String> lines = new ArrayList<>();
        for (Map<String, Object> suite : added) {
            String selector = ((List<?>) ((Map<?, ?>) suite.get("select")).get("classes")).get(0).toString();
            lines.add(indent + "- id: " + suite.get("id"));
            lines.add(indent + "  name: " + quoted(String.valueOf(suite.get("name"))));
            lines.add(indent + "  points: " + suite.get("points"));
            lines.add(indent + "  visibility: " + suite.get("visibility"));
            lines.add(indent + "  scoring: " + suite.get("scoring"));
            lines.add(indent + "  select:");
            lines.add(indent + "    classes: [" + quoted(selector) + "]");
        }
        return lines;
    }

    private static String quoted(String value) {
        return '"' + value.replace("\\", "\\\\").replace("\"", "\\\"") + '"';
    }

    /**
     * Tells whether an edited file reads back as the file before it with
     * exactly the added suites appended: every other key equal, the suite
     * list the old one plus the added ones, and a descriptor still readable.
     * @param before the parsed file before the edit
     * @param text the edited text
     * @param added the suites the edit appends
     * @return true when the edit changed nothing else
     */
    static boolean readsBack(Map<?, ?> before, String text, List<Map<String, Object>> added) {
        Map<?, ?> after = root(text);
        if (after == null) {
            return false;
        }
        Map<Object, Object> others = new LinkedHashMap<>(after);
        Object suites = others.remove(SUITES);
        Map<Object, Object> kept = new LinkedHashMap<>(before);
        Object previous = kept.remove(SUITES);
        List<Object> expected = new ArrayList<>(previous instanceof List<?> list ? list : List.of());
        expected.addAll(added);
        return others.equals(kept) && expected.equals(suites)
                && GradingDescriptor.read(text).descriptor().isPresent();
    }

    private static List<String> addedIds(String before, String after) {
        List<String> ids = new ArrayList<>(GradingDescriptor.read(after).descriptor().orElseThrow().suiteIds());
        ids.removeAll(GradingDescriptor.read(before).descriptor().map(GradingDescriptor::suiteIds)
                .orElse(List.of()));
        return ids;
    }

    private static List<String> classesOf(Map<?, ?> suite) {
        if (suite.get("select") instanceof Map<?, ?> select && select.get("classes") instanceof List<?> classes) {
            return classes.stream().filter(Objects::nonNull).map(String::valueOf).toList();
        }
        return List.of();
    }

    @SuppressWarnings("PMD.ReturnEmptyCollectionRatherThanNull") // null tells an unreadable file apart.
    private static Map<?, ?> root(String yaml) {
        if (yaml == null) {
            return null;
        }
        try {
            return SafeYaml.parse(yaml) instanceof Map<?, ?> map ? map : null;
        } catch (DescriptorRejectedException unreadable) {
            return null;
        }
    }

    private static String lower(String id) {
        return id.toLowerCase(Locale.ROOT);
    }

    private static String contentOf(List<WorkspaceFile> files, String path) {
        return files.stream().filter(file -> path.equals(file.path()) && file.content() != null)
                .map(WorkspaceFile::content).findFirst().orElse(null);
    }
}
