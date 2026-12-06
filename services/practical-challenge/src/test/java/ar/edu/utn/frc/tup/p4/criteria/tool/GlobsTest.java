package ar.edu.utn.frc.tup.p4.criteria.tool;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeout;

/** Glob semantics and the bounds that keep a hostile pattern cheap. */
class GlobsTest {

    @Test
    void aPatternWithoutSlashIsMatchedAgainstTheFileNameAtAnyDepth() {
        assertThat(Globs.matches("*.class", "Main.class")).isTrue();
        assertThat(Globs.matches("*.class", "target/classes/Main.class")).isTrue();
        assertThat(Globs.matches("*.class", "Main.classes")).isFalse();
        assertThat(Globs.matches("README.md", "docs/README.md")).isTrue();
        assertThat(Globs.matches("README.md", "docs/README.md.bak")).isFalse();
    }

    @Test
    void aTrailingSlashNamesADirectoryAnywhere() {
        assertThat(Globs.matches("target/", "target/a.txt")).isTrue();
        assertThat(Globs.matches("target/", "module/target/classes/a.txt")).isTrue();
        assertThat(Globs.matches("target/", "mytarget/a.txt")).isFalse();
        assertThat(Globs.matches("target/", "target")).isFalse();
        assertThat(Globs.matches("node_modules/", "web/node_modules/left-pad/index.js")).isTrue();
    }

    @Test
    void aPatternWithASlashIsAnchoredAtTheProjectRoot() {
        assertThat(Globs.matches("src/main/", "src/main/A.java")).isTrue();
        assertThat(Globs.matches("src/main/", "x/src/main/A.java")).isFalse();
        assertThat(Globs.matches("src/*.java", "src/A.java")).isTrue();
        assertThat(Globs.matches("src/*.java", "src/sub/A.java")).isFalse();
    }

    @Test
    void aDoubleStarCrossesDirectories() {
        assertThat(Globs.matches("docs/**/*.md", "docs/a.md")).isTrue();
        assertThat(Globs.matches("docs/**/*.md", "docs/x/y/a.md")).isTrue();
        assertThat(Globs.matches("docs/**/*.md", "other/a.md")).isFalse();
        assertThat(Globs.matches("**/*.java", "a/b/C.java")).isTrue();
        assertThat(Globs.matches("a?c.txt", "abc.txt")).isTrue();
        assertThat(Globs.matches("a?c.txt", "a/c.txt")).isFalse();
    }

    @Test
    void windowsSeparatorsAndLeadingDotsAreNormalized() {
        assertThat(Globs.matches("src/main/", ".\\src\\main\\A.java")).isTrue();
        assertThat(Globs.normalize("/a/b")).isEqualTo("a/b");
    }

    @Test
    void invalidPatternsAreReportedAndNeverMatch() {
        assertThat(Globs.problem("")).isNotNull();
        assertThat(Globs.problem("x".repeat(Globs.MAX_PATTERN + 1))).isNotNull();
        assertThat(Globs.problem("*/*/*/*/*/*/*/*/*/*")).isNotNull();
        assertThat(Globs.problem("src/**/*.java")).isNull();
        assertThat(Globs.matches("*/*/*/*/*/*/*/*/*/*", "a/b/c/d/e/f/g/h/i/j")).isFalse();
        assertThat(Globs.matches("*.java", "x".repeat(Globs.MAX_PATH + 1) + ".java")).isFalse();
    }

    @Test
    void aPatternBuiltToBlowUpABacktrackingMatcherFinishesFast() {
        String path = "a".repeat(Globs.MAX_PATH - 10);

        assertTimeout(Duration.ofSeconds(2), () -> {
            assertThat(Globs.matches("a*a*a*a*a*a*a*b", path)).isFalse();
            assertThat(Globs.matches("**/a*a*a*a*b", path)).isFalse();
        });
    }
}
