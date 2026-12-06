package ar.edu.utn.frc.tup.p4.inline.application;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.inline.domain.AnswerKey;
import ar.edu.utn.frc.tup.p4.inline.domain.AnswerKeyValidator;
import ar.edu.utn.frc.tup.p4.inline.domain.BlankEntry;
import ar.edu.utn.frc.tup.p4.inline.domain.BlankMarkers;
import ar.edu.utn.frc.tup.p4.inline.domain.BugEntry;
import ar.edu.utn.frc.tup.p4.inline.domain.InlineGrader;
import ar.edu.utn.frc.tup.p4.inline.domain.LineRange;
import ar.edu.utn.frc.tup.p4.inline.domain.ScoringMode;
import ar.edu.utn.frc.tup.p4.inline.web.dto.InlineAnswerPayload;
import ar.edu.utn.frc.tup.p4.inline.web.dto.InlineReviewResponse;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Builds the teacher review of an inline attempt: the answer of the student
 * next to the answer key, judged with the same rules as the grade.
 */
// Supresión puntual: contrato de dominio, sin cambiar la conducta.
@SuppressWarnings("PMD.CommentSize")
final class InlineReviews {

    private InlineReviews() {
    }

    /**
     * Builds the review of an attempt.
     * @param attempt the attempt
     * @param source the code of its grading version, with its blank markers
     * @param key the answer key of that version
     * @param answer the answer of the student
     * @return the review, with the answer key
     */
    static InlineReviewResponse of(AttemptEntity attempt, String source, AnswerKey key,
            InlineAnswerPayload answer) {
        boolean completion = key.type() == ChallengeType.CODE_COMPLETION;
        boolean bugHunting = key.type() == ChallengeType.BUG_HUNTING;
        // Bug hunting ignores the scoring mode of the key: its single verdict is all or nothing.
        return new InlineReviewResponse(attempt.getId(), key.type(), attempt.getStatus().name(),
                attempt.getSubmissionDatetime(), attempt.getInlineQuality(),
                bugHunting ? ScoringMode.ALL_OR_NOTHING : key.scoringMode(),
                completion ? BlankMarkers.render(source) : source,
                AnswerKeyValidator.lineCount(source),
                bugHunting ? markedRanges(key.bugs(), answer.bugRanges()) : List.of(),
                bugHunting ? bugs(key.bugs()) : List.of(),
                completion ? blanks(key.blanks(), source, answer.blanks()) : List.of(),
                key.type() == ChallengeType.SQL_QUERY ? answer.sql() : null);
    }

    // A marked range is right only when it is exactly the range of a bug, as the all-or-nothing grade reads it.
    private static List<InlineReviewResponse.MarkedRange> markedRanges(List<BugEntry> bugs,
            List<LineRange> marked) {
        Set<LineRange> expected = bugs.stream().map(BugEntry::lines).collect(Collectors.toSet());
        return marked.stream()
                .distinct()
                .sorted(Comparator.comparingInt(LineRange::from).thenComparingInt(LineRange::to))
                .map(range -> new InlineReviewResponse.MarkedRange(range.from(), range.to(),
                        expected.contains(range)))
                .toList();
    }

    private static List<InlineReviewResponse.Bug> bugs(List<BugEntry> bugs) {
        return bugs.stream()
                .sorted(Comparator.comparingInt((BugEntry bug) -> bug.lines().from())
                        .thenComparingInt(bug -> bug.lines().to()))
                .map(bug -> new InlineReviewResponse.Bug(bug.id(), bug.lines(), bug.description()))
                .toList();
    }

    private static List<InlineReviewResponse.Blank> blanks(List<BlankEntry> blanks, String source,
            Map<String, String> answers) {
        Map<String, Integer> numbers = BlankMarkers.numbers(source);
        return blanks.stream()
                .map(blank -> {
                    String given = answers.get(blank.id());
                    return new InlineReviewResponse.Blank(blank.id(), numbers.getOrDefault(blank.id(), 0),
                            blank.kind(), given, InlineGrader.blankCorrect(blank, given), blank.correct(),
                            blank.accepted());
                })
                .sorted(Comparator.comparingInt(InlineReviewResponse.Blank::number))
                .toList();
    }
}
