package ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.protocol;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The refname policy must agree with Git's own grammar. This test runs
 * {@code git check-ref-format} on a matrix that includes UTF-8 and nested
 * branch names, so the proxy neither rejects a legal head nor accepts an
 * illegal one.
 */
class TeacherGitRefPolicyGitCompatibilityTest {

    private static final List<String> NAMES = List.of(
            "main",
            "feature/x",
            "tema/ñandú-ü",
            "release/2026.10",
            "a/b/c/d",
            "foo.lockbar",
            "foo_bar-baz",
            "foo.",
            "foo..bar",
            "foo.lock",
            ".hidden",
            "foo/.hidden",
            "foo/bar.lock",
            "foo//bar",
            "/foo",
            "foo/",
            "foo bar",
            "foo~bar",
            "foo^bar",
            "foo:bar",
            "foo?bar",
            "foo*bar",
            "foo[bar",
            "foo\\bar",
            "foo@{bar",
            "foo\u0001bar");

    @Test
    void agreesWithGitCheckRefFormat() {
        Assumptions.assumeTrue(gitAvailable(), "git is not available");
        for (String name : NAMES) {
            String full = "refs/heads/" + name;
            boolean expected = gitAccepts(full);
            boolean actual = accepts(full);
            assertThat(actual).as(full).isEqualTo(expected);
        }
    }

    private static boolean accepts(String refName) {
        try {
            TeacherGitRefPolicy.validateRefName(refName);
            return true;
        } catch (TeacherGitProtocolException rejected) {
            return false;
        }
    }

    private static boolean gitAvailable() {
        try {
            Process process = new ProcessBuilder("git", "--version").start();
            return process.waitFor(5, TimeUnit.SECONDS) && process.exitValue() == 0;
        } catch (IOException | InterruptedException unavailable) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private static boolean gitAccepts(String refName) {
        try {
            Process process = new ProcessBuilder("git", "check-ref-format", refName)
                    .redirectErrorStream(true)
                    .start();
            process.getOutputStream().write(new byte[0]);
            process.getOutputStream().close();
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            int exit = process.waitFor();
            return exit == 0 && !output.contains("not a valid ref");
        } catch (IOException | InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(failure);
        }
    }
}
