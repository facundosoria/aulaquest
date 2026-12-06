package ar.edu.utn.frc.tup.p4.vpcr.diff;

/** A line in a hunk; line numbers are one-based and null when absent on a side.
 * @param type line kind
 * @param content line content
 * @param oldLine original line number
 * @param newLine modified line number
 * @param noNewlineAtEndOfFile whether the file lacks a final newline
 */
public record DiffLine(DiffLineType type, String content, Integer oldLine, Integer newLine,
                       boolean noNewlineAtEndOfFile) {
    /** Creates a line with a trailing newline by default.
     * @param lineType line kind
     * @param lineContent line content
     * @param originalLine original line number
     * @param modifiedLine modified line number
     */
    public DiffLine(DiffLineType lineType, String lineContent, Integer originalLine, Integer modifiedLine) {
        this(lineType, lineContent, originalLine, modifiedLine, false);
    }
}
