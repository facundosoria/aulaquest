package ar.edu.utn.frc.tup.p4.models;

import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * El sorteo de una pregunta calculada en un intento (HU38, #3072): lo que vio el alumno
 * y lo que usa la correccion.
 *
 * @param deliveryId     el intento
 * @param itemVersionId  la version de la pregunta
 * @param variableValues el valor sorteado de cada variable, por nombre
 * @param options        las opciones mezcladas de una opcion multiple, o {@code null}
 *                       en las variantes de respuesta libre
 */
public record CalculatedDrawResult(
        UUID deliveryId,
        Long itemVersionId,
        Map<String, BigDecimal> variableValues,
        List<BigDecimal> options
) {

    /**
     * Escribe los valores de las variables y las opciones (si existen) en el nodo destino.
     *
     * @param target el objeto JSON donde se agregan {@code values} y {@code options}
     */
    public void writeInto(final ObjectNode target) {
        final ObjectNode valuesNode = target.putObject("values");
        variableValues.forEach(valuesNode::put);
        if (options != null) {
            final ArrayNode optionsArray = target.putArray("options");
            options.forEach(optionsArray::add);
        }
    }
}
