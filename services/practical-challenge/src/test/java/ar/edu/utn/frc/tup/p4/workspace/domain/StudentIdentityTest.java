package ar.edu.utn.frc.tup.p4.workspace.domain;

import ar.edu.utn.frc.tup.p4.workspace.domain.exception.StudentGitNotConfiguredException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.StudentIdentityUnavailableException;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StudentIdentityTest {

    @Test
    void retainsVerifiedValuesAndAcceptsAMissingGitAccountUntilItIsCheckedPerProvider() {
        assertThat(StudentIdentity.of("12345678", "student", "person@example.edu", "42"))
                .isEqualTo(new StudentIdentity("12345678", "student", "person@example.edu", "42"));
        assertThat(StudentIdentity.of("12345678", "student", null, "42"))
                .isEqualTo(new StudentIdentity("12345678", "student", null, "42"));
    }

    @Test
    void refusesAMissingRecordNumberAsAnUnavailableDependency() {
        assertThatThrownBy(() -> StudentIdentity.of(" ", "student", "person@example.edu", "42"))
                .isInstanceOf(StudentIdentityUnavailableException.class);
        assertThatThrownBy(() -> StudentIdentity.of(null, "student", "person@example.edu", "42"))
                .isInstanceOf(StudentIdentityUnavailableException.class);
    }

    @Test
    void classifiesAMissingGitHubLoginOrEmailAsAProviderPrerequisite() {
        assertThatThrownBy(() -> StudentIdentity.of("12345678", " ", "person@example.edu", "42")
                .requireConfiguredFor(GitProviderType.GITHUB))
                .isInstanceOfSatisfying(StudentGitNotConfiguredException.class, exception -> {
                    assertThat(exception.providerType()).isEqualTo(GitProviderType.GITHUB);
                    assertThat(exception.providerSlug()).isEqualTo("github");
                });
        assertThatThrownBy(() -> StudentIdentity.of("12345678", "student", null, "42")
                .requireConfiguredFor(GitProviderType.GITHUB))
                .isInstanceOf(StudentGitNotConfiguredException.class);
    }

    @Test
    void keepsTheIdentityWhenItMatchesTheProviderOrTheProviderIsNotImplementedYet() {
        StudentIdentity identity = StudentIdentity.of("12345678", "student", "person@example.edu", "42");

        assertThat(identity.requireConfiguredFor(GitProviderType.GITHUB)).isSameAs(identity);
        assertThat(StudentIdentity.of("12345678", null, null, null).requireConfiguredFor(GitProviderType.GITLAB))
                .isNotNull();
    }
}
