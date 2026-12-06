package ar.edu.utn.frc.tup.p4.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Penalizaciones (2026-11-12) - Las penalizaciones de un conjunto guardado cumplen las mismas reglas que las de la
 * pregunta. Ver {@link SavedPenaltySetPenaltiesValidator}.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Constraint(validatedBy = SavedPenaltySetPenaltiesValidator.class)
public @interface SavedPenaltySetPenalties {

    /**
     * Mensaje por defecto, reemplazado siempre por el codigo del problema puntual.
     *
     * @return el mensaje por defecto
     */
    String message() default "library.penalty_set.penalties_invalid";

    /**
     * Grupos de validacion, sin uso en este contrato.
     *
     * @return los grupos
     */
    Class<?>[] groups() default {};

    /**
     * Metadata adicional de Bean Validation, sin uso en este contrato.
     *
     * @return las clases de payload
     */
    Class<? extends Payload>[] payload() default {};
}
