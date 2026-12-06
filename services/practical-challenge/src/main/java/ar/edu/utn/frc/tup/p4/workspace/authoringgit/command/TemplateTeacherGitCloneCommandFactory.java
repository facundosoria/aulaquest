package ar.edu.utn.frc.tup.p4.workspace.authoringgit.command;

import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.regex.Pattern;

/**
 * Renders the one-use teacher clone command from {@code launch/teacher-git-clone.ps1.tpl} as one
 * readable PowerShell line, and delegates the Bash variant to {@link BashTeacherGitCloneCommandRenderer}.
 *
 * <p>Only a fixed set of values is interpolated, and each one is validated first: the bootstrap must
 * be an opaque URL-safe token, both URLs must be HTTPS with no user info, query or fragment, the two
 * must share one origin and one private path prefix, and the clone URL must be the canonical
 * {@code .../challenges/{challengeId}/git-local/repository.git} route. Anything else fails closed with
 * an {@link IllegalArgumentException} that never repeats the secret.
 *
 * <p>The embedded script is the only place the one-use bootstrap travels. The reusable device
 * credential is created by the exchange at run time and goes straight to Git Credential Manager on
 * standard input, so it is never part of the command, a URL, a file, the output or the environment.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass", "PMD.AvoidDuplicateLiterals"})
@Component
public class TemplateTeacherGitCloneCommandFactory implements TeacherGitCloneCommandFactory {

    /** Classpath location of the PowerShell template. */
    static final String TEMPLATE_RESOURCE = "launch/teacher-git-clone.ps1.tpl";

    /** Shape of an opaque one-use bootstrap: URL-safe, high entropy, never punctuation. */
    private static final Pattern BOOTSTRAP_CODE = Pattern.compile("[A-Za-z0-9_-]{32,128}");

    /** Standard readable repository slug used as the local folder name. */
    private static final Pattern REPOSITORY_FOLDER =
            Pattern.compile("[a-z0-9](?:[a-z0-9-]{0,73}[a-z0-9])?");

    /** Canonical challenge repository path after the private path prefix. */
    private static final Pattern CHALLENGE_REPOSITORY = Pattern.compile(
            "/challenges/[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}"
                    + "/git-local/repository\\.git");

    /** Suffix of the bootstrap exchange route, shared with the controller. */
    private static final String EXCHANGE_SUFFIX = "/git-local/bootstrap/exchange";

    /** Scheme every URL of this flow must use. */
    private static final String HTTPS = "https";

    /** Port a URL uses when it does not declare one, because only HTTPS is accepted. */
    private static final int DEFAULT_HTTPS_PORT = 443;

    /** Port value the JDK returns when a URI does not declare one. */
    private static final int UNDECLARED_PORT = -1;

    /** Message: Git itself is missing. */
    private static final String NO_GIT = "Git not found. Install Git for Windows and retry.";

    /** Message: Git Credential Manager is missing. */
    private static final String NO_GCM = "GCM not found. Install Git for Windows with GCM, open a NEW "
            + "terminal and retry.";

    /** Message: the bootstrap could not be exchanged; the response body is never shown. */
    private static final String EXCHANGE_FAILED = "Exchange failed. The command may have expired or "
            + "been used. Generate a new one.";

    /** Message: Git Credential Manager did not store the credential. */
    private static final String STORE_FAILED = "GCM could not store the credential. Check GCM and retry.";

    /** Message: the clone failed. */
    private static final String CLONE_FAILED = "Clone failed. Check your connection and generate a new "
            + "command.";

    /** Message: the local folder already exists. */
    private static final String TARGET_EXISTS = "Challenge folder exists. Move or remove it and retry.";

    /** Message: the template was cloned but the safe repository settings could not be written. */
    private static final String CONFIG_FAILED = "Cloned, but the repository could not reuse the "
            + "credential. Future fetches may ask again.";

    /** Message: the template was cloned. */
    private static final String CLONED = "Challenge template cloned.";

    /** Public route of the downloadable PowerShell script, below the private path prefix. */
    static final String PUBLIC_PS_SCRIPT = "/public/teacher-git/clone.ps1";

    /** Public route of the downloadable Bash script, below the private path prefix. */
    static final String PUBLIC_BASH_SCRIPT = "/public/teacher-git/clone.sh";

    /** The template, loaded once; a missing resource stops the class from initialising. */
    private static final String TEMPLATE = loadTemplate(TEMPLATE_RESOURCE);

    /** The static template compacted before interpolation, so input values stay byte-for-byte. */
    private static final String COMPACT_TEMPLATE = compact(TEMPLATE);

    /** Clock the one-use window is checked against. */
    private final Clock clock;

    /**
     * Creates the factory.
     * @param sourceClock clock the one-use window is checked against
     */
    public TemplateTeacherGitCloneCommandFactory(Clock sourceClock) {
        this.clock = sourceClock;
    }

    /**
     * Builds the readable single-line PowerShell command, validating every input first.
     * @param input the bootstrap, the exchange endpoint, the clean clone URL and its expiry
     * @return a single-line, unencoded PowerShell command that never carries the reusable credential
     * @throws IllegalArgumentException when an input cannot be used safely
     */
    @Override
    public String build(TeacherGitCloneCommandInput input) {
        return render(input);
    }

    /**
     * Builds the Bash command, validating every input first, then delegating to the Bash renderer.
     * @param input the bootstrap, the exchange endpoint, the clean clone URL and its expiry
     * @return a single-line Bash command that never carries the reusable credential
     * @throws IllegalArgumentException when an input cannot be used safely
     */
    @Override
    public String buildBash(TeacherGitCloneCommandInput input) {
        validate(input);
        return BashTeacherGitCloneCommandRenderer.render(input);
    }

    /**
     * Builds the short PowerShell download command.
     * @param input the bootstrap, the exchange endpoint, the clean clone URL and its expiry
     * @param scriptUrl the exact public clone script URL, without a query
     * @return {@code irm 'SCRIPT_URL?bootstrap_code=BOOTSTRAP_CODE' | iex}
     * @throws IllegalArgumentException when an input or the script URL cannot be used safely
     */
    @Override
    public String buildShort(TeacherGitCloneCommandInput input, String scriptUrl) {
        validate(input);
        String url = withBootstrap(validateScriptUrl(input, scriptUrl, PUBLIC_PS_SCRIPT), input);
        return "irm " + psQuote(url) + " | iex";
    }

    /**
     * Builds the short Bash download command.
     * @param input the bootstrap, the exchange endpoint, the clean clone URL and its expiry
     * @param scriptUrl the exact public clone script URL, without a query
     * @return {@code curl -fsS 'SCRIPT_URL?bootstrap_code=BOOTSTRAP_CODE' | bash}
     * @throws IllegalArgumentException when an input or the script URL cannot be used safely
     */
    @Override
    public String buildShortBash(TeacherGitCloneCommandInput input, String scriptUrl) {
        validate(input);
        String url = withBootstrap(validateScriptUrl(input, scriptUrl, PUBLIC_BASH_SCRIPT), input);
        return "curl -fsS " + shQuote(url) + " | bash";
    }

    /**
     * Builds the self-contained Bash script served by the public download route.
     * @param input the bootstrap, the exchange endpoint, the clean clone URL and its expiry
     * @return the downloadable Bash script
     * @throws IllegalArgumentException when an input cannot be used safely
     */
    @Override
    public String buildBashScript(TeacherGitCloneCommandInput input) {
        validate(input);
        return BashTeacherGitCloneCommandRenderer.renderScript(input);
    }

    private static String withBootstrap(String scriptUrl, TeacherGitCloneCommandInput input) {
        return scriptUrl + "?bootstrap_code=" + input.bootstrapCode();
    }

    private static String shQuote(String value) {
        return "'" + value.replace("'", "'\\''") + "'";
    }

    private static String validateScriptUrl(TeacherGitCloneCommandInput input, String scriptUrl,
            String expectedSuffix) {
        URI script = httpsUri(scriptUrl, "script");
        URI exchange = httpsUri(input.exchangeUrl(), "exchange");
        if (!sameOrigin(exchange, script)) {
            throw new IllegalArgumentException("The script URL must share the exchange origin");
        }
        String exchangePath = exchange.getPath();
        String prefix = exchangePath.substring(0, exchangePath.length() - EXCHANGE_SUFFIX.length());
        String scriptPath = script.getPath();
        if (!scriptPath.equals(prefix + expectedSuffix)) {
            throw new IllegalArgumentException("The script URL is not the canonical public script route");
        }
        return scriptUrl;
    }

    /**
     * Renders and compacts the PowerShell script, validating every input first.
     * @param input the bootstrap, the exchange endpoint, the clean clone URL and its expiry
     * @return the PowerShell script as one readable line with semicolon statement boundaries
     * @throws IllegalArgumentException when an input cannot be used safely
     */
    String render(TeacherGitCloneCommandInput input) {
        validate(input);
        return COMPACT_TEMPLATE
                .replace("@@EXCHANGE_URL@@", psQuote(input.exchangeUrl()))
                .replace("@@CLONE_URL@@", psQuote(input.cloneUrl()))
                .replace("@@BOOTSTRAP@@", psQuote(input.bootstrapCode()))
                .replace("@@FOLDER@@", psQuote(input.repositorySlug()))
                .replace("@@NO_GIT@@", psQuote(NO_GIT))
                .replace("@@NO_GCM@@", psQuote(NO_GCM))
                .replace("@@EXCHANGE_FAILED@@", psQuote(EXCHANGE_FAILED))
                .replace("@@STORE_FAILED@@", psQuote(STORE_FAILED))
                .replace("@@CLONE_FAILED@@", psQuote(CLONE_FAILED))
                .replace("@@TARGET_EXISTS@@", psQuote(TARGET_EXISTS))
                .replace("@@CONFIG_FAILED@@", psQuote(CONFIG_FAILED))
                .replace("@@CLONED@@", psQuote(CLONED));
    }

    /**
     * Joins the static template into one line, dropping comments and blank lines. Lines that open a
     * block keep a space, every other line gets a semicolon boundary; no regex touches interpolated
     * values. This keeps {@code catch}/{@code finally}/{@code else} attached to their closing brace.
     *
     * @param script the multi-line static template
     * @return the same template as one line
     */
    static String compact(String script) {
        StringBuilder compact = new StringBuilder();
        String previous = null;
        for (String raw : normalizeLineEndings(script).split("\n")) {
            String line = raw.trim();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            if (previous != null) {
                compact.append(previous.endsWith("{") ? " " : "; ");
            }
            compact.append(line);
            previous = line;
        }
        return compact.toString();
    }

    private void validate(TeacherGitCloneCommandInput input) {
        if (input == null) {
            throw new IllegalArgumentException("The teacher Git clone input is required");
        }
        if (input.bootstrapCode() == null || !BOOTSTRAP_CODE.matcher(input.bootstrapCode()).matches()) {
            throw new IllegalArgumentException("The bootstrap code is not usable");
        }
        if (input.repositorySlug() == null || !REPOSITORY_FOLDER.matcher(input.repositorySlug()).matches()) {
            throw new IllegalArgumentException("The repository folder is not usable");
        }
        if (input.expiresAt() == null) {
            throw new IllegalArgumentException("The one-use window has no expiry");
        }
        if (!input.expiresAt().isAfter(Instant.now(clock))) {
            throw new IllegalArgumentException("The one-use window has expired");
        }
        URI exchange = httpsUri(input.exchangeUrl(), "exchange");
        URI clone = httpsUri(input.cloneUrl(), "clone");
        if (!sameOrigin(exchange, clone)) {
            throw new IllegalArgumentException("The exchange and clone URLs must share one origin");
        }
        String exchangePath = exchange.getPath();
        if (exchangePath == null || !exchangePath.endsWith(EXCHANGE_SUFFIX)) {
            throw new IllegalArgumentException("The exchange URL is not the bootstrap exchange route");
        }
        String prefix = exchangePath.substring(0, exchangePath.length() - EXCHANGE_SUFFIX.length());
        String clonePath = clone.getPath();
        if (prefix.isEmpty() || clonePath == null || !clonePath.startsWith(prefix)
                || !CHALLENGE_REPOSITORY.matcher(clonePath.substring(prefix.length())).matches()) {
            throw new IllegalArgumentException("The clone URL is not the challenge repository route");
        }
    }

    private static URI httpsUri(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("The " + name + " URL is required");
        }
        URI uri;
        try {
            uri = new URI(value);
        } catch (URISyntaxException broken) {
            throw new IllegalArgumentException("The " + name + " URL is not a valid URL", broken);
        }
        if (!HTTPS.equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getHost().isBlank()) {
            throw new IllegalArgumentException("The " + name + " URL must be an absolute HTTPS URL");
        }
        if (uri.getUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null) {
            throw new IllegalArgumentException("The " + name + " URL must not carry user info, a query "
                    + "or a fragment");
        }
        String rawPath = uri.getRawPath();
        if (rawPath == null || rawPath.isBlank() || rawPath.contains("%") || rawPath.contains("\\")
                || rawPath.contains("..") || rawPath.contains("'")) {
            throw new IllegalArgumentException("The " + name + " URL path is not safe");
        }
        return uri;
    }

    private static boolean sameOrigin(URI left, URI right) {
        return left.getHost().equalsIgnoreCase(right.getHost()) && port(left) == port(right);
    }

    private static int port(URI uri) {
        return uri.getPort() == UNDECLARED_PORT ? DEFAULT_HTTPS_PORT : uri.getPort();
    }

    private static String psQuote(String value) {
        return "'" + value.replace("'", "''") + "'";
    }

    /**
     * Reads a template from the classpath as UTF-8 and normalises its line endings to LF.
     * @param resource classpath location of the template
     * @return the template text
     * @throws IllegalStateException when the resource is missing or unreadable, naming it
     */
    static String loadTemplate(String resource) {
        try (InputStream in = TemplateTeacherGitCloneCommandFactory.class.getResourceAsStream(
                "/" + resource)) {
            if (in == null) {
                throw new IllegalStateException("Teacher Git clone script template not found on the "
                        + "classpath: " + resource);
            }
            return normalizeLineEndings(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException failure) {
            throw new IllegalStateException("Teacher Git clone script template could not be read: "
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
