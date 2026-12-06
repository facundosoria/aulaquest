package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.application.IssuedPairingCode;
import ar.edu.utn.frc.tup.p4.assessment.session.web.dto.PairingCodeResponse;

/**
 * How one kind of desktop app is launched from a pairing code (Strategy).
 *
 * <p>The container app (Docker, develop) is opened with a pinned image and one-line commands; the
 * microVM app only needs the launch link. Both can serve the same backend side by side: the caller
 * names the runtime it wants and the others keep answering exactly as before.</p>
 */
@SuppressWarnings("PMD.CommentSize")
public interface LaunchRuntimeProfile {

    /**
     * Identifier the caller sends as {@code runtime}.
     * @return the lower-case runtime identifier
     */
    String id();

    /**
     * Builds the answer of the pairing-code route for this runtime.
     * @param issued the code that was just issued
     * @param language language the one-line commands must speak (only the ones that take it)
     * @return the response the web renders
     */
    PairingCodeResponse describe(IssuedPairingCode issued, InstallLanguage language);
}
