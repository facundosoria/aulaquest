package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.PairingCodeFormat;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.DesktopAppProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.DesktopRequirementsProperties;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Renders the launch scripts a student runs with a one-liner ({@code irm '...' | iex} on Windows,
 * {@code curl -fsSL '...' | bash} on Linux). Pure and deterministic: the same inputs always give the
 * same text. macOS is not served by these scripts: it has its own app ({@code install-vm.sh}).
 *
 * <p>Every script shows the AulaQuest banner and then checks whether this computer already has the exact
 * image (pinned by digest, so a new version of the course is another image). When it does not, it runs the
 * installer first: the shared core of {@link InstallScriptRenderer}, pasted in through
 * {@code @@INSTALL_CORE@@}, so its checks, download, progress bar and {@code APP-Exx} codes are exactly the
 * ones of {@code install.sh} / {@code install.ps1}. Then it starts the app with the same numbered steps,
 * {@code [OK]}, {@code [!]} and {@code [X]} lines.
 *
 * <p><b>Only two values are ever interpolated</b>: the pairing code and the image reference. Both are
 * validated again here, whatever the caller checked before, and a value that does not match renders an
 * error script instead. The reviewer launcher ({@link #renderReview}) interpolates no code at all: it asks the
 * teacher for the review code and ticket on the terminal, after the install, and forwards them from the
 * environment ({@code -e TPI_REVIEW_CODE}, {@code -e TPI_REVIEW_TICKET}), so they never travel in its URL.
 * The language only picks one of the three message bundles, and the requirements come
 * from validated configuration. The open launcher ({@link #renderOpen}) interpolates the image reference only:
 * it has no code variable and none of its messages mentions a code. Every other character of the output is a
 * constant of a template or a bundle, so a request cannot inject anything into a script that the student
 * pipes into a shell.
 *
 * <p>The scripts live in the classpath resources {@code launch/run.ps1.tpl} and {@code launch/run.sh.tpl},
 * with {@code @@NAME@@} markers that this class replaces (the argument list, the wait, the notes about the
 * code) and {@code @@M_<key>@@} message markers that {@link InstallScriptRenderer} replaces. They are loaded
 * once, when the class initialises; a missing resource stops the class with a clear message. The loader
 * normalises line endings to LF, and {@code .gitattributes} keeps the files LF, because a carriage return
 * breaks {@code bash}.
 *
 * <p>The {@code docker run} the scripts perform is a THIRD copy of the desktop contract (the other two
 * are {@code packages/core/src/run-command.ts} and the web page's command). The source of truth is the
 * desktop repository's {@code docs/run-command-contract.md}; {@code LaunchScriptRendererTest} pins the
 * golden argument vector so a drift is caught by a failing test.
 *
 * <p>The PowerShell script never uses {@code exit}: run through {@code iex} it would close the
 * student's interactive window before the message could be read.
 *
 * <p>The PowerShell script also puts the WSL VM on the course standard before it looks at Docker: it writes
 * {@code [wsl2] memory=<n>MB}, {@code swap=2GB} and {@code [experimental] autoMemoryReclaim=dropCache} into the
 * user's {@code .wslconfig}, where {@code <n>} is the ceiling of this computer: min(6 GiB, RAM - 2 GiB), never
 * below 2 GiB ({@code TPI_TEST_TOTAL_RAM_BYTES} replaces the RAM in tests). It keeps every other line, and it
 * keeps the student's own file byte for byte so it
 * can be put back when the app closes. A file that carries the marker line belongs to this script and is never
 * saved as the student's original. The write is atomic ({@code .wslconfig.tpi-tmp}), the state lives in
 * {@code .wslconfig.tpi-state} and the original in {@code .wslconfig.tpi-original}.
 * {@code TPI_SKIP_WSLCONFIG=1} skips the write, and then the launch only verifies what WSL has.
 *
 * <p>Before it uses the pairing code the script reads {@code docker info --format '{{.MemTotal}}'}. Between the
 * ceiling x 0.93 and the ceiling the standard is applied; a smaller VM of at least 2 GiB (the student's own
 * settings) is usable. Above the ceiling, below 2 GiB or unreadable, it explains why, names the running WSL
 * distributions and asks {@code [y/N]} before restarting WSL and Docker Desktop ({@code docker desktop stop},
 * {@code wsl --shutdown}, {@code docker desktop start}) and checking again. A declined, impossible or failed
 * restart is a warning ({@code APP-W06}) and the launch goes on; only a VM below 2 GiB ({@code APP-E19}) or a
 * daemon that does not come back ({@code APP-E04}) stops it, with the code unused.
 *
 * <p>After an install, every {@code TPI_RECLAIM_SECONDS} (default 60) from the hidden watcher while the app is
 * open, and once more when it closes, the script always gives the VM page cache back to Windows, with no threshold
 * ({@code wsl -d docker-desktop --exec sh -c ...}: {@code drop_caches} and {@code compact_memory}). A failing
 * {@code wsl} is ignored.
 */
@SuppressWarnings("PMD.CommentSize")
public final class LaunchScriptRenderer {

    /** Shell a script is written for. */
    public enum Shell {
        /** Windows PowerShell 5.1 and PowerShell 7 (served as {@code run.ps1} and {@code open.ps1}). */
        POWERSHELL,
        /** Bash on Linux (served as {@code run.sh} and {@code open.sh}). */
        POSIX
    }

    /** Fixed name of the app container (desktop contract). */
    public static final String CONTAINER_NAME = "tpi-desktop";

    /** Environment variable that carries a pairing code into the container app. */
    public static final String PAIRING_CODE_ENV = "TPI_PAIRING_CODE";

    /** Environment variable that carries a teacher review code into the container app. */
    public static final String REVIEW_CODE_ENV = "TPI_REVIEW_CODE";

    /** Ticket that travels with the review code; the script forwards it from the environment. */
    public static final String REVIEW_TICKET_ENV = "TPI_REVIEW_TICKET";

    /** Code of the error script of a pairing code that cannot be used. */
    public static final String INVALID_CODE = "APP-E20";

    /** Code of the error script when no app image is configured: the one of the installer. */
    public static final String IMAGE_NOT_CONFIGURED = "APP-E13";

    /** Shape of a displayed pairing code, the only code form that reaches a script. */
    private static final Pattern DISPLAYED_CODE = Pattern.compile("[A-HJ-NP-Z2-9]{4}-[A-HJ-NP-Z2-9]{4}");

    /**
     * Seconds a script waits after starting the app before it lets the terminal go. An app that stops inside
     * this window failed to start, and the script explains why; one that is still running is up.
     */
    public static final int LAUNCH_WAIT_SECONDS = 25;

    /** Milliseconds in a second, to give PowerShell the wait window in its unit. */
    private static final int MILLIS = 1000;

    /** Placeholder of the argument list in the templates. */
    private static final String ARGS = "@@ARGS@@";

    /** Placeholder of the prompt that asks the reviewer for the code; empty in the other launchers. */
    private static final String CODE_PROMPT = "@@CODE_PROMPT@@";

    /** Bash lines that ask the reviewer for the code and the ticket and export them to docker. */
    private static final String POSIX_REVIEW_PROMPT = "    printf '%s' 'Review code (XXXX-XXXX): ' >&2\n"
            + "    IFS= read -r " + REVIEW_CODE_ENV + " </dev/tty"
            + " || { say 'The review code could not be read.'; exit 1; }\n"
            + "    export " + REVIEW_CODE_ENV + "\n"
            + "    printf '%s' 'Review ticket: ' >&2\n"
            + "    IFS= read -r " + REVIEW_TICKET_ENV + " </dev/tty"
            + " || { say 'The review ticket could not be read.'; exit 1; }\n"
            + "    export " + REVIEW_TICKET_ENV + "\n";

    /** PowerShell lines that ask the reviewer for the code and the ticket and put them in the environment. */
    private static final String POWERSHELL_REVIEW_PROMPT = "    $env:" + REVIEW_CODE_ENV
            + " = (Read-Host 'Review code (XXXX-XXXX)').Trim()\n"
            + "    $env:" + REVIEW_TICKET_ENV + " = (Read-Host 'Review ticket').Trim()\n";

    /** Classpath location of the PowerShell template. */
    static final String POWERSHELL_RESOURCE = "launch/run.ps1.tpl";

    /** Classpath location of the bash template. */
    static final String POSIX_RESOURCE = "launch/run.sh.tpl";

    /** The PowerShell template, loaded once; a missing resource stops the class from initialising. */
    private static final String POWERSHELL_TEMPLATE = loadTemplate(POWERSHELL_RESOURCE);

    /** The bash template, loaded once; a missing resource stops the class from initialising. */
    private static final String POSIX_TEMPLATE = loadTemplate(POSIX_RESOURCE);

    /** Hardening flags of the app container, one group per line (desktop {@code app-container-hardening.ts}). */
    private static final List<List<String>> HARDENING = List.of(
            List.of("--cap-drop=ALL", "--cap-add=SETUID", "--cap-add=SETGID"),
            List.of("--security-opt=no-new-privileges"),
            List.of("--security-opt=seccomp=unconfined"),
            List.of("--read-only"),
            List.of("--tmpfs=/tmp:rw,nosuid,nodev,size=256m",
                    "--tmpfs=/home/tpi:rw,nosuid,nodev,noexec,size=64m,uid=1000,gid=1000,mode=0700"),
            List.of("--shm-size=64m"),
            List.of("--memory-reservation=512m", "--memory=2g", "--memory-swap=2g", "--pids-limit=1024"),
            List.of("--stop-timeout=20"));

    /** The docker socket mount, shared by every platform. */
    private static final List<String> DOCKER_SOCKET = List.of("-v", "/var/run/docker.sock:/var/run/docker.sock");

    /** The data volume mount; it must stay the same across sessions. */
    private static final List<String> DATA_VOLUME = List.of("-v", "tpi-desktop-data:/data");

    /** Prefix of the bundle keys of the notes of the reviewer launcher, which mention a review code. */
    private static final String REVIEW_NOTE = "review.";

    /** Bundle key of the note printed after an error that stops before the code is used. */
    private static final String NOTE_CODE_NOT_USED = "note.code_not_used";

    /** Bundle key of the note printed when the app stops after it was started, and once it is up. */
    private static final String NOTE_NEW_CODE = "note.new_code";

    /** Bundle key of the note printed before a download, which can outlast the code. */
    private static final String NOTE_CODE_EXPIRY = "note.code_expiry";

    private LaunchScriptRenderer() {
    }

    /**
     * Renders the script that launches the app, or an error script when an input is unusable.
     * @param shell the shell the script is for
     * @param rawCode the code as the student sent it; only a valid code is ever printed, in canonical form
     * @param imageRef the pinned image reference, or null when none is configured
     * @param language language of the messages
     * @param requirements the values the installer checks when the app is not installed yet
     * @return the script text, always ending with a line feed
     */
    public static String render(Shell shell, String rawCode, String imageRef, InstallLanguage language,
            DesktopRequirementsProperties requirements) {
        Optional<String> code = canonicalCode(rawCode);
        if (code.isEmpty()) {
            return invalidCode(shell, language);
        }
        if (!DesktopAppProperties.isPinnedImageRef(imageRef)) {
            return imageNotConfigured(shell, language);
        }
        return build(shell, code.get(), imageRef, language, requirements, PAIRING_CODE_ENV);
    }

    /**
     * Renders the script that starts the app in reviewer mode. It is the pairing script with the review code
     * variable, so the app takes its review path instead of a student session. The script asks for the code
     * and the ticket itself, once the app is installed, so they never travel in the URL.
     * @param shell the shell the script is for
     * @param imageRef the pinned image reference, or null when none is configured
     * @param language language of the messages
     * @param requirements the values the installer checks when the app is not installed yet
     * @return the script text, always ending with a line feed
     */
    public static String renderReview(Shell shell, String imageRef, InstallLanguage language,
            DesktopRequirementsProperties requirements) {
        if (!DesktopAppProperties.isPinnedImageRef(imageRef)) {
            return imageNotConfigured(shell, language);
        }
        return build(shell, "", imageRef, language, requirements, REVIEW_CODE_ENV);
    }

    /**
     * Renders the script that starts the app without a pairing code. The script is a function of the
     * configured image, the language and the requirements alone: nothing else a request carries can reach it,
     * and the {@code docker run} is the pairing one without the {@code TPI_PAIRING_CODE} variable.
     * @param shell the shell the script is for
     * @param imageRef the pinned image reference configured for the deployment, or null when none is configured
     * @param language language of the messages
     * @param requirements the values the installer checks when the app is not installed yet
     * @return the script text, always ending with a line feed
     */
    public static String renderOpen(Shell shell, String imageRef, InstallLanguage language,
            DesktopRequirementsProperties requirements) {
        if (!DesktopAppProperties.isPinnedImageRef(imageRef)) {
            return imageNotConfigured(shell, language);
        }
        return build(shell, null, imageRef, language, requirements, PAIRING_CODE_ENV);
    }

    /**
     * Renders the script for a code that cannot be used: {@code APP-E20} and how to get a new one.
     * @param shell the shell the script is for
     * @param language language of the messages
     * @return a script that prints the error and stops
     */
    public static String invalidCode(Shell shell, InstallLanguage language) {
        return InstallScriptRenderer.errorScript(installShell(shell), language, INVALID_CODE, "e20.title",
                "e20.fix");
    }

    /**
     * Renders the script for a deployment without a usable app image: {@code APP-E13}, as the installer says.
     * @param shell the shell the script is for
     * @param language language of the messages
     * @return a script that prints the error and stops
     */
    public static String imageNotConfigured(Shell shell, InstallLanguage language) {
        InstallScriptRenderer.Shell target = installShell(shell);
        return InstallScriptRenderer.errorScript(target, language, IMAGE_NOT_CONFIGURED, "e13.title",
                target.systemKey("e13.fix"));
    }

    /**
     * Gives the argument vector after {@code docker} that the Windows script runs. Public so a test can
     * compare it with the desktop contract.
     * @param code a canonical displayed code, or null for the open launcher (no code variable)
     * @param imageRef a pinned image reference
     * @return the argument vector, in order
     */
    static List<String> windowsRunArgs(String code, String imageRef) {
        return flatten(windowsGroups(code, imageRef, PAIRING_CODE_ENV));
    }

    /**
     * Gives the argument vector after {@code docker} that the Linux script runs.
     * @param code a canonical displayed code, or null for the open launcher (no code variable)
     * @param imageRef a pinned image reference
     * @return the argument vector, in order
     */
    static List<String> linuxRunArgs(String code, String imageRef) {
        return flatten(linuxGroups(code, imageRef, PAIRING_CODE_ENV));
    }

    private static InstallScriptRenderer.Shell installShell(Shell shell) {
        return shell == Shell.POWERSHELL ? InstallScriptRenderer.Shell.POWERSHELL : InstallScriptRenderer.Shell.BASH;
    }

    // The code is the canonical pairing code, an empty string for the reviewer launcher (the script asks for
    // it) or null for the open launcher (no code).
    private static String build(Shell shell, String code, String imageRef, InstallLanguage language,
            DesktopRequirementsProperties requirements, String codeVariable) {
        boolean powershell = shell == Shell.POWERSHELL;
        boolean review = code != null && code.isEmpty();
        InstallScriptRenderer.Shell target = installShell(shell);
        String script = powershell
                ? POWERSHELL_TEMPLATE
                        .replace(CODE_PROMPT, review ? POWERSHELL_REVIEW_PROMPT : "")
                        .replace(ARGS, quotedLines(windowsGroups(code, imageRef, codeVariable), true, "        "))
                        .replace("@@WAIT_MS@@", String.valueOf(LAUNCH_WAIT_SECONDS * MILLIS))
                : POSIX_TEMPLATE
                        .replace(CODE_PROMPT, review ? POSIX_REVIEW_PROMPT : "")
                        .replace(ARGS, quotedLines(linuxGroups(code, imageRef, codeVariable), false, "        "))
                        .replace("@@WAIT_SECONDS@@", String.valueOf(LAUNCH_WAIT_SECONDS));
        // The open launcher has no code: its notes are empty strings, so no text about a code reaches it.
        InstallMessages messages = InstallMessages.load(language);
        script = script
                .replace("@@NOTE_CODE_NOT_USED@@", note(target, messages, code, NOTE_CODE_NOT_USED))
                .replace("@@NOTE_NEW_CODE@@", note(target, messages, code, NOTE_NEW_CODE))
                .replace("@@NOTE_CODE_EXPIRY@@", note(target, messages, code, NOTE_CODE_EXPIRY));
        return InstallScriptRenderer.fill(target, script, language, imageRef, requirements);
    }

    private static String note(InstallScriptRenderer.Shell shell, InstallMessages messages, String code,
            String key) {
        if (code == null) {
            return InstallScriptRenderer.quote(shell, "");
        }
        // The reviewer launcher asks for its code after the install, so a download cannot outlast it.
        if (code.isEmpty()) {
            return InstallScriptRenderer.quote(shell,
                    NOTE_CODE_EXPIRY.equals(key) ? "" : messages.message(REVIEW_NOTE + key));
        }
        return InstallScriptRenderer.quote(shell, messages.message(key));
    }

    private static Optional<String> canonicalCode(String rawCode) {
        return PairingCodeFormat.normalize(rawCode)
                .map(PairingCodeFormat::display)
                .filter(displayed -> DISPLAYED_CODE.matcher(displayed).matches());
    }

    private static List<List<String>> windowsGroups(String code, String imageRef, String codeVariable) {
        List<List<String>> groups = new ArrayList<>();
        groups.add(List.of("run", "--rm", "--name", CONTAINER_NAME));
        groups.addAll(HARDENING);
        groups.add(List.of("-e", "DISPLAY=:0", "-e", "WAYLAND_DISPLAY=wayland-0",
                "-e", "XDG_RUNTIME_DIR=/mnt/wslg/runtime-dir"));
        groups.add(List.of("-v", "/run/desktop/mnt/host/wslg/.X11-unix:/tmp/.X11-unix",
                "-v", "/run/desktop/mnt/host/wslg:/mnt/wslg"));
        groups.add(DOCKER_SOCKET);
        groups.add(DATA_VOLUME);
        addCodeVariable(groups, code, codeVariable);
        addTicketVariable(groups, code);
        groups.add(List.of(imageRef));
        return groups;
    }

    private static List<List<String>> linuxGroups(String code, String imageRef, String codeVariable) {
        List<List<String>> groups = new ArrayList<>();
        groups.add(List.of("run", "--rm", "--name", CONTAINER_NAME));
        groups.addAll(HARDENING);
        groups.add(List.of("-e", "DISPLAY"));
        groups.add(List.of("-v", "/tmp/.X11-unix:/tmp/.X11-unix"));
        groups.add(List.of("--add-host=host.docker.internal:host-gateway"));
        groups.add(DOCKER_SOCKET);
        groups.add(DATA_VOLUME);
        addCodeVariable(groups, code, codeVariable);
        addTicketVariable(groups, code);
        groups.add(List.of(imageRef));
        return groups;
    }

    private static List<String> flatten(List<List<String>> groups) {
        return groups.stream().flatMap(List::stream).toList();
    }

    private static String quotedLines(List<List<String>> groups, boolean powershell, String indent) {
        String separator = powershell ? ", " : " ";
        List<String> lines = groups.stream()
                .map(group -> group.stream()
                        .map(token -> powershell ? psQuote(token) : shQuote(token))
                        .collect(Collectors.joining(separator)))
                .toList();
        return lines.stream()
                .map(line -> indent + line)
                .collect(Collectors.joining(powershell ? ",\n" : " \\\n"));
    }

    /**
     * Reads a template from the classpath as UTF-8 and normalises its line endings to LF, so a checkout
     * with CRLF can never put a carriage return into a script (a CR breaks {@code bash}).
     * @param resource classpath location of the template
     * @return the template text
     * @throws IllegalStateException when the resource is missing or unreadable, naming it
     */
    static String loadTemplate(String resource) {
        try (InputStream in = LaunchScriptRenderer.class.getResourceAsStream("/" + resource)) {
            if (in == null) {
                throw new IllegalStateException("Launch script template not found on the classpath: " + resource);
            }
            return normalizeLineEndings(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException failure) {
            throw new IllegalStateException("Launch script template could not be read: " + resource, failure);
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

    /**
     * Gives the template of a shell, before any substitution.
     * @param shell the shell
     * @return the template text
     */
    static String template(Shell shell) {
        return shell == Shell.POWERSHELL ? POWERSHELL_TEMPLATE : POSIX_TEMPLATE;
    }

    private static String psQuote(String value) {
        return "'" + value.replace("'", "''") + "'";
    }

    private static String shQuote(String value) {
        return "'" + value.replace("'", "'\\''") + "'";
    }

    /**
     * Adds the code variable. The open launcher passes a null code and gets no group; the reviewer launcher
     * passes an empty code and gets {@code -e VAR}, which forwards the value the script asked for, so the code
     * never travels in the URL of the launcher.
     * @param groups the groups of the {@code docker run}, extended in place
     * @param code the canonical code, empty for the reviewer launcher, or null for the open launcher
     * @param variable the environment variable that carries the code
     */
    private static void addCodeVariable(List<List<String>> groups, String code, String variable) {
        if (code != null) {
            groups.add(List.of("-e", code.isEmpty() ? variable : variable + "=" + code));
        }
    }

    // An empty code means the script asked for it, so it also asked for the ticket and forwards it.
    private static void addTicketVariable(List<List<String>> groups, String code) {
        if (code != null && code.isEmpty()) {
            groups.add(List.of("-e", REVIEW_TICKET_ENV));
        }
    }
}
