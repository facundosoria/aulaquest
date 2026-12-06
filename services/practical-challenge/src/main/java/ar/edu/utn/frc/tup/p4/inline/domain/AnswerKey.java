package ar.edu.utn.frc.tup.p4.inline.domain;

import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlAnswerKey;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * The answer key of an inline challenge; students never receive it.
 * @param type the challenge type the key is written for
 * @param scoringMode how items add up: blanks for code completion, datasets for SQL
 * @param source the repository path of the code shown to the student
 * @param bugs the bugs of a bug hunting challenge
 * @param blanks the blanks of a code completion challenge
 * @param sql the exercise of an SQL challenge, null for the other types
 */
@SuppressWarnings({"PMD.UnusedAssignment", "PMD.CommentSize"})
public record AnswerKey(
        @JsonProperty("type") ChallengeType type,
        @JsonProperty("scoring_mode") ScoringMode scoringMode,
        @JsonProperty("source") String source,
        @JsonProperty("bugs") List<BugEntry> bugs,
        @JsonProperty("blanks") List<BlankEntry> blanks,
        @JsonProperty("sql") SqlAnswerKey sql) {

    /**
     * Repository path of the answer key, on the hidden {@code tests} branch.
     */
    public static final String PATH = "tests/answer-key.yml";

    /**
     * Source shown to the student of a Java challenge when the key names none;
     * the parser takes the main source of the challenge language instead.
     */
    public static final String DEFAULT_SOURCE = "src/main/java/ar/edu/utn/Main.java";

    /**
     * Creates the key with immutable copies of its lists and its defaults.
     * @param type the challenge type
     * @param scoringMode how items add up
     * @param source the path of the code shown to the student
     * @param bugs the bugs
     * @param blanks the blanks
     * @param sql the SQL exercise, null for the other types
     */
    public AnswerKey {
        scoringMode = scoringMode == null ? ScoringMode.ALL_OR_NOTHING : scoringMode;
        source = source == null || source.isBlank() ? DEFAULT_SOURCE : source;
        bugs = bugs == null ? List.of() : List.copyOf(bugs);
        blanks = blanks == null ? List.of() : List.copyOf(blanks);
    }

    /**
     * Creates a key that is not for an SQL challenge.
     * @param initialType the challenge type
     * @param initialMode how items add up
     * @param initialSource the path of the code shown to the student
     * @param initialBugs the bugs
     * @param initialBlanks the blanks
     */
    public AnswerKey(ChallengeType initialType, ScoringMode initialMode, String initialSource,
            List<BugEntry> initialBugs, List<BlankEntry> initialBlanks) {
        this(initialType, initialMode, initialSource, initialBugs, initialBlanks, null);
    }
    }
