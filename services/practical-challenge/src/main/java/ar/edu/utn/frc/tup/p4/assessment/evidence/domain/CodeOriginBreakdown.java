package ar.edu.utn.frc.tup.p4.assessment.evidence.domain;

/**
 * Where the lines of an attempt came from, as the evidence can tell. It says how the lines appeared, not who is
 * responsible for them.
 *
 * @param humanLines lines that appeared as typing
 * @param agentAppliedLines lines of agent edits the student kept as they were
 * @param agentAppliedThenEditedLines lines of agent edits the student changed afterwards
 * @param aiPastedLines lines pasted next to code the AI returned
 * @param unknownLines lines the evidence cannot place: outside text, unexplained blocks and agent edits it could not
 *                     follow
 */
@SuppressWarnings("PMD.CommentSize")
public record CodeOriginBreakdown(long humanLines, long agentAppliedLines, long agentAppliedThenEditedLines,
        long aiPastedLines, long unknownLines) {

    /** A breakdown with no lines. */
    public static final CodeOriginBreakdown EMPTY = new CodeOriginBreakdown(0, 0, 0, 0, 0);
}
