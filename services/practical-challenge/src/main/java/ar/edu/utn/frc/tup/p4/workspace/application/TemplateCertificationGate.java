package ar.edu.utn.frc.tup.p4.workspace.application;

/**
 * Decides, before a template commit is certified, whether its static validation allows it. It lives in the
 * application layer so that {@link WorkspaceService} can consult it without depending on the validation module.
 */
@SuppressWarnings("PMD.CommentSize")
public interface TemplateCertificationGate {

    /**
     * Validates (or recalls the stored validation of) the exact commits and tells whether main may be certified.
     * It never throws: a failure of the validation itself is answered according to the deployment mode.
     * @param challengeId the challenge
     * @param mainSha the main commit about to be certified
     * @param testsSha the tests commit of the same version, null when the branch does not exist
     * @return true when the certification may proceed
     */
    boolean allowsCertification(String challengeId, String mainSha, String testsSha);

    /**
     * Tells whether a certification made right after a web save must wait for the validation instead of happening
     * inline, so the validation can still block it.
     * @return true when certification is gated by validation
     */
    boolean defersCertification();
}
