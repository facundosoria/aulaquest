package ar.edu.utn.frc.tup.p4.engine.rubric.inference;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * What one grading inference may be shown and how large its prompt may be.
 *
 * <p>Every value is explicit configuration ({@code app.engine.grading.input} in {@code application.yml}); a missing
 * bound fails the start instead of falling back to an implicit one. The noise rules are grouped per stack so a new
 * runtime only adds its own section: lockfiles, generated output, vendored dependencies and binaries say nothing
 * about a criterion and are never sent to the model.
 *
 * @param maxFileChars largest content of one file shown to the model; a longer file keeps its head and an explicit
 *        truncation marker
 * @param maxPromptChars largest rendered prompt (system text, input JSON and output schema, in characters); a larger
 *        one is never sent and the item goes to teacher review with {@code REQUEST_TOO_LARGE}
 * @param stacks noise rules per stack, keyed by a stack name such as {@code dotnet} or {@code node}
 */
@ConfigurationProperties(prefix = "app.engine.grading.input")
@SuppressWarnings("PMD.CommentSize")
public record GradingInputProperties(Integer maxFileChars, Integer maxPromptChars, Map<String, StackRules> stacks) {

    /** Rejects a missing or incoherent budget at startup. */
    public GradingInputProperties {
        if (maxFileChars == null || maxFileChars <= GradingInferenceSourcePolicy.TRUNCATED_MARKER.length()) {
            throw new IllegalArgumentException(
                    "app.engine.grading.input.max-file-chars is required and must exceed the truncation marker");
        }
        if (maxPromptChars == null || maxPromptChars <= maxFileChars) {
            throw new IllegalArgumentException(
                    "app.engine.grading.input.max-prompt-chars is required and must exceed max-file-chars");
        }
        if (stacks == null || stacks.isEmpty()) {
            throw new IllegalArgumentException("app.engine.grading.input.stacks must declare the noise rules");
        }
        stacks = java.util.Collections.unmodifiableMap(new LinkedHashMap<>(stacks));
    }

    /**
     * Noise rules of one stack. Names are compared case-insensitively.
     *
     * @param markers file names that mark a project or module root of the stack; {@code *.ext} matches by extension
     * @param excludedFiles file names never shown, wherever they are (lockfiles, restore output)
     * @param excludedSuffixes file name endings never shown (binaries, minified bundles, source maps)
     * @param excludedDirectories directory names never shown, at any depth (dependency caches, virtual envs)
     * @param generatedDirectories build-output directory names, hidden only directly under a module root of this
     *        stack (a directory holding one of its markers, or the repository root once the stack is detected), so a
     *        source package that happens to be called {@code build} or {@code bin} is still graded
     */
    public record StackRules(List<String> markers, List<String> excludedFiles, List<String> excludedSuffixes,
            List<String> excludedDirectories, List<String> generatedDirectories) {

        /** An omitted list means the stack has no rule of that kind. */
        public StackRules {
            markers = lower(markers);
            excludedFiles = lower(excludedFiles);
            excludedSuffixes = lower(excludedSuffixes);
            excludedDirectories = lower(excludedDirectories);
            generatedDirectories = lower(generatedDirectories);
        }

        private static List<String> lower(List<String> values) {
            return values == null ? List.of() : values.stream().map(String::strip).filter(value -> !value.isEmpty())
                    .map(value -> value.toLowerCase(Locale.ROOT)).toList();
        }
    }
}
