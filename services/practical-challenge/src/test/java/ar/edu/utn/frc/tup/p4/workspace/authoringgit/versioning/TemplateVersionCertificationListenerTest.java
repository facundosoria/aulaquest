package ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning;

import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;

import org.junit.jupiter.api.Test;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * The Git-authored main branch is certified after the finalization commit, so
 * attempt provisioning does not need a later web save.
 */
class TemplateVersionCertificationListenerTest {

    private final WorkspaceService workspaceService = mock(WorkspaceService.class);

    private final TemplateVersionCertificationListener listener =
            new TemplateVersionCertificationListener(workspaceService, Runnable::run);

    @Test
    void certifiesAnUncertifiedGitMainVersion() {
        listener.onVersionFinalized(new TemplateVersionFinalizedEvent("challenge-1",
                "a".repeat(40), false, TemplateVersionSource.GIT));

        verify(workspaceService).certifyFinalizedMainVersion("challenge-1", "a".repeat(40));
    }

    @Test
    void certifiesAnUncertifiedWebMainVersion() {
        listener.onVersionFinalized(new TemplateVersionFinalizedEvent("challenge-1",
                "a".repeat(40), false, TemplateVersionSource.WEB));

        verify(workspaceService).certifyFinalizedMainVersion("challenge-1", "a".repeat(40));
    }

    @Test
    void neverCertifiesAnAlreadyCertifiedVersion() {
        listener.onVersionFinalized(new TemplateVersionFinalizedEvent("challenge-1",
                "a".repeat(40), true, TemplateVersionSource.WEB));
        listener.onVersionFinalized(new TemplateVersionFinalizedEvent("challenge-1",
                "a".repeat(40), true, TemplateVersionSource.GIT));

        verify(workspaceService, never()).certifyFinalizedMainVersion("challenge-1", "a".repeat(40));
    }

    @Test
    void anAlreadyCertifiedVersionIsStillObservedByTheValidationWithoutBeingCertifiedAgain() {
        listener.onVersionFinalized(new TemplateVersionFinalizedEvent("challenge-1",
                "a".repeat(40), true, TemplateVersionSource.WEB));

        verify(workspaceService).observeFinalizedMainVersion("challenge-1", "a".repeat(40));
        verify(workspaceService, never()).certifyFinalizedMainVersion("challenge-1", "a".repeat(40));
    }

    @Test
    void anUncertifiedVersionIsNotJustObserved() {
        listener.onVersionFinalized(new TemplateVersionFinalizedEvent("challenge-1",
                "a".repeat(40), false, TemplateVersionSource.GIT));

        verify(workspaceService, never()).observeFinalizedMainVersion("challenge-1", "a".repeat(40));
    }

    @Test
    void certificationRunsOnTheExecutorThreadNotOnTheCommittingThread() throws Exception {
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newSingleThreadExecutor();
        java.util.concurrent.atomic.AtomicReference<Thread> ran = new java.util.concurrent.atomic.AtomicReference<>();
        org.mockito.Mockito.doAnswer(call -> {
            ran.set(Thread.currentThread());
            return null;
        }).when(workspaceService).certifyFinalizedMainVersion("challenge-1", "a".repeat(40));
        try {
            new TemplateVersionCertificationListener(workspaceService, pool).onVersionFinalized(
                    new TemplateVersionFinalizedEvent("challenge-1", "a".repeat(40), false,
                            TemplateVersionSource.WEB));
            pool.shutdown();
            org.junit.jupiter.api.Assertions.assertTrue(pool.awaitTermination(5, java.util.concurrent.TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }

        verify(workspaceService).certifyFinalizedMainVersion("challenge-1", "a".repeat(40));
        org.junit.jupiter.api.Assertions.assertNotSame(Thread.currentThread(), ran.get());
    }

    @Test
    void aFailingCertificationNeverEscapesTheExecutor() {
        org.mockito.Mockito.doThrow(new IllegalStateException("provider down"))
                .when(workspaceService).certifyFinalizedMainVersion("challenge-1", "a".repeat(40));

        listener.onVersionFinalized(new TemplateVersionFinalizedEvent("challenge-1",
                "a".repeat(40), false, TemplateVersionSource.WEB));

        verify(workspaceService).certifyFinalizedMainVersion("challenge-1", "a".repeat(40));
    }
}
