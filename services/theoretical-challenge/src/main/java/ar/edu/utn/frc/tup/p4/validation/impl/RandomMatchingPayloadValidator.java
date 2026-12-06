package ar.edu.utn.frc.tup.p4.validation.impl;

import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.PayloadViolation;
import ar.edu.utn.frc.tup.p4.validation.PayloadValidator;
import tools.jackson.databind.JsonNode;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Rechaza siempre el alta directa de emparejamiento aleatorio (HU37).
 *
 * <p>{@link ItemType#RANDOM_MATCHING} no tiene un {@code criterion} que un
 * profesor pueda escribir: lo arma
 * {@code ar.edu.utn.frc.tup.p4.services.RandomMatchingGenerator} a partir del
 * banco de preguntas de respuesta corta del propio profesor. Este validador
 * existe solo para que {@code ItemPayloadConsistentValidator} no falle al
 * arrancar (exige un {@link PayloadValidator} por cada {@link ItemType}), y
 * deja un mensaje explicito si alguien intenta crearlo via
 * {@code POST /teoricos/items} en vez de generarlo.</p>
 */
// Sin estado: el constructor que pide AtLeastOneConstructor lo marca
// UnnecessaryConstructor, y las dos reglas estan activas.
@SuppressWarnings("PMD.AtLeastOneConstructor")
@Component
public class RandomMatchingPayloadValidator implements PayloadValidator {

    /**
     * El tipo que valida esta clase.
     *
     * @return {@link ItemType#RANDOM_MATCHING}
     */
    @Override
    public ItemType supportedType() {
        return ItemType.RANDOM_MATCHING;
    }

    /**
     * Rechaza cualquier intento de alta directa, sin mirar el payload ni el criterion.
     *
     * @param payload  ignorado
     * @param criterion ignorado
     * @return siempre una unica violacion sobre {@code type}
     */
    @Override
    public List<PayloadViolation> validate(final JsonNode payload, final JsonNode criterion) {
        return List.of(new PayloadViolation("type", "item.type.random_matching.generated_not_authored"));
    }
}
