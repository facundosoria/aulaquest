package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.application.IssuedPairingCode;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.DesktopAppProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.web.dto.PairingCodeResponse;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Component;

/**
 * Container (Docker) runtime: the default, and the answer the route always gave. The pinned desktop
 * image and the one-line launch commands travel with the code.
 */
@Component
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public final class ContainerLaunchRuntimeProfile implements LaunchRuntimeProfile {

    /** Identifier of this runtime, also the default when the caller names none. */
    public static final String RUNTIME_ID = "container";

    /** Image of the desktop app the web puts in the docker command. */
    private final DesktopAppProperties desktopApp;

    /** Builds the one-line launch commands, when a public base URL is configured. */
    private final LaunchCommandFactory launchCommands;

    @Override
    public String id() {
        return RUNTIME_ID;
    }

    @Override
    public PairingCodeResponse describe(IssuedPairingCode issued, InstallLanguage language) {
        return new PairingCodeResponse(issued.code(), issued.expiresAt(), issued.launchUri(),
                desktopApp.configuredImageRef().orElse(null),
                launchCommands.windowsCommand(issued.code(), language).orElse(null),
                launchCommands.unixCommand(issued.code(), language).orElse(null));
    }
}
