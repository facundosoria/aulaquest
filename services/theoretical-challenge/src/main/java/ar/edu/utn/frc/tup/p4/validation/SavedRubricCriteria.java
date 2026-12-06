package ar.edu.utn.frc.tup.p4.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * D24 T-R4 - Los criterios de una rubrica guardada cumplen las mismas reglas que los de la pregunta. A nivel de
 * clase porque el tope de texto cuenta tambien la instruccion general. Ver {@link SavedRubricCriteriaValidator}.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Constraint(validatedBy = SavedRubricCriteriaValidator.class)
public @interface SavedRubricCriteria {

    /**
     * Mensaje por defecto, reemplazado siempre por el codigo del problema puntual.
     *
     * @return el mensaje por defecto
     */
    String message() default "library.rubric.criteria_invalid";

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
