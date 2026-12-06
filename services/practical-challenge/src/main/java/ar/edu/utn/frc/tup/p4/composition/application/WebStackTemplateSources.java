package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.composition.application.ComponentTemplateSources.FilesAtCommit;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentTemplateSources.TemplateSource;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * Maps a web stack id to the immutable template it is scaffolded from. A source exists only for a repository
 * pinned to a full 40-character commit SHA taken from {@code app.fullstack.stacks.<id>}; nothing is inferred
 * from the technology, the BACKEND role or another stack, and a branch or abbreviated pin is refused. Files the
 * student must never receive (hidden tests, platform metadata, the grading descriptor) are dropped on read.
 */
@SuppressWarnings("PMD.CommentSize")
public final class WebStackTemplateSources {

    /** Code of a source that is not configured. */
    public static final String NOT_CONFIGURED = "TEMPLATE_SOURCE_UNAVAILABLE";

    /** Code of a source that is not pinned to a full commit. */
    public static final String NOT_PINNED = "TEMPLATE_PIN_MISSING";

    /** A full lowercase Git commit id. */
    private static final Pattern FULL_SHA = Pattern.compile("[a-f0-9]{40}");

    /** Top folders that are never scaffolded: private tests, platform metadata and Git internals. */
    private static final Set<String> PRIVATE_TOP = Set.of("tests", ".tpi", ".git");

    /** Folder names that are private at any depth. */
    private static final Set<String> PRIVATE_ANYWHERE = Set.of(".tpi", ".git");

    /** Name of the grading descriptor, private at any depth. */
    private static final String GRADING_DESCRIPTOR = "grading.yml";

    /** Settings of a stack id; may answer {@code null}. */
    private final Function<String, WebStackSettings> settings;

    /** Reads the files of a repository at a commit. */
    private final FilesAtCommit files;

    /**
     * Creates the resolver.
     * @param settingsOf settings of a stack id, {@code null} when the stack is not configured
     * @param filesAtCommit reads the template files
     */
    public WebStackTemplateSources(Function<String, WebStackSettings> settingsOf, FilesAtCommit filesAtCommit) {
        this.settings = settingsOf;
        this.files = filesAtCommit;
    }

    /**
     * Finds the pinned template of a stack.
     * @param stackId stack id of the contract
     * @return a verified source, or an unavailable one with its code and reason
     */
    public TemplateSource resolve(String stackId) {
        WebStackSettings configured = stackId == null ? null : settings.apply(stackId);
        if (configured == null || isBlank(configured.templateRepository())) {
            return TemplateSource.unavailable(NOT_CONFIGURED, "No template repository is configured for the stack");
        }
        String sha = configured.templateCommitSha();
        if (sha == null || !FULL_SHA.matcher(sha).matches()) {
            return TemplateSource.unavailable(NOT_PINNED,
                    "The template is not pinned to a full 40-character commit SHA, so it is not immutable");
        }
        return TemplateSource.of(configured.templateRepository().trim(), sha, "");
    }

    /**
     * Reads the public files of a verified source.
     * @param source a source that {@link TemplateSource#verified()}
     * @param organizationId persisted organization the read is scoped to
     * @return the files the student may receive, paths relative to the repository
     * @throws IllegalArgumentException when the source is not verified
     */
    public List<WorkspaceFile> read(TemplateSource source, UUID organizationId) {
        if (source == null || !source.verified()) {
            throw new IllegalArgumentException("Only a verified template source can be read");
        }
        return files.read(source.repository(), source.commitSha(), organizationId).stream()
                .filter(file -> file.path() != null && isPublic(file.path())).toList();
    }

    /**
     * A file is public unless it is private by name, compared ignoring case: the top-level folders {@code tests},
     * {@code .tpi} and {@code .git}, any segment named {@code .tpi} or {@code .git} at any depth, and any file
     * named {@code grading.yml} at any depth. A nested {@code src/tests} folder is ordinary visible content.
     * @param path the repository path of a template file
     * @return whether the student may receive it
     */
    private static boolean isPublic(String path) {
        if (path.isEmpty() || path.startsWith("/") || path.contains("..") || path.contains("\\")) {
            return false;
        }
        String[] segments = path.toLowerCase(Locale.ROOT).split("/");
        if (PRIVATE_TOP.contains(segments[0])) {
            return false;
        }
        for (int index = 0; index < segments.length; index++) {
            boolean last = index == segments.length - 1;
            if (PRIVATE_ANYWHERE.contains(segments[index]) || last && GRADING_DESCRIPTOR.equals(segments[index])) {
                return false;
            }
        }
        return true;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
