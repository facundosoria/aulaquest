package ar.edu.utn.frc.tup.p4.engine.rubric.inference;

import ar.edu.utn.frc.tup.p4.engine.SourceFile;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * Selects the frozen files an inference is shown, inside the budget of one provider call.
 *
 * <p>The submission reader allows everything a person may review; a model call has a much smaller and slower
 * budget. The per-stack rules of {@link GradingInputProperties} drop what says nothing about a criterion: dependency
 * lockfiles, restore and build output, vendored dependencies, minified bundles and binaries. Build output is only
 * dropped where a module root of its own stack says it is generated, so a source package called {@code build} or
 * {@code bin} is still graded. A file whose text is the frozen statement, which the prompt already carries, is not
 * sent twice. A file above the per-file bound keeps its head and an explicit marker. No file is dropped for lack of
 * room: a rendered prompt above the configured maximum is refused as a whole with
 * {@link GradingInputTooLargeException}. Nothing here invents, rewrites or reorders code: it only decides what the
 * evaluator sees.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public final class GradingInferenceSourcePolicy {

    /** Marker appended to a file that had to be shortened. */
    public static final String TRUNCATED_MARKER = "\n... [file truncated by the platform]";

    /** Prefix of a marker that matches by file extension. */
    private static final String EXTENSION_MARKER = "*";

    /** Largest content of one file, in characters. */
    private final int maxFileChars;
    /** Largest rendered prompt, in characters. */
    private final int maxPromptChars;
    /** Noise rules of every configured stack. */
    private final List<GradingInputProperties.StackRules> stacks;

    /**
     * Creates the policy from its explicit configuration.
     * @param properties budgets and per-stack noise rules
     */
    public GradingInferenceSourcePolicy(GradingInputProperties properties) {
        this.maxFileChars = properties.maxFileChars();
        this.maxPromptChars = properties.maxPromptChars();
        this.stacks = List.copyOf(properties.stacks().values());
    }

    /**
     * Selects and bounds the files of one frozen submission.
     * @param files files allowed by the submission reader
     * @param statement frozen statement the prompt already carries, or null
     * @return deterministic selection in path order, never empty
     * @throws IllegalStateException when the policy leaves nothing to evaluate
     */
    public List<SourceFile> select(List<SourceFile> files, String statement) {
        if (files == null || files.isEmpty()) {
            throw new IllegalStateException("The frozen submission has no gradable source files");
        }
        List<Set<String>> roots = stacks.stream().map(stack -> moduleRoots(stack, files)).toList();
        String duplicate = statement == null || statement.isBlank() ? null : collapse(statement);
        List<SourceFile> selected = new ArrayList<>();
        files.stream().filter(Objects::nonNull)
                .filter(file -> !excluded(file.getPath(), roots))
                .filter(file -> duplicate == null || file.getContent() == null
                        || !duplicate.equals(collapse(file.getContent())))
                .sorted(Comparator.comparing(SourceFile::getPath))
                .forEach(file -> selected.add(SourceFile.builder().path(file.getPath())
                        .content(bounded(file.getContent())).build()));
        if (selected.isEmpty()) {
            throw new IllegalStateException("The frozen submission has no gradable source files");
        }
        return List.copyOf(selected);
    }

    /**
     * Refuses a rendered prompt above the configured maximum, so it is never sent.
     * @param prompt rendered grading prompt
     * @throws GradingInputTooLargeException when it exceeds {@link GradingInputProperties#maxPromptChars()}
     */
    public void requireWithinBudget(GradingPromptRenderer.RenderedPrompt prompt) {
        int size = length(prompt.systemInstructions()) + length(prompt.inputJson()) + length(prompt.outputSchemaJson());
        if (size > maxPromptChars) {
            throw new GradingInputTooLargeException(size, maxPromptChars);
        }
    }

    private String bounded(String content) {
        String text = content == null ? "" : content;
        return text.length() > maxFileChars
                ? text.substring(0, maxFileChars - TRUNCATED_MARKER.length()) + TRUNCATED_MARKER : text;
    }

    /**
     * Tells whether a path is noise for the evaluator under any configured stack.
     * @param path repository-relative path
     * @param roots module roots of each stack, in the order of {@link #stacks}
     * @return true when the file is excluded
     */
    private boolean excluded(String path, List<Set<String>> roots) {
        if (path == null || path.isBlank()) {
            return true;
        }
        String[] segments = normalized(path).split("/");
        String name = segments[segments.length - 1];
        for (int index = 0; index < stacks.size(); index++) {
            var stack = stacks.get(index);
            if (stack.excludedFiles().contains(name) || stack.excludedSuffixes().stream().anyMatch(name::endsWith)
                    || insideExcludedDirectory(stack, roots.get(index), segments)) {
                return true;
            }
        }
        return false;
    }

    private static boolean insideExcludedDirectory(GradingInputProperties.StackRules stack, Set<String> roots,
            String... segments) {
        StringBuilder parent = new StringBuilder();
        for (int index = 0; index < segments.length - 1; index++) {
            String segment = segments[index];
            if (stack.excludedDirectories().contains(segment)
                    || stack.generatedDirectories().contains(segment) && roots.contains(parent.toString())) {
                return true;
            }
            if (!parent.isEmpty()) {
                parent.append('/');
            }
            parent.append(segment);
        }
        return false;
    }

    /**
     * Collects the directories that hold a marker of one stack. Once the stack is detected, the repository root
     * counts as one of its module roots too; an undetected stack has none, so its build-output names hide nothing.
     * @param stack rules of the stack
     * @param files every file of the frozen submission
     * @return module roots of the stack
     */
    private static Set<String> moduleRoots(GradingInputProperties.StackRules stack, List<SourceFile> files) {
        Set<String> roots = new HashSet<>();
        for (SourceFile file : files) {
            if (file == null || file.getPath() == null) {
                continue;
            }
            String lower = normalized(file.getPath());
            int slash = lower.lastIndexOf('/');
            String name = slash < 0 ? lower : lower.substring(slash + 1);
            if (stack.markers().stream().anyMatch(marker -> marks(marker, name))) {
                roots.add(slash < 0 ? "" : lower.substring(0, slash));
            }
        }
        if (!roots.isEmpty()) {
            roots.add("");
        }
        return roots;
    }

    private static boolean marks(String marker, String name) {
        return marker.startsWith(EXTENSION_MARKER) ? name.endsWith(marker.substring(1)) : name.equals(marker);
    }

    private static String normalized(String path) {
        return path.replace('\\', '/').toLowerCase(Locale.ROOT);
    }

    private static String collapse(String text) {
        return text.replaceAll("\\s+", " ").strip();
    }

    private static int length(String value) {
        return value == null ? 0 : value.length();
    }
}
