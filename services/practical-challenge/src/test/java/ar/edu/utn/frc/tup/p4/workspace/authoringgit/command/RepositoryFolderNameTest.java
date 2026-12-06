package ar.edu.utn.frc.tup.p4.workspace.authoringgit.command;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;

import static org.assertj.core.api.Assertions.assertThat;

/** Reads the standard repository folder name from the persisted provider URL. */
class RepositoryFolderNameTest {

    @Test
    void readsTheLastPathSegmentWithoutTheGitSuffix() {
        assertThat(RepositoryFolderName.fromRepositoryUrl(
                "https://github.com/org/add-two-numbers-professor"))
                .isEqualTo("add-two-numbers-professor");
        assertThat(RepositoryFolderName.fromRepositoryUrl(
                "https://github.com/org/add-two-numbers-professor.git"))
                .isEqualTo("add-two-numbers-professor");
        assertThat(RepositoryFolderName.fromRepositoryUrl("org/add-two-numbers-professor"))
                .isEqualTo("add-two-numbers-professor");
    }

    @Test
    void ignoresATrailingSlashQueryOrFragment() {
        assertThat(RepositoryFolderName.fromRepositoryUrl("https://github.com/org/repo/"))
                .isEqualTo("repo");
        assertThat(RepositoryFolderName.fromRepositoryUrl("https://github.com/org/repo.git?ref=main"))
                .isEqualTo("repo");
        assertThat(RepositoryFolderName.fromRepositoryUrl("https://github.com/org/repo#readme"))
                .isEqualTo("repo");
    }

    @ParameterizedTest
    @NullAndEmptySource
    void rejectsAnAbsentRepositoryUrl(String repositoryUrl) {
        assertThat(RepositoryFolderName.fromRepositoryUrl(repositoryUrl)).isNull();
    }

    @Test
    void rejectsABlankRepositoryName() {
        assertThat(RepositoryFolderName.fromRepositoryUrl("   ")).isNull();
        assertThat(RepositoryFolderName.fromRepositoryUrl("https://github.com/org/.git")).isNull();
    }
}
