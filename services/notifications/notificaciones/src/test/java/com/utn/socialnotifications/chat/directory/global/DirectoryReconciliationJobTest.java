package com.utn.socialnotifications.chat.directory.global;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;

/**
 * The startup pass of the global chat directory: it fills a copy with nobody to list, which also
 * covers a copy whose rows were all marked INACTIVE, and leaves a working copy to the nightly pass.
 */
class DirectoryReconciliationJobTest {

    private final DirectoryPersonSync sync = mock(DirectoryPersonSync.class);

    @Test
    void fillsACopyWithNobodyToList() {
        when(sync.hasNoActivePerson()).thenReturn(true);

        new DirectoryReconciliationJob(sync, true).reconcileIfEmpty();

        verify(sync).reconcile();
    }

    @Test
    void leavesACopyWithActivePeopleToTheNightlyPass() {
        when(sync.hasNoActivePerson()).thenReturn(false);

        new DirectoryReconciliationJob(sync, true).reconcileIfEmpty();

        verify(sync, never()).reconcile();
    }

    @Test
    void aFailedCheckDoesNotStopTheStartup() {
        when(sync.hasNoActivePerson()).thenThrow(new IllegalStateException("database down"));

        new DirectoryReconciliationJob(sync, true).reconcileIfEmpty();

        verify(sync, never()).reconcile();
    }
}
