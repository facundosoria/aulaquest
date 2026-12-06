package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.DesktopAppProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.VmReleaseProperties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * Builds the one-line command a student pastes to install the macOS microVM app. Like
 * {@link LaunchCommandFactory}, the host comes only from {@code app.assessment.desktop.launch-script-base-url}
 * and never from the request, and nothing is offered while the app is not published.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class VmInstallCommandFactory {

    /** Path of the installer under the public path. */
    private static final String INSTALL_PATH = "/assessment/launch/install-vm.sh";

    /** Path of the installer of one kind of Mac, before the chip name. */
    private static final String CHIP_INSTALL_PATH = "/assessment/launch/install-vm-";

    /** The desktop app settings. */
    private final DesktopAppProperties desktopApp;

    /** Where the macOS app is published. */
    private final VmReleaseProperties release;

    /** Configured public prefix of the routes. */
    private final String publicPath;

    /**
     * Creates the factory.
     * @param desktopAppProperties the desktop app settings
     * @param vmRelease where the macOS app is published
     * @param publicApiPath configured public prefix of the routes
     */
    public VmInstallCommandFactory(DesktopAppProperties desktopAppProperties, VmReleaseProperties vmRelease,
            @Value("${app.api.public-path}") String publicApiPath) {
        this.desktopApp = desktopAppProperties;
        this.release = vmRelease;
        this.publicPath = publicApiPath;
    }

    /**
     * Gives the macOS installer one-liner.
     * @return {@code curl -fsSL '<url>' | sh}, or empty when no base URL is configured or the app is not
     *         published yet
     */
    public Optional<String> installCommand() {
        return installCommand(InstallLanguage.EN);
    }

    /**
     * Gives the macOS installer one-liner, whose installer speaks the given language.
     * @param language the language of the installer
     * @return {@code curl -fsSL '<url>?lang=<language>' | sh}, or empty when no base URL is configured or the
     *         app is not published yet
     */
    public Optional<String> installCommand(InstallLanguage language) {
        if (!release.isPublished() && release.intelDownloadUrl().isEmpty()) {
            return Optional.empty();
        }
        return command(INSTALL_PATH, language);
    }

    /**
     * Gives the installer one-liner of one kind of Mac.
     * @param chip the kind of Mac
     * @return the command, or empty when no base URL is configured or the app is not published for that chip
     */
    public Optional<String> installCommand(MacChip chip) {
        return installCommand(chip, InstallLanguage.EN);
    }

    /**
     * Gives the installer one-liner of one kind of Mac, whose installer speaks the given language.
     * @param chip the kind of Mac
     * @param language the language of the installer
     * @return the command, or empty when no base URL is configured or the app is not published for that chip
     */
    public Optional<String> installCommand(MacChip chip, InstallLanguage language) {
        boolean published = chip == MacChip.INTEL ? release.intelDownloadUrl().isPresent() : release.isPublished();
        if (!published) {
            return Optional.empty();
        }
        return command(CHIP_INSTALL_PATH + chip.id() + ".sh", language);
    }

    private Optional<String> command(String path, InstallLanguage language) {
        return desktopApp.configuredLaunchScriptBaseUrl()
                .map(base -> "curl -fsSL '" + base + publicPath + path + "?lang=" + language.name() + "' | sh");
    }
}
