package ar.edu.utn.frc.tup.p4.usersservice.users.entities;

import ar.edu.utn.frc.tup.p4.usersservice.users.enums.Role;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The Google link and the backup address are one value while both exist. The
 * domain methods keep that, so the database check never has to be the first to say no.
 */
class UserGoogleTest {

    private static User user() {
        return User.create("Ana", "Perez", "usuario14@example.com", "hash", Role.STUDENT, "v1");
    }

    @Test
    void linkingStoresTheSubAndTheAddressAndLeavesTheAddressAsVerifiedBackup() {
        User user = user();

        user.linkGoogle("sub-1", "usuario112@example.com");

        assertThat(user.isGoogleLinked()).isTrue();
        assertThat(user.getGoogleSub()).isEqualTo("sub-1");
        assertThat(user.getGoogleEmail()).isEqualTo("usuario112@example.com");
        assertThat(user.getSecondaryEmail()).isEqualTo("usuario112@example.com");
        assertThat(user.isSecondaryEmailVerified()).isTrue();
    }

    @Test
    void linkingReleasesAnotherBackupAddress() {
        User user = user();
        user.replaceSecondaryEmail("usuario114@example.com");

        user.linkGoogle("sub-1", "usuario309@example.com");

        assertThat(user.getSecondaryEmail()).isEqualTo("usuario309@example.com");
    }

    @Test
    void unlinkingKeepsTheBackupAddressAndItsProof() {
        User user = user();
        user.linkGoogle("sub-1", "usuario112@example.com");

        user.unlinkGoogle();

        assertThat(user.isGoogleLinked()).isFalse();
        assertThat(user.getGoogleEmail()).isNull();
        assertThat(user.getSecondaryEmail()).isEqualTo("usuario112@example.com");
        assertThat(user.isSecondaryEmailVerified()).isTrue();
    }

    @Test
    void movingTheGoogleAddressMovesTheBackupWithItAndKeepsItVerified() {
        User user = user();
        user.linkGoogle("sub-1", "usuario114@example.com");

        user.moveGoogleEmail("usuario309@example.com");

        assertThat(user.getGoogleEmail()).isEqualTo("usuario309@example.com");
        assertThat(user.getSecondaryEmail()).isEqualTo("usuario309@example.com");
        assertThat(user.isSecondaryEmailVerified()).isTrue();
        assertThat(user.getGoogleSub()).isEqualTo("sub-1");
    }

    @Test
    void updatingOnlyTheGoogleAddressIsAllowedWhenThereIsNoBackup() {
        User user = user();
        user.linkGoogle("sub-1", "usuario114@example.com");
        user.clearSecondaryEmail();

        user.updateGoogleEmail("usuario309@example.com");

        assertThat(user.getGoogleEmail()).isEqualTo("usuario309@example.com");
        assertThat(user.getSecondaryEmail()).isNull();
    }

    @Test
    void updatingOnlyTheGoogleAddressIsRefusedWhenABackupIsStored() {
        User user = user();
        user.linkGoogle("sub-1", "usuario114@example.com");

        assertThatThrownBy(() -> user.updateGoogleEmail("usuario309@example.com"))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void whileGoogleIsLinkedOnlyGooglesAddressCanBeTheBackup() {
        User user = user();
        user.linkGoogle("sub-1", "usuario112@example.com");

        assertThatThrownBy(() -> user.replaceSecondaryEmail("usuario116@example.com"))
                .isInstanceOf(IllegalStateException.class);
        user.replaceSecondaryEmail("usuario112@example.com");
        assertThat(user.getSecondaryEmail()).isEqualTo("usuario112@example.com");
    }

    @Test
    void removingTheBackupDoesNotUnlinkGoogle() {
        User user = user();
        user.linkGoogle("sub-1", "usuario112@example.com");

        user.clearSecondaryEmail();

        assertThat(user.getGoogleSub()).isEqualTo("sub-1");
        assertThat(user.getGoogleEmail()).isEqualTo("usuario112@example.com");
        assertThat(user.getSecondaryEmail()).isNull();
    }
}
