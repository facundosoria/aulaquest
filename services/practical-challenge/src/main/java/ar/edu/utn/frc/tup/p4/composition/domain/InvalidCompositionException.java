package ar.edu.utn.frc.tup.p4.composition.domain;

import java.util.List;

/** A composition document that cannot be used; it carries every reason found. */
@SuppressWarnings("PMD.CommentSize")
public class InvalidCompositionException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** The reasons, never empty. */
    private final transient List<CompositionDiagnostic> diagnostics;

    /**
     * Creates the exception.
     * @param found the reasons
     */
    public InvalidCompositionException(List<CompositionDiagnostic> found) {
        super(found.isEmpty() ? "invalid composition" : found.get(0).code() + ": " + found.get(0).message());
        this.diagnostics = List.copyOf(found);
    }

    /**
     * The reasons the document is not valid.
     * @return an immutable list
     */
    public List<CompositionDiagnostic> getDiagnostics() {
        return diagnostics;
    }
}
