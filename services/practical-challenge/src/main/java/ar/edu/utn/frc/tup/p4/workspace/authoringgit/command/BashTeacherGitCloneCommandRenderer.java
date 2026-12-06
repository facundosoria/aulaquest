package ar.edu.utn.frc.tup.p4.workspace.authoringgit.command;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Renders validated clone input as one visible Bash line with quoted arguments.
 * The reusable credential is exchanged at runtime and passed to GCM on stdin.
 */
final class BashTeacherGitCloneCommandRenderer {

    /** Classpath location of the Bash template. */
    static final String TEMPLATE_RESOURCE = "launch/teacher-git-clone.sh.tpl";

    /** Canonical challenge repository path after the private path prefix. */
    private static final Pattern CHALLENGE_REPOSITORY = Pattern.compile(
            "/challenges/([0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12})"
                    + "/git-local/repository\\.git");

    /** Name passed to {@code bash -c} as the shell name, not as a secret. */
    private static final String SHELL_NAME = "tpi-teacher-git";

    /** The template, loaded once and stripped of any trailing newline. */
    private static final String TEMPLATE = loadTemplate(TEMPLATE_RESOURCE).strip();

    private BashTeacherGitCloneCommandRenderer() {
    }

    /**
     * Renders the validated input as one readable Bash command line.
     * @param input the validated bootstrap and clone parameters
     * @return a one-line Bash command that never carries the reusable credential
     */
    static String render(TeacherGitCloneCommandInput input) {
        Repository repository = repository(input);
        if (TEMPLATE.contains("'")) {
            throw new IllegalStateException("The Bash template must not contain a single quote");
        }
        return "bash -c '" + TEMPLATE + "' " + SHELL_NAME + " "
                + shQuote(input.exchangeUrl()) + " "
                + shQuote(input.cloneUrl()) + " "
                + shQuote(repository.host()) + " "
                + shQuote(repository.path()) + " "
                + shQuote(input.bootstrapCode()) + " "
                + shQuote(repository.challengeId()) + " "
                + shQuote(input.repositorySlug());
    }

    /**
     * Renders this template as a self-contained {@code curl | bash} script.
     * Sets the arguments, then disables tracing before the bootstrap literal.
     * @param input the validated bootstrap and clone parameters
     * @return the downloadable Bash script
     */
    static String renderScript(TeacherGitCloneCommandInput input) {
        Repository repository = repository(input);
        return "set +x; set -- " + shQuote(input.exchangeUrl())
                + " " + shQuote(input.cloneUrl())
                + " " + shQuote(repository.host())
                + " " + shQuote(repository.path())
                + " " + shQuote(input.bootstrapCode())
                + " " + shQuote(repository.challengeId())
                + " " + shQuote(input.repositorySlug())
                + "\n" + TEMPLATE + "\n";
    }

    private static Repository repository(TeacherGitCloneCommandInput input) {
        URI clone = URI.create(input.cloneUrl());
        String clonePath = clone.getRawPath();
        Matcher repository = CHALLENGE_REPOSITORY.matcher(clonePath);
        if (!repository.find()) {
            throw new IllegalArgumentException("The clone URL is not the challenge repository route");
        }
        return new Repository(repository.group(1), clone.getRawAuthority(), clonePath.substring(1));
    }

    private record Repository(String challengeId, String host, String path) {
    }

    private static String shQuote(String value) {
        return "'" + value.replace("'", "'\\''") + "'";
    }

    /**
     * Reads a UTF-8 classpath template with LF line endings.
     * @param resource classpath location of the template
     * @return the template text
     * @throws IllegalStateException when the resource is missing or unreadable
     */
    static String loadTemplate(String resource) {
        try (InputStream in = BashTeacherGitCloneCommandRenderer.class.getResourceAsStream(
                "/" + resource)) {
            if (in == null) {
                throw new IllegalStateException("Bash teacher Git clone script template not found on "
                        + "the classpath: " + resource);
            }
            return normalizeLineEndings(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException failure) {
            throw new IllegalStateException("Bash teacher Git clone script template could not be read: "
                    + resource, failure);
        }
    }

    /**
     * Turns CRLF and lone CR into LF.
     * @param text the text to normalise
     * @return the text with LF line endings only
     */
    static String normalizeLineEndings(String text) {
        return text.replace("\r\n", "\n").replace('\r', '\n');
    }
}
