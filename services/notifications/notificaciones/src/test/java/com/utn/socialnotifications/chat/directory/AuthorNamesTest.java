package com.utn.socialnotifications.chat.directory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class AuthorNamesTest {

    private static final UUID ANA = UUID.randomUUID();

    private final UserDirectoryService directory = mock(UserDirectoryService.class);
    private final AuthorNames names = new AuthorNames(directory);

    @Test
    void theDisplayNameUsersGivesIsUsed() {
        when(directory.lookup(ANA, null)).thenReturn(account(" Ana Alumno ", "Ana", "Alumno"));

        assertThat(names.nameOf(ANA)).contains("Ana Alumno");
    }

    @Test
    void withoutADisplayNameTheGivenAndFamilyNamesAreJoined() {
        when(directory.lookup(ANA, null)).thenReturn(account(" ", "Ana", "Alumno"));

        assertThat(names.nameOf(ANA)).contains("Ana Alumno");
    }

    @Test
    void anAccountWithNoNameAtAllHasNone() {
        when(directory.lookup(ANA, null)).thenReturn(account(null, null, " "));

        assertThat(names.nameOf(ANA)).isEmpty();
    }

    @Test
    void usersBeingDownLeavesTheNameOutInsteadOfFailing() {
        when(directory.lookup(ANA, null)).thenThrow(new UserDirectoryException(503, "Users is unavailable"));

        assertThat(names.nameOf(ANA)).isEmpty();
    }

    @Test
    void anUnknownAccountHasNoName() {
        when(directory.lookup(ANA, null)).thenThrow(new UserNotFoundException());

        assertThat(names.nameOf(ANA)).isEmpty();
    }

    @Test
    void nobodyHasNoName() {
        assertThat(names.nameOf(null)).isEmpty();
        verifyNoInteractions(directory);
    }

    private static DirectoryLookup account(final String fullName, final String firstNames, final String lastNames) {
        return new DirectoryLookup(ANA, "STUDENT", DirectoryLookup.ACTIVE, firstNames, lastNames, fullName);
    }
}
