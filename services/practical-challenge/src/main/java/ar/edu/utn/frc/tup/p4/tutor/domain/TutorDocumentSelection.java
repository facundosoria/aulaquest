package ar.edu.utn.frc.tup.p4.tutor.domain;

import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorDocumentSelectionInvalidException;

import java.util.List;

/**
 * Rules of the optional {@code document_ids} selection of a tutor message.
 */
// Supresión puntual: contrato de dominio, sin cambiar la conducta.
@SuppressWarnings("PMD.CommentSize")
public final class TutorDocumentSelection {

    /** Maximum number of documents the tutor contract accepts in one message. */
    public static final int MAX_DOCUMENTS = 100;

    /** Maximum length of one document id, so one message cannot carry an unbounded payload. */
    public static final int MAX_DOCUMENT_ID_LENGTH = 128;

    private TutorDocumentSelection() {
    }

    /**
     * Checks a selection before any provider call: absent means the whole scope.
     * @param documentIds selection, or null when the learner picked nothing
     * @return the same selection
     * @throws TutorDocumentSelectionInvalidException when it is unusable
     */
    public static List<String> require(List<String> documentIds) {
        if (documentIds == null) {
            return List.of();
        }
        boolean unusable = documentIds.isEmpty() || documentIds.size() > MAX_DOCUMENTS
                || documentIds.stream().anyMatch(id -> id == null || id.isBlank()
                        || id.length() > MAX_DOCUMENT_ID_LENGTH);
        if (unusable) {
            throw new TutorDocumentSelectionInvalidException("The material selection must hold between 1 and "
                    + MAX_DOCUMENTS + " document ids of at most " + MAX_DOCUMENT_ID_LENGTH + " characters");
        }
        return List.copyOf(documentIds);
    }
}
