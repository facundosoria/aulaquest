package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.DesktopRequirementsProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.web.LaunchScriptRenderer.Shell;

/**
 * The launch scripts as the routes serve them without {@code lang}: English, and the requirements of the
 * defaults of {@code app.assessment.desktop.requirements} (what a web slice binds when nothing is set).
 */
final class LaunchScripts {

    /** The default requirements of the configuration. */
    static final DesktopRequirementsProperties REQUIREMENTS =
            new DesktopRequirementsProperties(8, 4, 2, 16, 15, 4, "24.0", 19044);

    private LaunchScripts() {
    }

    static String render(Shell shell, String code, String imageRef) {
        return LaunchScriptRenderer.render(shell, code, imageRef, InstallLanguage.EN, REQUIREMENTS);
    }

    static String renderOpen(Shell shell, String imageRef) {
        return LaunchScriptRenderer.renderOpen(shell, imageRef, InstallLanguage.EN, REQUIREMENTS);
    }

    static String invalidCode(Shell shell) {
        return LaunchScriptRenderer.invalidCode(shell, InstallLanguage.EN);
    }

    static String imageNotConfigured(Shell shell) {
        return LaunchScriptRenderer.imageNotConfigured(shell, InstallLanguage.EN);
    }
}
