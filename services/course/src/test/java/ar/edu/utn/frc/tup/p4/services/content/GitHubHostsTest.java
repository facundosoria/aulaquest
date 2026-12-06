package ar.edu.utn.frc.tup.p4.services.content;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Covers the host check shared by content publishing and the repair job. */
class GitHubHostsTest {

    @Test
    void acceptsGithubHosts() {
        assertThat(GitHubHosts.isGitHub("https://github.com/utn/tp")).isTrue();
        assertThat(GitHubHosts.isGitHub("https://www.github.com/utn/tp")).isTrue();
        assertThat(GitHubHosts.isGitHub("  HTTPS://GITHUB.COM/utn/tp  ")).isTrue();
    }

    @Test
    void onlyRepositoryRootsAndRefsAreRepositories() {
        assertThat(GitHubHosts.isRepository("https://github.com/utn/tp")).isTrue();
        assertThat(GitHubHosts.isRepository("https://github.com/utn/tp/tree/main")).isTrue();
        assertThat(GitHubHosts.isRepository("https://github.com/utn/tp/blob/main/docs/guia.md")).isFalse();
        assertThat(GitHubHosts.isRepository("https://github.com/utn/tp/issues/12")).isFalse();
        assertThat(GitHubHosts.isRepository("https://example.com/utn/tp")).isFalse();
    }

    @Test
    void rejectsOtherHostsAndInvalidValues() {
        assertThat(GitHubHosts.isGitHub("https://example.com/utn/tp")).isFalse();
        assertThat(GitHubHosts.isGitHub("https://github.com.evil.test/utn/tp")).isFalse();
        assertThat(GitHubHosts.isGitHub("/relative/path")).isFalse();
        assertThat(GitHubHosts.isGitHub("not a url")).isFalse();
        assertThat(GitHubHosts.isGitHub(null)).isFalse();
    }
}
