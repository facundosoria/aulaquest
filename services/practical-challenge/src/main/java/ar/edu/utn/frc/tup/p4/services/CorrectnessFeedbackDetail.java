package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.DimensionEvidence;

import java.util.List;

/**
 * The sentence that tells a student what was measured behind the score of the correctness criterion: how many
 * tests passed and which of the visible ones failed.
 *
 * <p>It reads only the evidence as a student may read it ({@link DimensionEvidence#forStudent}), where a suite that
 * asked to hide its tests has already lost its case names and, when it asked for the score alone, its counts. So
 * the names it can print are the ones the correction view already shows the student, and a hidden test is never
 * named here. Both the number and the length of the names are bounded.
 */
@SuppressWarnings("PMD.CommentSize")
final class CorrectnessFeedbackDetail {

    /** Most failed tests named in the sentence. */
    static final int MAX_NAMES = 5;

    /** Longest test name kept, ellipsis included, so one name cannot fill the feedback. */
    static final int MAX_NAME_LENGTH = 80;

    /** Initial capacity of the sentence, enough for the counts and a few names. */
    private static final int DETAIL_CAPACITY = 512;

    /** Ellipsis that marks a shortened name, counted in {@link #MAX_NAME_LENGTH}. */
    private static final String ELLIPSIS = "...";

    private CorrectnessFeedbackDetail() {
    }

    /**
     * Builds the detail from the student view of the correctness evidence.
     * @param student the evidence already projected for a student, may be null
     * @return the sentence to append to the criterion feedback, starting with a space, or an empty string when
     *         the evidence has nothing a student may read
     */
    static String of(DimensionEvidence student) {
        if (student == null) {
            return "";
        }
        StringBuilder detail = new StringBuilder(DETAIL_CAPACITY);
        // Texto que lee el alumno: se arma acá, en español, en un único lugar.
        if (student.testsTotal() != null && student.testsTotal() > 0 && student.testsPassed() != null) {
            detail.append(" Pasaste ").append(student.testsPassed()).append(" de ").append(student.testsTotal())
                    .append(" tests.");
        }
        List<String> failed = student.failedCases() == null ? List.of() : student.failedCases().stream()
                .map(CorrectnessFeedbackDetail::clean).filter(name -> !name.isEmpty()).toList();
        if (!failed.isEmpty()) {
            detail.append(" Tests que fallaron: ").append(String.join(", ", failed.stream().limit(MAX_NAMES).toList()))
                    .append(failed.size() > MAX_NAMES ? " y " + (failed.size() - MAX_NAMES) + " más." : ".");
        }
        return detail.toString();
    }

    private static String clean(String name) {
        if (name == null) {
            return "";
        }
        String single = name.replaceAll("[\\x00-\\x1F\\x7F]", " ").trim();
        return single.length() > MAX_NAME_LENGTH
                ? single.substring(0, MAX_NAME_LENGTH - ELLIPSIS.length()) + ELLIPSIS
                : single;
    }
}
