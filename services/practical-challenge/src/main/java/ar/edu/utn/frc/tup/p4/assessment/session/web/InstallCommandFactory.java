package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.DesktopAppProperties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * Builds the one-line commands a student pastes to install the IDE image. Like
 * {@link LaunchCommandFactory}, the host comes only from
 * {@code app.assessment.desktop.launch-script-base-url} and never from the request. Nothing is offered
 * while no base URL is configured or while the image is a local id: a local image cannot be downloaded
 * by another machine.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class InstallCommandFactory {

    /** Path of the installers under the public path. */
    private static final String INSTALL_PATH = "/assessment/launch/";

    /** Downloadable image marker: a registry reference pinned by digest. */
    private static final String DIGEST_MARKER = "@";

    /** The desktop app settings. */
    private final DesktopAppProperties desktopApp;

    /** Configured public prefix of the routes. */
    private final String publicPath;

    /**
     * Creates the factory.
     * @param desktopAppProperties the desktop app settings
     * @param publicApiPath configured public prefix of the routes
     */
    public InstallCommandFactory(DesktopAppProperties desktopAppProperties,
            @Value("${app.api.public-path}") String publicApiPath) {
        this.desktopApp = desktopAppProperties;
        this.publicPath = publicApiPath;
    }

    /**
     * Gives the Windows PowerShell one-liner.
     * @param language language the script must speak
     * @return {@code irm '<url>' | iex}, or empty when no base URL is configured or the image is not
     *         downloadable
     */
    public Optional<String> windowsCommand(InstallLanguage language) {
        return url("install.ps1", language).map(url -> "irm '" + url + "' | iex");
    }

    /**
     * Gives the Linux one-liner.
     * @param language language the script must speak
     * @return {@code curl -fsSL '<url>' | bash}, or empty when no base URL is configured or the image is
     *         not downloadable
     */
    public Optional<String> linuxCommand(InstallLanguage language) {
        return url("install.sh", language).map(url -> "curl -fsSL '" + url + "' | bash");
    }

    /**
     * Gives the Windows PowerShell one-liner that starts the app without a pairing code.
     * @param language language the script must speak
     * @return {@code irm '<url>' | iex}, or empty when no base URL is configured or the image is not
     *         downloadable
     */
    public Optional<String> openWindowsCommand(InstallLanguage language) {
        return url("open.ps1", language).map(url -> "irm '" + url + "' | iex");
    }

    /**
     * Gives the Linux one-liner that starts the app without a pairing code. The launcher is a bash script,
     * like the installer whose core it shares, so it is piped to {@code bash}.
     * @param language language the script must speak
     * @return {@code curl -fsSL '<url>' | bash}, or empty when no base URL is configured or the image is not
     *         downloadable
     */
    public Optional<String> openLinuxCommand(InstallLanguage language) {
        return url("open.sh", language).map(url -> "curl -fsSL '" + url + "' | bash");
    }

    private Optional<String> url(String script, InstallLanguage language) {
        if (!downloadable()) {
            return Optional.empty();
        }
        return desktopApp.configuredLaunchScriptBaseUrl()
                .map(base -> base + publicPath + INSTALL_PATH + script + "?lang=" + language.name());
    }

    private boolean downloadable() {
        return desktopApp.configuredImageRef().filter(image -> image.contains(DIGEST_MARKER)).isPresent();
    }
}
