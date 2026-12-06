package ar.edu.utn.frc.tup.p4.configs;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Cuanto puede ocupar un borrador del creador de desafios teoricos.
 *
 * <p>Va aparte de {@link DraftLimits} (el borrador del alumno) para que mover uno no mueva el otro. Entra por
 * {@code app.quiz-drafts.*} y se valida al arrancar.</p>
 *
 * @param maxChars largo maximo del borrador entero, serializado
 */
@ConfigurationProperties(prefix = "app.quiz-drafts")
public record QuizDraftLimits(int maxChars) {

    /**
     * Valida el limite.
     *
     * @param maxChars largo maximo del borrador
     * @throws IllegalArgumentException si no es positivo
     */
    public QuizDraftLimits {
        if (maxChars <= 0) {
            throw new IllegalArgumentException("app.quiz-drafts.max-chars tiene que ser positivo");
        }
    }
}
