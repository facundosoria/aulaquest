package ar.edu.utn.frc.tup.p4.assessment.review.web;

import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.DesktopAppProperties;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Optional;
/**
 * Builds the one-line commands that start the desktop app in reviewer mode.
 *
 * <p>The host comes only from {@code app.assessment.desktop.launch-script-base-url}; it is never
 * derived from the request, so a forged header cannot make the backend print a link to another
 * site. Without that setting no command is offered.</p>
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class ReviewLaunchCommandFactory {

    /** Path of the review launch routes under the public path. */
    private static final String LAUNCH_PATH = "/review/launch/";

    /** The desktop app settings. */
    private final DesktopAppProperties desktopApp;

    /** Configured public prefix of the routes. */
    private final String publicPath;

    /**
     * Creates the factory.
     * @param desktopAppProperties the desktop app settings
     * @param publicApiPath configured public prefix of the routes
     */
    public ReviewLaunchCommandFactory(DesktopAppProperties desktopAppProperties,
            @Value("${app.api.public-path}") String publicApiPath) {
        this.desktopApp = desktopAppProperties;
        this.publicPath = publicApiPath;
    }

    /**
     * Gives the Windows PowerShell one-liner. The script asks for the code, so the URL never carries it.
     * @return {@code irm '<url>' | iex}, or empty when no base URL is configured
     */
    public Optional<String> windowsCommand() {
        return url("run.ps1").map(url -> "irm '" + url + "' | iex");
    }

    /**
     * Gives the Linux one-liner. The script asks for the code, so the URL never carries it.
     * @return {@code curl -fsSL '<url>' | bash}, or empty when no base URL is configured
     */
    public Optional<String> unixCommand() {
        return url("run.sh").map(url -> "curl -fsSL '" + url + "' | bash");
    }

    private Optional<String> url(String script) {
        return desktopApp.configuredLaunchScriptBaseUrl()
                .map(base -> base + publicPath + LAUNCH_PATH + script);
    }
}
