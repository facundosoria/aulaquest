package ar.edu.utn.frc.tup.p4.workspace.domain;

import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderClientException;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RepositorySlugTest {

    @Test
    void resolvesTheOwnerAndNameFromAnHttpsUrl() {
        RepositorySlug slug = RepositorySlug.of("https://github.com/catedra/challenge-1-template");

        assertThat(slug.owner()).isEqualTo("catedra");
        assertThat(slug.name()).isEqualTo("challenge-1-template");
    }

    @Test
    void resolvesTheOwnerAndNameFromAUrlWithTheGitSuffix() {
        RepositorySlug slug = RepositorySlug.of("https://github.com/catedra/challenge-1-template.git");

        assertThat(slug.owner()).isEqualTo("catedra");
        assertThat(slug.name()).isEqualTo("challenge-1-template");
    }

    @Test
    void resolvesTheOwnerAndNameFromAnScpLikeReference() {
        RepositorySlug slug = RepositorySlug.of("git@github.com:catedra/challenge-1-template.git");

        assertThat(slug.owner()).isEqualTo("catedra");
        assertThat(slug.name()).isEqualTo("challenge-1-template");
    }

    @Test
    void resolvesTheOwnerAndNameFromAPlainSlug() {
        RepositorySlug slug = RepositorySlug.of("catedra/challenge-1-template");

        assertThat(slug.owner()).isEqualTo("catedra");
        assertThat(slug.name()).isEqualTo("challenge-1-template");
    }

    @Test
    void keepsTheLastTwoSegmentsOfANestedGroupPath() {
        RepositorySlug slug = RepositorySlug.of("https://gitlab.example.com/facultad/catedra/prog4/template");

        assertThat(slug.owner()).isEqualTo("prog4");
        assertThat(slug.name()).isEqualTo("template");
    }

    @Test
    void rejectsAMissingReference() {
        assertThatThrownBy(() -> RepositorySlug.of(null))
                .isInstanceOf(ProviderClientException.class);
        assertThatThrownBy(() -> RepositorySlug.of("  "))
                .isInstanceOf(ProviderClientException.class);
    }

    @Test
    void rejectsAReferenceWithoutAnOwner() {
        assertThatThrownBy(() -> RepositorySlug.of("challenge-1-template"))
                .isInstanceOf(ProviderClientException.class);
    }
}
