package ar.edu.utn.frc.tup.p4.workspace.domain.exception;

/**
 * Thrown when the provider cut the listing of a tree because it is too large. A partial listing is never returned:
 * whoever inspects the tree must know it did not see all of it.
 */
@SuppressWarnings("PMD.CommentSize")
public class GitTreeTruncatedException extends ChallengeTemplateNotReadyException {

    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     * @param message what was being listed
     */
    public GitTreeTruncatedException(String message) {
        super(message);
    }
}
