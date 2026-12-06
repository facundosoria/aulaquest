package com.utn.socialnotifications.support;

import com.utn.socialnotifications.chat.directory.DirectoryBatchEntry;
import com.utn.socialnotifications.chat.directory.UserDirectoryService;
import java.util.UUID;
import org.mockito.Mockito;

/**
 * Organizations shared by the isolation tests: two synthetic tenants, neither of them the seeded
 * organization of the Users service, so no test depends on a default organization.
 */
public final class Organizations {

    /** Organization used by the tests that need one. */
    public static final UUID ORG_A = UUID.fromString("0a000000-0000-4000-8000-00000000000a");

    /** Another organization, used to prove cross-tenant isolation. */
    public static final UUID ORG_B = UUID.fromString("0b000000-0000-4000-8000-00000000000b");

    /**
     * Users directory that confirms every account it is asked about, for tests that do not exercise
     * the organization check.
     *
     * @return the directory.
     */
    public static UserDirectoryService acceptingDirectory() {
        UserDirectoryService directory = Mockito.mock(UserDirectoryService.class);
        Mockito.when(directory.byIds(Mockito.anyList(), Mockito.any(UUID.class))).thenAnswer(invocation ->
                invocation.<java.util.List<UUID>>getArgument(0).stream()
                        .map(id -> new DirectoryBatchEntry(id, true, "Test", "User", "STUDENT", "ACTIVE"))
                        .toList());
        return directory;
    }

    private Organizations() {
    }
}
