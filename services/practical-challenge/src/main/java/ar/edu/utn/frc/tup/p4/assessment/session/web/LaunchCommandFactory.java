package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.DesktopAppProperties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Builds the one-line commands a student pastes to start the desktop app through the launch script
 * routes. The host comes ONLY from {@code app.assessment.desktop.launch-script-base-url}; it is never
 * derived from the request ({@code Host}, {@code X-Forwarded-Host}), so a forged header cannot make the
 * backend print a link to another site. Without that setting no command is offered.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class LaunchCommandFactory {

    /** Shape of a displayed pairing code; anything else is never put in a command. */
    private static final Pattern DISPLAYED_CODE = Pattern.compile("[A-HJ-NP-Z2-9]{4}-[A-HJ-NP-Z2-9]{4}");

    /** Path of the launch routes under the public path. */
    private static final String LAUNCH_PATH = "/assessment/launch/";

    /** The desktop app settings. */
    private final DesktopAppProperties desktopApp;

    /** Configured public prefix of the routes. */
    private final String publicPath;

    /**
     * Creates the factory.
     * @param desktopAppProperties the desktop app settings
     * @param publicApiPath configured public prefix of the routes
     */
    public LaunchCommandFactory(DesktopAppProperties desktopAppProperties,
            @Value("${app.api.public-path}") String publicApiPath) {
        this.desktopApp = desktopAppProperties;
        this.publicPath = publicApiPath;
    }

    /**
     * Gives the Windows PowerShell one-liner.
     * @param displayedCode the code as shown to the student, {@code XXXX-XXXX}
     * @param language language the script must speak
     * @return {@code irm '<url>' | iex}, or empty when no base URL is configured or the code is malformed
     */
    public Optional<String> windowsCommand(String displayedCode, InstallLanguage language) {
        return url("run.ps1", displayedCode, language).map(url -> "irm '" + url + "' | iex");
    }

    /**
     * Gives the Linux one-liner. The launcher is a bash script (it shares the installer's core).
     * @param displayedCode the code as shown to the student, {@code XXXX-XXXX}
     * @param language language the script must speak
     * @return {@code curl -fsSL '<url>' | bash}, or empty when no base URL is configured or the code is
     *         malformed
     */
    public Optional<String> unixCommand(String displayedCode, InstallLanguage language) {
        return url("run.sh", displayedCode, language).map(url -> "curl -fsSL '" + url + "' | bash");
    }

    private Optional<String> url(String script, String displayedCode, InstallLanguage language) {
        if (displayedCode == null || !DISPLAYED_CODE.matcher(displayedCode).matches()) {
            return Optional.empty();
        }
        return desktopApp.configuredLaunchScriptBaseUrl()
                .map(base -> base + publicPath + LAUNCH_PATH + script + "?code=" + displayedCode
                        + "&lang=" + language.name());
    }
}
