package ar.edu.utn.frc.tup.p4.services.content;

import ar.edu.utn.frc.tup.p4.clients.GitHubTree;
import ar.edu.utn.frc.tup.p4.dtos.CourseErrorCodeDto;
import ar.edu.utn.frc.tup.p4.entities.CourseContentRepositoryRule;
import ar.edu.utn.frc.tup.p4.entities.RepositoryRuleType;
import ar.edu.utn.frc.tup.p4.exceptions.CourseException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** What a selection publishes of a repository, and which rules it accepts. */
class RepositorySelectionTest {

    private static final List<GitHubTree.Entry> TREE = List.of(
            dir("docs"), file("docs/guia.md"),
            dir("src"), file("src/Main.java"),
            dir("src/tests"), file("src/tests/MainTest.java"),
            dir("srcs"), file("srcs/otro.txt"),
            file("README.md"));

    @Test
    void withoutRulesEverythingIsPublished() {
        assertThat(RepositorySelection.all().isAll()).isTrue();
        assertThat(RepositorySelection.all().apply(TREE)).isEqualTo(TREE);
        assertThat(RepositorySelection.of(null, List.of()).isAll()).isTrue();
    }

    @Test
    void anIncludedFolderBringsWhatItHoldsAndNotItsNamesakes() {
        List<GitHubTree.Entry> kept = new RepositorySelection(List.of("src"), List.of()).apply(TREE);

        assertThat(kept).extracting(GitHubTree.Entry::path)
                .containsExactly("src", "src/Main.java", "src/tests", "src/tests/MainTest.java");
    }

    @Test
    void anExclusionWinsInsideAnIncludedFolder() {
        List<GitHubTree.Entry> kept = new RepositorySelection(List.of("src", "README.md"), List.of("src/tests"))
                .apply(TREE);

        assertThat(kept).extracting(GitHubTree.Entry::path).containsExactly("src", "src/Main.java", "README.md");
    }

    @Test
    void onlyExclusionsLeaveTheRestIn() {
        List<GitHubTree.Entry> kept = new RepositorySelection(List.of(), List.of("docs", "srcs")).apply(TREE);

        assertThat(kept).extracting(GitHubTree.Entry::path).containsExactly("src", "src/Main.java", "src/tests",
                "src/tests/MainTest.java", "README.md");
    }

    @Test
    void anIncludedFileKeepsTheFoldersAboveIt() {
        List<GitHubTree.Entry> kept = new RepositorySelection(List.of("src/tests/MainTest.java"), List.of())
                .apply(TREE);

        assertThat(kept).extracting(GitHubTree.Entry::path)
                .containsExactly("src", "src/tests", "src/tests/MainTest.java");
    }

    @Test
    void rulesAreReadWithoutOuterSlashesOrRepeats() {
        RepositorySelection selection = RepositorySelection.of(List.of(" /src/ ", "src", "README.md"),
                List.of("src/tests/"));

        assertThat(selection.includes()).containsExactly("README.md", "src");
        assertThat(selection.excludes()).containsExactly("src/tests");
    }

    @Test
    void theSameRulesInAnotherOrderAreTheSameSelection() {
        assertThat(new RepositorySelection(List.of("src", "README.md"), List.of("src/tests")))
                .isEqualTo(new RepositorySelection(List.of("README.md", "src"), List.of("src/tests")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "  ", "/", "../etc", "src/../secret", "src//Main.java", "./src", "src\\Main.java"})
    void aRuleThatIsNotAPathOfTheTreeIsRejected(String rule) {
        assertThatThrownBy(() -> RepositorySelection.of(List.of(rule), List.of()))
                .isInstanceOfSatisfying(CourseException.class, e ->
                        assertThat(e.getCode()).isEqualTo(CourseErrorCodeDto.COURSE_REPOSITORY_SELECTION_INVALID));
    }

    @Test
    void aRuleLongerThanAnyPathOrTooManyRulesAreRejected() {
        assertThatThrownBy(() -> RepositorySelection.of(List.of("a".repeat(513)), List.of()))
                .isInstanceOf(CourseException.class);
        List<String> many = new ArrayList<>(Collections.nCopies(RepositorySelection.MAX_RULES + 1, "src"));
        assertThatThrownBy(() -> RepositorySelection.of(List.of(), many)).isInstanceOf(CourseException.class);
    }

    @Test
    void theSavedRulesMakeTheSameSelection() {
        RepositorySelection selection = new RepositorySelection(List.of("src"), List.of("src/tests"));

        List<CourseContentRepositoryRule> rules = selection.toRules(null);

        assertThat(rules).extracting(CourseContentRepositoryRule::getRuleType)
                .containsExactly(RepositoryRuleType.INCLUDE, RepositoryRuleType.EXCLUDE);
        assertThat(RepositorySelection.fromRules(rules)).isEqualTo(selection);
    }

    private static GitHubTree.Entry file(String path) {
        return new GitHubTree.Entry(path, false, 10L);
    }

    private static GitHubTree.Entry dir(String path) {
        return new GitHubTree.Entry(path, true, null);
    }
}
