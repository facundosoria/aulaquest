package ar.edu.utn.frc.tup.p4.sql.git;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.inline.domain.AnswerKey;
import ar.edu.utn.frc.tup.p4.inline.domain.ScoringMode;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

class SqlAnswerPathTest {

    @ParameterizedTest
    @ValueSource(strings = {"solution.sql", "queries/solution.sql", "sql/ex-1/answer_2.sql", "a.b.sql",
        "tests.sql", "contests/solution.sql", "sql/tests-one/solution.sql"})
    void acceptsARelativeNormalizedSqlPath(String path) {
        assertThat(SqlAnswerPath.require(path)).isEqualTo(path);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "solution.txt", "solution", "solution.SQL", "/solution.sql", "../solution.sql",
        "a/../solution.sql", "./solution.sql", "a//solution.sql", "a\\solution.sql", "C:/solution.sql",
        "sol ution.sql", ".hidden.sql", "tests/solution.sql", "Tests/answer-key.sql", ".git/hooks.sql",
        ".github/solution.sql", "con.sql", "NUL.sql", "dir/aux.sql", "lpt1.sql", "solution.sql.", "a/b/c/d/e/f.sql",
        "sql/tests/solution.sql", "sql/TESTS/solution.sql", "a/Tests/b/solution.sql"})
    void rejectsAnythingElse(String path) {
        assertThatThrownBy(() -> SqlAnswerPath.require(path)).isInstanceOf(InvalidSqlAnswerPathException.class);
    }

    @Test
    void rejectsANullAndAVeryLongPath() {
        assertThatThrownBy(() -> SqlAnswerPath.require(null)).isInstanceOf(InvalidSqlAnswerPathException.class);
        String longPath = "a".repeat(SqlAnswerPath.MAX_LENGTH) + SqlAnswerPath.EXTENSION;
        assertThatThrownBy(() -> SqlAnswerPath.require(longPath)).isInstanceOf(InvalidSqlAnswerPathException.class);
    }

    @Test
    void aKeyWithoutSourceDeclaresNothing() {
        AnswerKey undeclared = new AnswerKey(ChallengeType.SQL_QUERY, ScoringMode.ALL_OR_NOTHING, null, List.of(),
                List.of());
        AnswerKey legacyStarter = new AnswerKey(ChallengeType.SQL_QUERY, ScoringMode.ALL_OR_NOTHING, "starter.sql",
                List.of(), List.of());
        AnswerKey declared = new AnswerKey(ChallengeType.SQL_QUERY, ScoringMode.ALL_OR_NOTHING, "solution.sql",
                List.of(), List.of());

        assertThat(SqlAnswerPath.isDeclared(undeclared)).isFalse();
        assertThat(SqlAnswerPath.isDeclared(legacyStarter)).isFalse();
        assertThat(SqlAnswerPath.isDeclared(declared)).isTrue();
    }

    @Test
    void everyExerciseHasAnAnswerFile() {
        AnswerKey undeclared = new AnswerKey(ChallengeType.SQL_QUERY, ScoringMode.ALL_OR_NOTHING, null, List.of(),
                List.of());
        AnswerKey legacyStarter = new AnswerKey(ChallengeType.SQL_QUERY, ScoringMode.ALL_OR_NOTHING, "starter.sql",
                List.of(), List.of());
        AnswerKey declared = new AnswerKey(ChallengeType.SQL_QUERY, ScoringMode.ALL_OR_NOTHING, "sql/answer.sql",
                List.of(), List.of());

        assertThat(SqlAnswerPath.of(undeclared)).isEqualTo(SqlAnswerPath.DEFAULT_SOURCE);
        assertThat(SqlAnswerPath.of(legacyStarter)).isEqualTo(SqlAnswerPath.DEFAULT_SOURCE);
        assertThat(SqlAnswerPath.of(declared)).isEqualTo("sql/answer.sql");
    }
}
