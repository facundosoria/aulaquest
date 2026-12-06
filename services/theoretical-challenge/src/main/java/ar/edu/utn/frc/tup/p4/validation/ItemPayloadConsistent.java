package ar.edu.utn.frc.tup.p4.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * El {@code payload} y el {@code criterion} de un item son consistentes entre
 * si para el {@code type} declarado (HU12).
 *
 * <p>A nivel de clase porque las tres reglas dependen de mas de un campo a la
 * vez: no hay forma de expresarlas con una anotacion de campo. Ver
 * {@link ItemPayloadConsistentValidator}.</p>
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Constraint(validatedBy = ItemPayloadConsistentValidator.class)
public @interface ItemPayloadConsistent {

    /**
     * Mensaje por defecto, reemplazado siempre por la clave i18n del problema
     * puntual que encuentre el validador.
     *
     * @return el mensaje por defecto de la anotacion
     */
    String message() default "item.payload.inconsistent";

    /**
     * Grupos de validacion, sin uso en este contrato.
     *
     * @return los grupos de validacion
     */
    Class<?>[] groups() default {};

    /**
     * Metadata adicional del payload de Bean Validation, sin uso en este contrato.
     *
     * @return las clases de payload
     */
    Class<? extends Payload>[] payload() default {};
}
