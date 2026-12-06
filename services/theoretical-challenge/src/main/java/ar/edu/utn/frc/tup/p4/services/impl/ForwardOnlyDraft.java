package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import tools.jackson.databind.JsonNode;

import java.util.List;

/**
 * HU74 - Hace cumplir {@code FORWARD_ONLY} sobre un borrador: una respuesta ya dada no se
 * puede cambiar ni borrar, aunque sí responder preguntas que todavía no tienen respuesta.
 *
 * <p>La regla vive en el back y no en el front: el front no la puede saltear con un pedido a
 * mano, y el alumno no depende de que el cliente se porte bien. Compara las respuestas ya
 * normalizadas, las guardadas y las que llegan, con el mismo formato de {@link DraftAnswers}.</p>
 */
final class ForwardOnlyDraft {

    /** El campo y la clave i18n del 409 de HU74: el front busca el error por ese nombre y traduce la clave. */
    static final String ALREADY_ANSWERED = "answers: attempt.navigation.forward_only";

    private ForwardOnlyDraft() {
    }

    /**
     * Lanza 409 si el pedido cambia, o deja fuera, una respuesta que ya estaba guardada.
     *
     * @param stored   las respuestas guardadas en el borrador
     * @param incoming las respuestas que llegan a guardarse
     */
    static void requireKept(final List<DraftAnswers.StoredAnswer> stored,
                            final List<DraftAnswers.StoredAnswer> incoming) {
        for (final DraftAnswers.StoredAnswer previous : stored) {
            final JsonNode given = previous.response();
            if (given == null || given.isNull()) {
                continue;
            }
            final JsonNode same = answerTo(incoming, previous.itemVersionId());
            if (same == null || !given.equals(same)) {
                throw new TheoryException(TheoryErrorCode.THEORY_ATTEMPT_FORWARD_ONLY, ALREADY_ANSWERED);
            }
        }
    }

    private static JsonNode answerTo(final List<DraftAnswers.StoredAnswer> incoming, final Long itemVersionId) {
        return incoming.stream()
                .filter(answer -> itemVersionId.equals(answer.itemVersionId()))
                .map(DraftAnswers.StoredAnswer::response)
                .findFirst()
                .orElse(null);
    }
}
