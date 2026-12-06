package ar.edu.utn.frc.tup.p4.workspace.provisioning;

import ar.edu.utn.frc.tup.p4.workspace.validation.rules.parsing.DescriptorRejectedException;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.parsing.SafeYaml;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.Yaml;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Adds the suite of the seeded JavaScript regression test to {@code tests/grading.yml} and changes nothing else.
 *
 * <p>Only the top-level {@code suites} block is replaced: every byte before and after it (schema, profile, limits,
 * comments, {@code suite_to_component} and any other top-level key) is kept as it is. The suites already in the file
 * keep their selectors, {@code methods} filters included, and their points are scaled so the regression suite gets
 * {@value #SEEDED_POINTS} and the total stays 100; a suite that only selects hidden files the tests branch does not
 * have is dropped, because it would select nothing. Without suites, or with {@code suites: []}, the regression suite
 * gets the 100 points. The result is read back before it is returned: when anything but the suites changed, or the
 * file has a shape this cannot edit safely (an unreadable file, a suite without whole positive points, a flow-style
 * or indentless block), the file is left as it is and the reason is logged.
 */
// One cohesive edit of one file: reading, scaling, emitting and checking the suites block belong together.
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass", "PMD.AvoidInstantiatingObjectsInLoops"})
final class JavaScriptBugFixSuites {

    /** Logger of the seed decisions. */
    private static final Logger LOG = LoggerFactory.getLogger(JavaScriptBugFixSuites.class);

    /** Top-level key of the suites. */
    private static final String SUITES_KEY = "suites";

    /** Top-level key Practical appends at the end of the file, before which a missing suites block is inserted. */
    private static final String MAP_KEY = "suite_to_component";

    /** Points of a grading file. */
    private static final int TOTAL_POINTS = 100;

    /** Points of the seeded regression suite when other suites stay next to it. */
    static final int SEEDED_POINTS = 70;

    /** Id of the seeded regression suite. */
    static final String SEEDED_ID = "bug-fix";

    /** Prefix the Sandbox strips from a hidden test path before selecting it. */
    private static final String TESTS_PREFIX = "tests/";

    /** Line that opens a top-level key, at column zero. */
    private static final Pattern TOP_LEVEL_KEY = Pattern.compile("(?m)^([A-Za-z_][A-Za-z0-9_-]*)[ \t]*:");

    private JavaScriptBugFixSuites() {
    }

    /**
     * The grading file with the seeded regression suite.
     * @param grading the current grading file
     * @param selector the hidden test as the suite selects it, such as {@code hidden/bug-fix.spec.js}
     * @param testsPaths the paths of the tests branch, to drop suites that select nothing
     * @return the new file; empty when it already selects the test or cannot be edited safely
     */
    static Optional<String> withSeededSuite(String grading, String selector, Set<String> testsPaths) {
        if (grading == null) {
            LOG.warn("JavaScript bug-fix seed: the template has no tests/grading.yml, so the hidden test is not"
                    + " selected");
            return Optional.empty();
        }
        Optional<Map<?, ?>> parsed = document(grading);
        if (parsed.isEmpty()) {
            LOG.warn("JavaScript bug-fix seed: tests/grading.yml is not a readable mapping; it is left as it is");
            return Optional.empty();
        }
        Map<?, ?> before = parsed.get();
        Optional<List<Map<String, Object>>> read = suites(before.get(SUITES_KEY));
        if (read.isEmpty()) {
            LOG.warn("JavaScript bug-fix seed: the suites of tests/grading.yml are not a list of mappings; the file"
                    + " is left as it is");
            return Optional.empty();
        }
        List<Map<String, Object>> current = read.get();
        if (current.stream().anyMatch(suite -> selects(suite, selector))) {
            return Optional.empty();
        }
        List<Map<String, Object>> kept = current.stream().filter(suite -> selectsSomething(suite, testsPaths))
                .toList();
        Optional<List<Map<String, Object>>> scaled = rescaled(kept);
        if (scaled.isEmpty()) {
            LOG.warn("JavaScript bug-fix seed: the suites of tests/grading.yml do not have whole positive points that"
                    + " can share {}; the file is left as it is", TOTAL_POINTS - SEEDED_POINTS);
            return Optional.empty();
        }
        List<Map<String, Object>> next = new ArrayList<>(scaled.get());
        next.add(seededSuite(selector, scaled.get().isEmpty() ? TOTAL_POINTS : SEEDED_POINTS));
        String eol = grading.contains("\r\n") ? "\r\n" : "\n";
        String result = spliced(grading, block(next, eol), eol);
        if (!onlyTheSuitesChanged(before, result, next)) {
            LOG.warn("JavaScript bug-fix seed: the suites block of tests/grading.yml has a shape that cannot be"
                    + " replaced safely (write it as a plain top-level block); the file is left as it is");
            return Optional.empty();
        }
        return Optional.of(result);
    }

    private static Optional<Map<?, ?>> document(String text) {
        try {
            return SafeYaml.parse(text) instanceof Map<?, ?> map ? Optional.of(map) : Optional.empty();
        } catch (DescriptorRejectedException malformed) {
            return Optional.empty();
        }
    }

    // A missing or empty value is no suites; anything but a list of string-keyed mappings is a shape left alone.
    private static Optional<List<Map<String, Object>>> suites(Object value) {
        if (value == null) {
            return Optional.of(List.of());
        }
        if (!(value instanceof List<?> entries)) {
            return Optional.empty();
        }
        List<Map<String, Object>> suites = new ArrayList<>();
        for (Object entry : entries) {
            if (!(entry instanceof Map<?, ?> map)) {
                return Optional.empty();
            }
            Map<String, Object> suite = new LinkedHashMap<>();
            for (Map.Entry<?, ?> field : map.entrySet()) {
                if (!(field.getKey() instanceof String key)) {
                    return Optional.empty();
                }
                suite.put(key, field.getValue());
            }
            suites.add(suite);
        }
        return Optional.of(suites);
    }

    private static List<String> classes(Map<String, Object> suite) {
        if (suite.get("select") instanceof Map<?, ?> select && select.get("classes") instanceof List<?> classes) {
            return classes.stream().filter(Objects::nonNull).map(String::valueOf).toList();
        }
        return List.of();
    }

    private static boolean selects(Map<String, Object> suite, String selector) {
        return classes(suite).contains(selector);
    }

    // A suite whose every class is a hidden file the tests branch does not have selects nothing.
    private static boolean selectsSomething(Map<String, Object> suite, Set<String> testsPaths) {
        List<String> classes = classes(suite);
        return classes.isEmpty() || classes.stream().anyMatch(selector -> !selector.startsWith("hidden/")
                || testsPaths.contains(TESTS_PREFIX + selector));
    }

    // Scales whole positive points to the share left by the seeded suite; empty when that cannot be done exactly.
    private static Optional<List<Map<String, Object>>> rescaled(List<Map<String, Object>> suites) {
        if (suites.isEmpty()) {
            return Optional.of(List.of());
        }
        int share = TOTAL_POINTS - SEEDED_POINTS;
        List<Integer> points = new ArrayList<>();
        for (Map<String, Object> suite : suites) {
            if (!(suite.get("points") instanceof Integer value) || value <= 0) {
                return Optional.empty();
            }
            points.add(value);
        }
        int total = points.stream().mapToInt(Integer::intValue).sum();
        List<Integer> scaled = new ArrayList<>(points.stream().map(value -> value * share / total).toList());
        int largest = 0;
        for (int i = 1; i < points.size(); i++) {
            largest = points.get(i) > points.get(largest) ? i : largest;
        }
        scaled.set(largest, scaled.get(largest) + share - scaled.stream().mapToInt(Integer::intValue).sum());
        if (scaled.stream().anyMatch(value -> value <= 0)) {
            return Optional.empty();
        }
        List<Map<String, Object>> result = new ArrayList<>();
        for (int i = 0; i < suites.size(); i++) {
            Map<String, Object> suite = new LinkedHashMap<>(suites.get(i));
            suite.put("points", scaled.get(i));
            result.add(suite);
        }
        return Optional.of(result);
    }

    private static Map<String, Object> seededSuite(String selector, int points) {
        Map<String, Object> suite = new LinkedHashMap<>();
        suite.put("id", SEEDED_ID);
        suite.put("name", "Sum regression");
        suite.put("points", points);
        suite.put("select", Map.of("classes", List.of(selector)));
        suite.put("scoring", "all_or_nothing");
        return suite;
    }

    private static String block(List<Map<String, Object>> suites, String eol) {
        DumperOptions options = new DumperOptions();
        options.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
        options.setIndent(2);
        options.setIndicatorIndent(2);
        options.setIndentWithIndicator(true);
        options.setWidth(Integer.MAX_VALUE);
        String text = new Yaml(options).dump(Map.of(SUITES_KEY, suites));
        return text.replace("\n", eol);
    }

    /**
     * Replaces the top-level suites block, or inserts one before {@code suite_to_component} (or at the end) when the
     * file has none. A block of another shape is spliced as found; the re-read afterwards rejects the result.
     * @param grading the current grading file
     * @param block the new suites block, ending with a line break
     * @param eol the line break of the file
     * @return the new text
     */
    private static String spliced(String grading, String block, String eol) {
        Matcher keys = TOP_LEVEL_KEY.matcher(grading);
        int start = -1;
        int mapStart = -1;
        while (keys.find()) {
            if (SUITES_KEY.equals(keys.group(1)) && start < 0) {
                start = keys.start();
            } else if (MAP_KEY.equals(keys.group(1)) && mapStart < 0) {
                mapStart = keys.start();
            }
        }
        if (start < 0) {
            int at = mapStart < 0 ? grading.length() : mapStart;
            String before = grading.substring(0, at);
            String separator = before.isEmpty() || before.endsWith("\n") ? "" : eol;
            return before + separator + block + grading.substring(at);
        }
        return grading.substring(0, start) + block + grading.substring(blockEnd(grading, start));
    }

    // The block runs to the last indented line before the next line at column zero; blank lines inside are kept.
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

    private static boolean onlyTheSuitesChanged(Map<?, ?> before, String result, List<Map<String, Object>> next) {
        Optional<Map<?, ?>> parsed = document(result);
        if (parsed.isEmpty()) {
            return false;
        }
        Map<?, ?> after = parsed.get();
        Map<Object, Object> othersAfter = new LinkedHashMap<>(after);
        Object written = othersAfter.remove(SUITES_KEY);
        Map<Object, Object> othersBefore = new LinkedHashMap<>(before);
        othersBefore.remove(SUITES_KEY);
        return othersAfter.equals(othersBefore) && next.equals(written);
    }
}
