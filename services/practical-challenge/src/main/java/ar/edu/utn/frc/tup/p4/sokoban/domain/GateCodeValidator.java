package ar.edu.utn.frc.tup.p4.sokoban.domain;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Heuristic corrector of a gate snippet: every configured pattern must be found in the text (logical AND).
 *
 * <p>This is a deliberate stand-in, not a compiler: it never parses, compiles or runs the student code, so a
 * snippet that merely contains the expected tokens passes. That trade-off is a product decision for this casual
 * game, documented here as a known limitation and not as technical debt to resolve.
 *
 * <p>Patterns are written by the professor but the text comes from the student, so each evaluation runs under a
 * time budget; a pattern that exhausts it counts as not matched.
 */
@SuppressWarnings("PMD.CommentSize")
public final class GateCodeValidator {

    private GateCodeValidator() {
    }

    /**
     * Evaluates the checks of a gate against a snippet.
     * @param checks the gate requirements
     * @param code the snippet sent by the student, a {@code null} one is treated as empty
     * @param budget the maximum time the whole evaluation may take
     * @return the missing messages of the checks that did not match, empty when the gate is solved
     */
    public static List<String> failedMessages(List<GateCheck> checks, String code, Duration budget) {
        String text = code == null ? "" : code;
        long deadline = System.nanoTime() + budget.toNanos();
        List<String> failed = new ArrayList<>();
        for (GateCheck check : checks) {
            if (!matches(check.pattern(), text, deadline)) {
                failed.add(check.missingMessage());
            }
        }
        return failed;
    }

    private static boolean matches(String pattern, String text, long deadline) {
        try {
            return Pattern.compile(pattern).matcher(new BudgetedText(text, deadline)).find();
        } catch (BudgetExceededException exhausted) {
            return false;
        }
    }

    /** Thrown from inside the regex engine when the evaluation budget runs out. */
    private static final class BudgetExceededException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        BudgetExceededException() {
            super("The pattern evaluation budget was exhausted", null, false, false);
        }
    }

    /** Character source that aborts the regex engine once the deadline has passed. */
    private static final class BudgetedText implements CharSequence {
        /** The student snippet. */
        private final CharSequence text;

        /** The {@link System#nanoTime()} value after which reading fails. */
        private final long deadline;

        BudgetedText(CharSequence source, long limit) {
            this.text = source;
            this.deadline = limit;
        }

        @Override
        public int length() {
            return text.length();
        }

        @Override
        public char charAt(int index) {
            if (System.nanoTime() - deadline > 0) {
                throw new BudgetExceededException();
            }
            return text.charAt(index);
        }

        @Override
        public CharSequence subSequence(int start, int end) {
            return new BudgetedText(text.subSequence(start, end), deadline);
        }

        @Override
        public String toString() {
            return text.toString();
        }
    }
}
