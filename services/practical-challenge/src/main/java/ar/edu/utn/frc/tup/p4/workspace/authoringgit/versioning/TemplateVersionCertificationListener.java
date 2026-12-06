package ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning;

import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.concurrent.Executor;

/**
 * Certifies a finalized main branch after the version transaction committed, so
 * attempt provisioning does not require a later web save. Both Git pushes and
 * repository-backed web edits leave an uncertified main until the immutable
 * readback runs; the readback itself stays outside the finalization transaction
 * and, since it re-reads the repository and runs the static validation, outside
 * the request thread too: the save answers as soon as the version is final.
 */
@Component
public class TemplateVersionCertificationListener {

    /** Diagnostics of a certification that failed off the request thread. */
    private static final Logger LOG = LoggerFactory.getLogger(TemplateVersionCertificationListener.class);

    /** Authoring service that performs the immutable readback. */
    private final WorkspaceService workspaceService;

    /** Runs the certification off the request thread. */
    private final Executor executor;

    /**
     * Creates the listener.
     * @param service the authoring service that performs the readback
     * @param certificationExecutor the executor that runs the certification
     */
    public TemplateVersionCertificationListener(WorkspaceService service,
            @Qualifier("templateCertificationExecutor") Executor certificationExecutor) {
        this.workspaceService = service;
        this.executor = certificationExecutor;
    }

    /**
     * Reacts to a finalized version after commit.
     * @param event the finalized version event
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onVersionFinalized(TemplateVersionFinalizedEvent event) {
        executor.execute(() -> certify(event));
    }

    private void certify(TemplateVersionFinalizedEvent event) {
        try {
            if (event.mainCertified()) {
                workspaceService.observeFinalizedMainVersion(event.challengeId(), event.mainSha());
            } else {
                workspaceService.certifyFinalizedMainVersion(event.challengeId(), event.mainSha());
            }
        } catch (RuntimeException failure) {
            LOG.warn("The post-commit certification of challenge {} failed: {}", event.challengeId(),
                    failure.getMessage());
        }
    }
}
