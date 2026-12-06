package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.DesktopRequirementsProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.web.LaunchScriptRenderer.Shell;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** The reviewer launcher asks for the code, so it never travels in the URL. */
class ReviewLaunchScriptRendererTest {

    private static final String IMAGE = "ghcr.io/example/desktop@sha256:"
            + "7c73e7304a117d6d3a2419d559f293929866a8c8d5d9d76887e02410aabad8a5";
    private static final DesktopRequirementsProperties REQUIREMENTS =
            new DesktopRequirementsProperties(8, 4, 2, 16, 15, 4, "24.0", 19044);

    private static String renderReview(Shell shell, String image) {
        return LaunchScriptRenderer.renderReview(shell, image, InstallLanguage.EN, REQUIREMENTS);
    }

    @Test
    void windowsAsksForTheCodeAndForwardsItToTheContainer() {
        String script = renderReview(Shell.POWERSHELL, IMAGE);

        assertThat(script).contains("Read-Host 'Review code (XXXX-XXXX)'");
        assertThat(script).contains("Read-Host 'Review ticket'");
        assertThat(script).contains("-e', 'TPI_REVIEW_CODE'").doesNotContain("TPI_PAIRING_CODE");
        assertThat(script).contains("'TPI_REVIEW_TICKET'");
    }

    @Test
    void posixAsksForTheCodeOnTheTerminalAndForwardsItToTheContainer() {
        String script = renderReview(Shell.POSIX, IMAGE);

        assertThat(script).contains("read -r TPI_REVIEW_CODE </dev/tty");
        assertThat(script).contains("read -r TPI_REVIEW_TICKET </dev/tty");
        assertThat(script).contains("export TPI_REVIEW_CODE");
        assertThat(script).contains("'TPI_REVIEW_CODE'");
        assertThat(script).contains("'TPI_REVIEW_TICKET'");
        assertThat(script).doesNotContain("\r");
    }

    @Test
    void theLauncherNeverCarriesACode() {
        String posix = renderReview(Shell.POSIX, IMAGE);
        String windows = renderReview(Shell.POWERSHELL, IMAGE);

        assertThat(posix).doesNotContainPattern("TPI_REVIEW_CODE=[A-Z0-9]");
        assertThat(windows).doesNotContainPattern("TPI_REVIEW_CODE=[A-Z0-9]");
        assertThat(posix).doesNotContain("?code=");
        assertThat(windows).doesNotContain("?code=");
    }

    @Test
    void theReviewerLauncherUsesTheInstallerFormatAndSpeaksOfTheReviewCode() {
        String posix = LaunchScriptRenderer.renderReview(Shell.POSIX, IMAGE, InstallLanguage.ES, REQUIREMENTS);

        assertThat(posix).contains("print_banner", "install_ide", "Tu código de revisión no se usó.")
                .doesNotContain("código de vinculación", "TPI_PAIRING_CODE");
        // The code is asked for after the install, right before the IDE starts.
        assertThat(posix.indexOf("read -r TPI_REVIEW_CODE")).isGreaterThan(posix.indexOf("if ! install_ide"))
                .isLessThan(posix.lastIndexOf("existing=$(docker ps"));
    }

    @Test
    void aMissingImageAnswersWithTheImageMessage() {
        String script = renderReview(Shell.POWERSHELL, null);

        assertThat(script).contains(LaunchScriptRenderer.IMAGE_NOT_CONFIGURED);
    }
}
