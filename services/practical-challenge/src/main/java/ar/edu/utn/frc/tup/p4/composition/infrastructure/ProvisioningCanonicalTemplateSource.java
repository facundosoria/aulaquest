package ar.edu.utn.frc.tup.p4.composition.infrastructure;

import ar.edu.utn.frc.tup.p4.composition.application.CanonicalTemplateSource;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.ChallengeProvisioningService;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.TemplateFilesRead;

import org.springframework.stereotype.Component;

/**
 * Reads the canonical template through the same professor read the editor uses, so the files, the refs and the
 * ledger version always come from one observation of the branch map. A challenge whose repository does not exist
 * yet is served from its snapshot, which is not a saved revision and therefore carries no baseline.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public final class ProvisioningCanonicalTemplateSource implements CanonicalTemplateSource {

    /** Full ref name of main. */
    private static final String MAIN_REF = "refs/heads/main";

    /** Full ref name of the private tests branch. */
    private static final String TESTS_REF = "refs/heads/tests";

    /** The professor template read. */
    private final ChallengeProvisioningService provisioning;

    /**
     * Creates the adapter.
     * @param provisioningService the professor template read
     */
    public ProvisioningCanonicalTemplateSource(ChallengeProvisioningService provisioningService) {
        this.provisioning = provisioningService;
    }

    @Override
    public CanonicalTemplate read(String challengeId, String professorId) {
        TemplateFilesRead read = provisioning.professorTemplateFiles(challengeId, professorId, null);
        if (read.fromSnapshot()) {
            return new CanonicalTemplate(null, read.files());
        }
        return new CanonicalTemplate(new Baseline(read.versionId(), read.refSha(MAIN_REF), read.refSha(TESTS_REF)),
                read.files());
    }
}
