package ar.edu.utn.frc.tup.p4.authoring.domain;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RepositoryPathPolicyTest {

    private final RepositoryPathPolicy policy = RepositoryPathPolicy.ALL_REPOSITORY_EXCEPT_GIT;

    @Test
    void allowsEveryRepositoryFileIncludingPomAndHiddenDirectories() {
        assertThat(policy.isAllowed("pom.xml")).isTrue();
        assertThat(policy.isAllowed("README.md")).isTrue();
        assertThat(policy.isAllowed("src/main/java/ar/edu/utn/Main.java")).isTrue();
        assertThat(policy.isAllowed(".github/workflows/ci.yml")).isTrue();
        assertThat(policy.isAllowed("tests/grader.py")).isTrue();
    }

    @Test
    void rejectsTheGitMetadataDirectoryAndItsChildren() {
        assertThat(policy.isAllowed(".git")).isFalse();
        assertThat(policy.isAllowed(".git/config")).isFalse();
        assertThat(policy.isAllowed(".GIT/config")).isFalse();
        assertThat(policy.isAllowed("submodule/.git")).isFalse();
        assertThat(policy.isAllowed("src/.git/objects/x")).isFalse();
    }

    @Test
    void rejectsAbsoluteTraversalAndMalformedPaths() {
        assertThat(policy.isAllowed(null)).isFalse();
        assertThat(policy.isAllowed("")).isFalse();
        assertThat(policy.isAllowed("/etc/passwd")).isFalse();
        assertThat(policy.isAllowed("C:/Windows/system.ini")).isFalse();
        assertThat(policy.isAllowed("c:relative")).isFalse();
        assertThat(policy.isAllowed("../outside.txt")).isFalse();
        assertThat(policy.isAllowed("src/../outside.txt")).isFalse();
        assertThat(policy.isAllowed("./pom.xml")).isFalse();
        assertThat(policy.isAllowed("src//Main.java")).isFalse();
        assertThat(policy.isAllowed("src/Main.java/")).isFalse();
        assertThat(policy.isAllowed("src\\Main.java")).isFalse();
        assertThat(policy.isAllowed("src/\u0000/Main.java")).isFalse();
    }
}
