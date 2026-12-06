package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.application.IssuedPairingCode;
import ar.edu.utn.frc.tup.p4.assessment.session.web.dto.PairingCodeResponse;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.regex.Pattern;

/**
 * MicroVM runtime: the installed app opens from the launch link alone, so there is no image. The
 * one-line command it carries (in {@code unix_launch_command}) installs the macOS app, and only exists
 * once that app is published. The link scheme is configurable ({@code app.assessment.desktop.vm-uri-scheme}) so
 * a machine that has both apps installed can route each link to the right one.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public final class MicroVmLaunchRuntimeProfile implements LaunchRuntimeProfile {

    /** Identifier of this runtime. */
    public static final String RUNTIME_ID = "vm";

    /** Scheme the microVM app registers; the container app has its own, so a machine with both opens each. */
    static final String DEFAULT_SCHEME = "tpi-assessment-vm";

    /** A URI scheme as RFC 3986 defines it, in lower case. */
    private static final Pattern SCHEME = Pattern.compile("^[a-z][a-z0-9+.-]{0,31}$");

    /** Scheme of the launch link this runtime hands out. */
    private final String scheme;

    /** Builds the one-line installer command, when the app is published. */
    private final VmInstallCommandFactory installCommands;

    /**
     * Creates the profile.
     * @param configuredScheme link scheme of the microVM app, {@code tpi-assessment-vm} when blank
     * @param vmInstallCommands builds the one-line installer command
     */
    public MicroVmLaunchRuntimeProfile(
            @Value("${app.assessment.desktop.vm-uri-scheme:" + DEFAULT_SCHEME + "}") String configuredScheme,
            VmInstallCommandFactory vmInstallCommands) {
        String candidate = configuredScheme == null || configuredScheme.isBlank()
                ? DEFAULT_SCHEME : configuredScheme.trim();
        if (!SCHEME.matcher(candidate).matches()) {
            throw new IllegalArgumentException(
                    "app.assessment.desktop.vm-uri-scheme must be a lower-case URI scheme");
        }
        this.scheme = candidate;
        this.installCommands = vmInstallCommands;
    }

    @Override
    public String id() {
        return RUNTIME_ID;
    }

    @Override
    public PairingCodeResponse describe(IssuedPairingCode issued, InstallLanguage language) {
        return new PairingCodeResponse(issued.code(), issued.expiresAt(), withScheme(issued.launchUri()),
                null, null, installCommands.installCommand(language).orElse(null));
    }

    private String withScheme(String launchUri) {
        int separator = launchUri == null ? -1 : launchUri.indexOf("://");
        return separator < 0 ? launchUri : scheme + launchUri.substring(separator);
    }
}
