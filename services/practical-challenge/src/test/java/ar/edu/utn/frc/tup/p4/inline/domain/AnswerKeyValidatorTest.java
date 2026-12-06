package ar.edu.utn.frc.tup.p4.inline.domain;

import ar.edu.utn.frc.tup.p4.enums.ChallengeType;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AnswerKeyValidatorTest {

    private static final String TEN_LINES = "1\n2\n3\n4\n5\n6\n7\n8\n9\n10\n";

    private static final String COMPLETION_SOURCE = """
            class Main {
                void run() {
                    if (/*@blank id=cond@*/) { max = /*@blank id=update@*/; }
                }
            }
            """;

    @Test
    void acceptsAValidBugHuntingKey() {
        AnswerKey key = bugKey(new BugEntry("b1", new LineRange(5, 7), null),
                new BugEntry("b2", new LineRange(10, 10), null));

        assertThat(AnswerKeyValidator.validate(key, ChallengeType.BUG_HUNTING, TEN_LINES)).isEmpty();
    }

    @Test
    void rejectsRangesOutsideTheSourceOverlapsAndRepeatedIds() {
        AnswerKey key = bugKey(new BugEntry("b1", new LineRange(5, 7), null),
                new BugEntry("b1", new LineRange(7, 8), null),
                new BugEntry("b3", new LineRange(9, 11), null),
                new BugEntry("b4", new LineRange(4, 3), null));

        assertThat(AnswerKeyValidator.validate(key, ChallengeType.BUG_HUNTING, TEN_LINES)).containsExactly(
                "every bug needs a unique id",
                "bug b3 lines 9-11 are outside the source (1-10)",
                "bug b4 lines 4-3 are outside the source (1-10)",
                "bug b1 overlaps bug b1");
    }

    @Test
    void requiresAtLeastOneBugTheRightTypeAndTheSource() {
        AnswerKey key = new AnswerKey(ChallengeType.CODE_COMPLETION, null, null, List.of(), List.of());

        assertThat(AnswerKeyValidator.validate(key, ChallengeType.BUG_HUNTING, TEN_LINES))
                .containsExactly("type must be BUG_HUNTING", "a bug hunting key needs at least one bug");
        assertThat(AnswerKeyValidator.validate(key, ChallengeType.CODE_COMPLETION, null))
                .containsExactly("the source file " + AnswerKey.DEFAULT_SOURCE + " does not exist");
    }

    @Test
    void acceptsAValidCodeCompletionKey() {
        AnswerKey key = completionKey(options("cond", "i < n"), options("update", "a[i]"));

        assertThat(AnswerKeyValidator.validate(key, ChallengeType.CODE_COMPLETION, COMPLETION_SOURCE)).isEmpty();
    }

    @Test
    void acceptsAKeyWhoseBlanksAreAllWritten() {
        AnswerKey key = completionKey(
                new BlankEntry("cond", BlankKind.FREE_TEXT, null, "i < n", List.of("n > i")),
                new BlankEntry("update", BlankKind.FREE_TEXT, null, "a[i]", null));

        assertThat(AnswerKeyValidator.validate(key, ChallengeType.CODE_COMPLETION, COMPLETION_SOURCE)).isEmpty();
    }

    @Test
    void matchesMarkersAgainstTheKeyAndChecksEachBlank() {
        AnswerKey key = completionKey(
                options("cond", "i < n"),
                new BlankEntry("extra", BlankKind.OPTIONS, List.of("a", "a"), "z", null),
                new BlankEntry("free", BlankKind.FREE_TEXT, List.of(), null, List.of(" ")));

        assertThat(AnswerKeyValidator.validate(key, ChallengeType.CODE_COMPLETION, COMPLETION_SOURCE)).containsExactly(
                "every blank of a challenge must use the same kind",
                "blank extra needs at least 2 different options",
                "blank extra correct answer must be one of its options",
                "blank free needs its expected answer",
                "blank free has an empty accepted answer",
                "blank update is marked in the source but missing from the key",
                "blank extra is in the key but not marked in the source",
                "blank free is in the key but not marked in the source");
    }

    @Test
    void rejectsRepeatedMarkersRepeatedIdsAndAKeyWithoutBlanks() {
        String repeated = "/*@blank id=cond@*/ /*@blank id=cond@*/";
        AnswerKey key = completionKey(options("cond", "x"), options("cond", "x"));

        assertThat(AnswerKeyValidator.validate(key, ChallengeType.CODE_COMPLETION, repeated)).containsExactly(
                "every blank marker must appear only once in the source",
                "every blank needs a unique id");
        assertThat(AnswerKeyValidator.validate(completionKey(), ChallengeType.CODE_COMPLETION, "code"))
                .containsExactly("a code completion key needs at least one blank");
    }

    @Test
    void countsLinesIgnoringATrailingBreak() {
        assertThat(AnswerKeyValidator.lineCount(TEN_LINES)).isEqualTo(10);
        assertThat(AnswerKeyValidator.lineCount("a\r\nb")).isEqualTo(2);
        assertThat(AnswerKeyValidator.lineCount("")).isZero();
        assertThat(AnswerKeyValidator.lineCount(null)).isZero();
    }

    private static AnswerKey bugKey(BugEntry... bugs) {
        return new AnswerKey(ChallengeType.BUG_HUNTING, null, null, List.of(bugs), List.of());
    }

    private static AnswerKey completionKey(BlankEntry... blanks) {
        return new AnswerKey(ChallengeType.CODE_COMPLETION, ScoringMode.PROPORTIONAL, null, List.of(), List.of(blanks));
    }

    private static BlankEntry options(String id, String correct) {
        return new BlankEntry(id, BlankKind.OPTIONS, List.of(correct, correct + "!"), correct, null);
    }
}
