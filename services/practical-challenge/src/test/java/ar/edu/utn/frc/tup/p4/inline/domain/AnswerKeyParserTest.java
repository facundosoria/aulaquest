package ar.edu.utn.frc.tup.p4.inline.domain;

import ar.edu.utn.frc.tup.p4.enums.ChallengeType;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AnswerKeyParserTest {

    @Test
    void readsABugHuntingKey() {
        AnswerKey key = AnswerKeyParser.parse("""
                schema_version: 1
                type: BUG_HUNTING
                bugs:
                  - id: bug-1
                    lines: { from: 5, to: 7 }
                    description: Off-by-one
                  - id: bug-2
                    lines: { from: 12, to: 12 }
                """);

        assertThat(key.type()).isEqualTo(ChallengeType.BUG_HUNTING);
        assertThat(key.source()).isEqualTo(AnswerKey.DEFAULT_SOURCE);
        assertThat(key.scoringMode()).isEqualTo(ScoringMode.ALL_OR_NOTHING);
        assertThat(key.bugs()).containsExactly(
                new BugEntry("bug-1", new LineRange(5, 7), "Off-by-one"),
                new BugEntry("bug-2", new LineRange(12, 12), null));
        assertThat(key.blanks()).isEmpty();
    }

    @Test
    void defaultsAMissingSourceToTheMainSourceOfTheLanguage() {
        String yaml = """
                schema_version: 1
                type: BUG_HUNTING
                bugs:
                  - id: bug-1
                    lines: { from: 1, to: 1 }
                """;

        assertThat(AnswerKeyParser.parse(yaml).source()).isEqualTo(AnswerKey.DEFAULT_SOURCE);
        assertThat(AnswerKeyParser.parse(yaml, "src/index.js").source()).isEqualTo("src/index.js");
        assertThat(AnswerKeyParser.parse(yaml + "source: src/other.js\n", "src/index.js").source())
                .isEqualTo("src/other.js");
    }

    @Test
    void readsACodeCompletionKeyWithItsScoringModeAndSource() {
        AnswerKey key = AnswerKeyParser.parse("""
                schema_version: 1
                type: code_completion
                scoring_mode: proportional
                source: src/main/java/ar/edu/utn/Other.java
                blanks:
                  - id: cond
                    kind: OPTIONS
                    options: ["i < n", "i <= n", 3]
                    correct: "i < n"
                """);

        assertThat(key.type()).isEqualTo(ChallengeType.CODE_COMPLETION);
        assertThat(key.scoringMode()).isEqualTo(ScoringMode.PROPORTIONAL);
        assertThat(key.source()).isEqualTo("src/main/java/ar/edu/utn/Other.java");
        assertThat(key.blanks()).containsExactly(
                new BlankEntry("cond", BlankKind.OPTIONS, java.util.List.of("i < n", "i <= n", "3"), "i < n", null));
    }

    @Test
    void parsesAWrittenBlankWithItsAcceptedAnswers() {
        AnswerKey key = AnswerKeyParser.parse("""
                {"schema_version": 1, "type": "CODE_COMPLETION", "blanks": [
                  {"id": "cond", "kind": "FREE_TEXT", "correct": "i < n", "accepted": ["n > i"]}]}
                """);

        assertThat(key.blanks()).containsExactly(
                new BlankEntry("cond", BlankKind.FREE_TEXT, null, "i < n", java.util.List.of("n > i")));
    }

    @Test
    void reportsEveryShapeProblemAtOnce() {
        assertThatThrownBy(() -> AnswerKeyParser.parse("""
                schema_version: 2
                type: SOMETHING
                bugs:
                  - id: bug-1
                    lines: 5
                  - just a string
                blanks: not-a-list
                """))
                .isInstanceOf(InvalidAnswerKeyException.class)
                .satisfies(error -> assertThat(((InvalidAnswerKeyException) error).getProblems()).containsExactly(
                        "schema_version must be 1",
                        "type has an unknown value: SOMETHING",
                        "every entry of bugs must be a mapping",
                        "bug bug-1 needs lines with integer from and to",
                        "blanks must be a list"));
    }

    @Test
    void requiresTheTypeAndABlankKind() {
        assertThatThrownBy(() -> AnswerKeyParser.parse("""
                schema_version: 1
                blanks:
                  - id: cond
                """))
                .isInstanceOf(InvalidAnswerKeyException.class)
                .satisfies(error -> assertThat(((InvalidAnswerKeyException) error).getProblems())
                        .containsExactly("type is required", "blank cond kind is required"));
    }

    @Test
    void rejectsAnEmptyKeyANonMappingAndInvalidYaml() {
        assertThatThrownBy(() -> AnswerKeyParser.parse("  "))
                .hasMessageContaining("the answer key is empty");
        assertThatThrownBy(() -> AnswerKeyParser.parse(null))
                .hasMessageContaining("the answer key is empty");
        assertThatThrownBy(() -> AnswerKeyParser.parse("- a\n- b"))
                .hasMessageContaining("the answer key must be a YAML mapping");
        assertThatThrownBy(() -> AnswerKeyParser.parse("type: [unclosed"))
                .hasMessageContaining("the answer key is not valid YAML");
    }

    @Test
    void neverBuildsArbitraryObjectsFromTags() {
        assertThatThrownBy(() -> AnswerKeyParser.parse("type: !!java.io.File [\"/tmp\"]"))
                .isInstanceOf(InvalidAnswerKeyException.class)
                .hasMessageContaining("the answer key is not valid YAML");
    }
}
