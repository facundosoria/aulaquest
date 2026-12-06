package ar.edu.utn.frc.tup.p4.inline.domain;

import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlKeyValidator;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Checks that an answer key matches the challenge type and the source it
 * describes. It returns every problem found, so the professor can fix them
 * all at once.
 */

public final class AnswerKeyValidator {

    /**
     * Fewest options an options blank may offer.
     */
    private static final int MIN_OPTIONS = 2;

    /**
     * Prefix of every problem about one bug.
     */
    private static final String BUG = "bug ";

    /**
     * Prefix of every problem about one blank.
     */
    private static final String BLANK = "blank ";

    private AnswerKeyValidator() {
    }

    /**
     * Validates an answer key.
     * @param key the parsed answer key
     * @param expected the type of the challenge the key belongs to
     * @param source the content of the source file the key names, null if absent
     * @return the problems found, empty when the key is valid
     */
    public static List<String> validate(AnswerKey key, ChallengeType expected, String source) {
        List<String> problems = new ArrayList<>();
        if (key.type() != expected) {
            problems.add("type must be " + expected);
        }
        if (expected == ChallengeType.SQL_QUERY) {
            // The starter text of the editor is optional: there is no source file to match.
            problems.addAll(SqlKeyValidator.validate(key.sql()));
            return problems;
        }
        if (source == null) {
            problems.add("the source file " + key.source() + " does not exist");
            return problems;
        }
        if (expected == ChallengeType.BUG_HUNTING) {
            validateBugs(key.bugs(), lineCount(source), problems);
        } else if (expected == ChallengeType.CODE_COMPLETION) {
            validateBlanks(key.blanks(), source, problems);
        }
        return problems;
    }

    /**
     * Counts the lines of a source; a trailing line break does not open a
     * new line.
     * @param source the source code
     * @return the number of lines
     */
    public static int lineCount(String source) {
        if (source == null || source.isEmpty()) {
            return 0;
        }
        String normalized = source.replace("\r\n", "\n");
        int lines = normalized.split("\n", -1).length;
        return normalized.endsWith("\n") ? lines - 1 : lines;
    }

    private static void validateBugs(List<BugEntry> bugs, int lines, List<String> problems) {
        if (bugs.isEmpty()) {
            problems.add("a bug hunting key needs at least one bug");
        }
        Set<String> ids = new HashSet<>();
        List<BugEntry> valid = new ArrayList<>();
        for (BugEntry bug : bugs) {
            if (bug.id() == null || bug.id().isBlank() || !ids.add(bug.id())) {
                problems.add("every bug needs a unique id");
            }
            LineRange range = bug.lines();
            if (range.isWellFormed() && range.to() <= lines) {
                valid.add(bug);
            } else {
                problems.add(BUG + bug.id() + " lines " + range.label() + " are outside the source (1-" + lines + ")");
            }
        }
        reportOverlaps(valid, problems);
    }

    private static void reportOverlaps(List<BugEntry> bugs, List<String> problems) {
        for (int first = 0; first < bugs.size(); first++) {
            for (int second = first + 1; second < bugs.size(); second++) {
                if (bugs.get(first).lines().overlaps(bugs.get(second).lines())) {
                    problems.add(BUG + bugs.get(first).id() + " overlaps " + BUG + bugs.get(second).id());
                }
            }
        }
    }

    private static void validateBlanks(List<BlankEntry> blanks, String source, List<String> problems) {
        if (blanks.isEmpty()) {
            problems.add("a code completion key needs at least one blank");
        }
        if (blanks.stream().anyMatch(blank -> blank.kind() != blanks.get(0).kind())) {
            problems.add("every blank of a challenge must use the same kind");
        }
        List<String> markers = BlankMarkers.ids(source);
        Set<String> markerIds = new LinkedHashSet<>(markers);
        if (markerIds.size() != markers.size()) {
            problems.add("every blank marker must appear only once in the source");
        }
        Set<String> keyIds = new LinkedHashSet<>();
        for (BlankEntry blank : blanks) {
            if (blank.id() == null || blank.id().isBlank() || !keyIds.add(blank.id())) {
                problems.add("every blank needs a unique id");
            }
            validateBlank(blank, problems);
        }
        for (String marker : markerIds) {
            if (!keyIds.contains(marker)) {
                problems.add(BLANK + marker + " is marked in the source but missing from the key");
            }
        }
        for (String id : keyIds) {
            if (!markerIds.contains(id)) {
                problems.add(BLANK + id + " is in the key but not marked in the source");
            }
        }
    }

    private static void validateBlank(BlankEntry blank, List<String> problems) {
        if (blank.kind() == BlankKind.FREE_TEXT) {
            if (blank.correct() == null || blank.correct().isBlank()) {
                problems.add(BLANK + blank.id() + " needs its expected answer");
            }
            if (blank.accepted().stream().anyMatch(text -> text == null || text.isBlank())) {
                problems.add(BLANK + blank.id() + " has an empty accepted answer");
            }
            return;
        }
        Set<String> distinct = new HashSet<>(blank.options());
        if (distinct.size() < MIN_OPTIONS || distinct.size() != blank.options().size() || distinct.contains(null)) {
            problems.add(BLANK + blank.id() + " needs at least " + MIN_OPTIONS + " different options");
        }
        if (blank.correct() == null || !blank.options().contains(blank.correct())) {
            problems.add(BLANK + blank.id() + " correct answer must be one of its options");
        }
    }
}
