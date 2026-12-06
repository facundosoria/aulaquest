package ar.edu.utn.frc.tup.p4.models;

/**
 * Un problema puntual entre el {@code payload} y el {@code criterion} de una
 * pregunta autocorregible (HU12).
 *
 * <p>No conoce nada de Bean Validation a propósito: quien la produce
 * ({@code PayloadValidator}) no depende de {@code jakarta.validation}, y quien
 * la traduce a una {@code ConstraintViolation} es
 * {@code ItemPayloadConsistentValidator}, el único punto que sabe de esa API.</p>
 *
 * @param field      el campo exacto que falla, relativo al body del request
 *                   (por ejemplo {@code payload.options} o {@code criterion.pairs})
 * @param messageKey la clave i18n del error, sin traducir: el front (que no es
 *                   nuestro) la resuelve a su propio idioma
 */
public record PayloadViolation(String field, String messageKey) {
}
