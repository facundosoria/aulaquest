package ar.edu.utn.frc.tup.p4.inline.application;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.inline.domain.AnswerKey;
import ar.edu.utn.frc.tup.p4.inline.domain.AnswerKeyValidator;
import ar.edu.utn.frc.tup.p4.inline.domain.BlankEntry;
import ar.edu.utn.frc.tup.p4.inline.domain.BlankKind;
import ar.edu.utn.frc.tup.p4.inline.domain.BlankMarkers;
import ar.edu.utn.frc.tup.p4.inline.domain.LineRange;
import ar.edu.utn.frc.tup.p4.inline.web.dto.InlineAnswerPayload;
import ar.edu.utn.frc.tup.p4.inline.web.dto.InlineBlankView;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlLimits;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.IntSupplier;

/**
 * Rules about the answer of an inline attempt: how it is stored, which
 * answers fit the challenge, and how the blanks are shown to the student.
 */
@SuppressWarnings("PMD.CommentSize")
final class InlineAnswers {

    private InlineAnswers() {
    }

    /**
     * Reads the stored answer of an attempt.
     * @param attempt the attempt
     * @return its answer, empty before the first save
     */
    static InlineAnswerPayload stored(AttemptEntity attempt) {
        return attempt.getAnswerJson() == null ? InlineAnswerPayload.empty()
                : InlineJson.read(attempt.getAnswerJson(), InlineAnswerPayload.class);
    }

    /**
     * Checks that an answer fits the challenge: ranges inside the code, known
     * blanks and offered options.
     * @param key the answer key
     * @param source the code the student reads
     * @param answer the answer
     * @param maxWrittenAnswer supplies the longest written answer a blank accepts, read only when needed
     * @throws InvalidInlineAnswerException when the answer does not fit
     */
    static void validate(AnswerKey key, String source, InlineAnswerPayload answer,
            IntSupplier maxWrittenAnswer) {
        if (key.type() == ChallengeType.SQL_QUERY) {
            validateScript(answer.sql());
            return;
        }
        if (key.type() == ChallengeType.BUG_HUNTING) {
            int lines = AnswerKeyValidator.lineCount(source);
            for (LineRange range : answer.bugRanges()) {
                if (!range.isWellFormed() || range.to() > lines) {
                    throw new InvalidInlineAnswerException("The range " + range.label()
                            + " is outside the code (1-" + lines + ")");
                }
            }
            return;
        }
        Map<String, BlankEntry> blanks = new LinkedHashMap<>();
        key.blanks().forEach(blank -> blanks.put(blank.id(), blank));
        answer.blanks().forEach((blankId, value) -> {
            BlankEntry blank = blanks.get(blankId);
            if (blank == null) {
                throw new InvalidInlineAnswerException("The blank " + blankId + " does not exist");
            }
            validateBlankAnswer(blank, value, maxWrittenAnswer);
        });
    }

    // Only the size is checked while the student types: a script that is not valid yet is a draft.
    private static void validateScript(String script) {
        int longest = SqlLimits.student().maxScriptChars();
        if (script != null && script.length() > longest) {
            throw new InvalidInlineAnswerException("The script is longer than " + longest + " characters");
        }
    }

    private static void validateBlankAnswer(BlankEntry blank, String value, IntSupplier maxWrittenAnswer) {
        if (blank.kind() == BlankKind.FREE_TEXT) {
            if (value != null) {
                int limit = maxWrittenAnswer.getAsInt();
                if (value.length() > limit) {
                    throw new InvalidInlineAnswerException("The answer of blank " + blank.id()
                            + " is longer than " + limit + " characters");
                }
            }
        } else if (!blank.options().contains(value)) {
            throw new InvalidInlineAnswerException("The blank " + blank.id() + " does not offer that option");
        }
    }

    /**
     * Builds the blanks the student sees: numbered as in the code and with
     * their options in an order fixed for the attempt.
     * @param key the answer key
     * @param source the code with its blank markers
     * @param attemptId the attempt, which seeds the order of the options
     * @return the blanks, without their correct answer
     */
    @SuppressWarnings("PMD.AvoidInstantiatingObjectsInLoops")
    static List<InlineBlankView> blankViews(AnswerKey key, String source, String attemptId) {
        Map<String, Integer> numbers = BlankMarkers.numbers(source);
        List<InlineBlankView> views = new ArrayList<>();
        for (BlankEntry blank : key.blanks()) {
            // A written answer shows no options: they would give the answer away.
            List<String> options = blank.kind() == BlankKind.FREE_TEXT ? new ArrayList<>()
                    : new ArrayList<>(blank.options());
            Collections.shuffle(options, new Random((attemptId + ":" + blank.id()).hashCode()));
            views.add(new InlineBlankView(blank.id(), numbers.getOrDefault(blank.id(), 0), blank.kind(),
                    options));
        }
        views.sort(Comparator.comparingInt(InlineBlankView::number));
        return views;
    }
}
