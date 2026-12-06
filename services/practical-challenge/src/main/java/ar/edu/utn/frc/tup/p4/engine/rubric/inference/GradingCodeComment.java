package ar.edu.utn.frc.tup.p4.engine.rubric.inference;

/**
 * Untrusted explanatory feedback anchored to the request's frozen source, never a replacement suggestion.
 * These internal members are not an HTTP DTO. Structural validation does not establish factual or semantic safety.
 * @param criterionId original rubric criterion
 * @param path exact submitted relative path
 * @param startLine first line, one-based
 * @param endLine last line, inclusive
 * @param body explanation and learning guidance, not a supplied solution
 */
@SuppressWarnings("PMD.CommentSize")
public record GradingCodeComment(String criterionId, String path, int startLine, int endLine, String body) {

    @Override
    public String toString() {
        return "GradingCodeComment[startLine=" + startLine + ", endLine=" + endLine + "]";
    }
}
