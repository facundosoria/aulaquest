package ar.edu.utn.frc.tup.p4.validation;

import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.PayloadViolation;
import tools.jackson.databind.JsonNode;

import java.util.List;

/**
 * Sabe validar el {@code payload} y el {@code criterion} de un unico
 * {@link ItemType} (HU12).
 *
 * <p>Una implementacion por tipo, registrada como {@code @Component}: agregar
 * un tipo nuevo es agregar una clase nueva bajo {@code validation.impl}, sin
 * tocar {@code ItemPayloadConsistentValidator} ni las demas implementaciones.</p>
 */
public interface PayloadValidator {

    /**
     * El tipo de pregunta que esta implementacion sabe validar.
     *
     * @return el {@link ItemType} soportado
     */
    ItemType supportedType();

    /**
     * Si el tipo exige un {@code criterion}. Lo exigen todos los autocorregibles,
     * porque sin clave no hay con que corregir; la respuesta abierta no (HU13, CA3).
     *
     * @return {@code true} salvo que el tipo lo declare opcional
     */
    default boolean criterionRequired() {
        return true;
    }

    /**
     * Valida que el {@code criterion} sea una clave de correccion valida para
     * el {@code payload} dado.
     *
     * @param payload  lo que ve el alumno
     * @param criterion la clave de correccion; nunca {@code null} si
     *                  {@link #criterionRequired()} es {@code true}
     * @return los problemas encontrados, vacio si el par es valido
     */
    List<PayloadViolation> validate(JsonNode payload, JsonNode criterion);
}
