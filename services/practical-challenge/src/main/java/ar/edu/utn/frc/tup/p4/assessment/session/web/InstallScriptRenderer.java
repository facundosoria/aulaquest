package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.DesktopAppProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.DesktopRequirementsProperties;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Renders the public install script of the IDE image for Windows and Linux. Pure and deterministic.
 *
 * <p>The checks and the download live in a shared core ({@code install-core.ps1.tpl},
 * {@code install-core.sh.tpl}) that the install script and the launch scripts ({@link LaunchScriptRenderer})
 * both paste in through the {@code @@INSTALL_CORE@@} marker, so a launch on a computer without the IDE runs
 * exactly the installer.
 *
 * <p>The only values taken from configuration are the image reference and the requirements, all
 * validated when their properties were built; they are quoted again here. The language only selects
 * one of three bundles and can inject nothing: every message is a constant of the resources, so a
 * request can never reach the script that goes straight into a shell.
 */
@SuppressWarnings("PMD.CommentSize")
public final class InstallScriptRenderer {

    /** Prefix of a local image id, which another machine cannot download. */
    private static final String LOCAL_IMAGE_PREFIX = "sha256:";

    /** Prefix of every marker the templates use. */
    private static final String MARKER_PREFIX = "@@";

    /** Suffix of every marker the templates use. */
    private static final String MARKER_SUFFIX = "@@";

    /** Marker of the shared core inside a script template. */
    private static final String CORE_MARKER = "@@INSTALL_CORE@@";

    /** Prefix of the marker of a message. */
    private static final String MESSAGE_MARKER = "M_";

    /** What separates the parts of a message key inside its marker. */
    private static final String KEY_SEPARATOR = ".";

    /** What replaces the separator inside a marker. */
    private static final String MARKER_SEPARATOR = "_";

    /** The code the script prints when no image is published. */
    private static final String NOT_PUBLISHED_CODE = "APP-E13";

    /** The shell a script is written for. */
    public enum Shell {

        /** Windows PowerShell 5.1 and PowerShell 7 (served as {@code install.ps1}). */
        POWERSHELL("launch/install.ps1.tpl", "launch/install-core.ps1.tpl", "windows"),

        /** Bash (served as {@code install.sh}). */
        BASH("launch/install.sh.tpl", "launch/install-core.sh.tpl", "linux");

        /** Classpath resource with the template. */
        private final String templateResource;

        /** Classpath resource with the shared core of the installer. */
        private final String coreResource;

        /** Suffix of the bundle keys whose text depends on the system ({@code e03.fix.linux}). */
        private final String system;

        Shell(String resource, String core, String systemSuffix) {
            this.templateResource = resource;
            this.coreResource = core;
            this.system = systemSuffix;
        }

        /**
         * Gives the key of a message whose text depends on the system.
         * @param prefix the key without the system, such as {@code e13.fix}
         * @return the key of this shell's system, such as {@code e13.fix.linux}
         */
        public String systemKey(String prefix) {
            return prefix + KEY_SEPARATOR + system;
        }
    }

    private InstallScriptRenderer() {
    }

    /**
     * Renders the installer of the configured image, or the script that explains why there is none.
     * @param shell the shell the script is for
     * @param language language of the messages
     * @param desktopApp the desktop app settings, which hold the image
     * @param requirements the values the script checks
     * @return the script, with every marker replaced
     */
    public static String render(Shell shell, InstallLanguage language, DesktopAppProperties desktopApp,
            DesktopRequirementsProperties requirements) {
        Optional<String> imageRef = desktopApp.configuredImageRef();
        if (imageRef.isEmpty()) {
            return notPublished(shell, language);
        }
        return fill(shell, load(shell.templateResource), language, imageRef.get(), requirements);
    }

    /**
     * Fills a script template: pastes the shared core of the installer in place of {@code @@INSTALL_CORE@@}
     * and replaces the image, the requirements and every {@code @@M_<key>@@} message marker.
     * @param shell the shell the template is written for
     * @param template the template text, with LF line endings
     * @param language language of the messages
     * @param imageRef the configured image reference, validated by its properties
     * @param requirements the values the core checks
     * @return the script, with every marker of the installer replaced
     */
    static String fill(Shell shell, String template, InstallLanguage language, String imageRef,
            DesktopRequirementsProperties requirements) {
        String script = template.replace(CORE_MARKER, load(shell.coreResource));
        for (Map.Entry<String, String> marker : markers(shell, language, imageRef, requirements).entrySet()) {
            script = script.replace(MARKER_PREFIX + marker.getKey() + MARKER_SUFFIX, marker.getValue());
        }
        return script;
    }

    private static Map<String, String> markers(Shell shell, InstallLanguage language, String imageRef,
            DesktopRequirementsProperties requirements) {
        Map<String, String> markers = new HashMap<>();
        markers.put("IMAGE", quote(shell, imageRef.startsWith(LOCAL_IMAGE_PREFIX) ? "" : imageRef));
        markers.put("MIN_RAM_GB", String.valueOf(requirements.minRamGb()));
        markers.put("MIN_DISK_GB", String.valueOf(requirements.minDiskGb()));
        markers.put("MIN_CPU_CORES", String.valueOf(requirements.minCpuCores()));
        markers.put("REC_RAM_GB", String.valueOf(requirements.recommendedRamGb()));
        markers.put("REC_DISK_GB", String.valueOf(requirements.recommendedDiskGb()));
        markers.put("REC_CPU_CORES", String.valueOf(requirements.recommendedCpuCores()));
        markers.put("MIN_DOCKER_MAJOR", String.valueOf(requirements.dockerMajor()));
        markers.put("MIN_DOCKER_MINOR", String.valueOf(requirements.dockerMinor()));
        markers.put("MIN_WINDOWS_BUILD", String.valueOf(requirements.minWindowsBuild()));
        InstallMessages messages = InstallMessages.load(language);
        for (Map.Entry<String, String> message : messages.all().entrySet()) {
            markers.put(MESSAGE_MARKER + message.getKey().toUpperCase(Locale.ROOT)
                    .replace(KEY_SEPARATOR, MARKER_SEPARATOR),
                    quote(shell, withValues(message.getValue(), requirements)));
        }
        return markers;
    }

    private static String withValues(String text, DesktopRequirementsProperties requirements) {
        return text.replace("{min_ram}", String.valueOf(requirements.minRamGb()))
                .replace("{min_disk}", String.valueOf(requirements.minDiskGb()))
                .replace("{min_cpu}", String.valueOf(requirements.minCpuCores()))
                .replace("{rec_ram}", String.valueOf(requirements.recommendedRamGb()))
                .replace("{rec_disk}", String.valueOf(requirements.recommendedDiskGb()))
                .replace("{rec_cpu}", String.valueOf(requirements.recommendedCpuCores()))
                .replace("{min_docker}", requirements.minDockerVersion())
                .replace("{min_windows_build}", String.valueOf(requirements.minWindowsBuild()));
    }

    private static String notPublished(Shell shell, InstallLanguage language) {
        return errorScript(shell, language, NOT_PUBLISHED_CODE, "e13.title", shell.systemKey("e13.fix"));
    }

    /**
     * Renders a script that only prints one error in the format of the installer ({@code [X] APP-Exx  title}
     * and how to fix it) and stops. The PowerShell one never closes the student's window; the bash one exits
     * with status 1.
     * @param shell the shell the script is for
     * @param language language of the messages
     * @param code the {@code APP-Exx} code, a constant of the caller
     * @param titleKey bundle key of the title
     * @param fixKey bundle key of the steps that fix it
     * @return the script text
     */
    static String errorScript(Shell shell, InstallLanguage language, String code, String titleKey,
            String fixKey) {
        InstallMessages messages = InstallMessages.load(language);
        String title = "[X] " + code + "  " + messages.message(titleKey);
        String howto = messages.message("label.howto");
        String steps = messages.message(fixKey);
        if (shell == Shell.POWERSHELL) {
            return "& {\n"
                    + "    Write-Host " + psQuote(title) + " -ForegroundColor Red\n"
                    + writeHost("")
                    + writeHost(howto)
                    + writeHost(steps)
                    + "}\n";
        }
        return "#!/usr/bin/env bash\n"
                + "main() {\n"
                + errorLine(title)
                + errorLine("")
                + errorLine(howto)
                + errorLine(steps)
                + "    exit 1\n"
                + "}\n"
                + "main \"$@\"\n";
    }

    private static String writeHost(String text) {
        return "    Write-Host " + psQuote(text) + "\n";
    }

    private static String errorLine(String text) {
        return "    printf '%s\\n' " + shQuote(text) + " >&2\n";
    }

    /**
     * Puts a text inside the quotes of a shell.
     * @param shell the shell the text is quoted for
     * @param text the text
     * @return the quoted text
     */
    static String quote(Shell shell, String text) {
        return shell == Shell.POWERSHELL ? psQuote(text) : shQuote(text);
    }

    private static String psQuote(String value) {
        return "'" + value.replace("'", "''") + "'";
    }

    private static String shQuote(String value) {
        return "'" + value.replace("'", "'\\''") + "'";
    }

    @SuppressWarnings("PMD.UseProperClassLoader")
    private static String load(String resource) {
        try (InputStream in = InstallScriptRenderer.class.getClassLoader().getResourceAsStream(resource)) {
            if (in == null) {
                throw new IllegalStateException("missing classpath resource " + resource);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        } catch (IOException failure) {
            throw new IllegalStateException("cannot read " + resource, failure);
        }
    }
}
