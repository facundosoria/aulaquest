package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.ContentItemEntity;
import ar.edu.utn.frc.tup.p4.models.CalculatedDrawResult;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import tools.jackson.databind.JsonNode;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * El sorteo de las variables de las preguntas calculadas de un intento, guardado para
 * que la correccion use exactamente los valores que vio el alumno (HU38, #3072, #3100).
 *
 * <p>Se sortea al abrir el intento ({@link #drawAll}), para que toda pregunta calculada
 * tenga su sorteo antes de que el alumno la vea o de que el intento se cierre, aunque
 * el alumno nunca lo lea (un vencimiento de HU66). Un sorteo guardado no se vuelve a
 * sortear nunca.</p>
 */
public interface CalculatedDrawService {

    /**
     * Sortea todas las preguntas calculadas de un intento recien abierto.
     *
     * <p>Corre en la transaccion que abre el intento: si una formula no se puede sortear,
     * el intento no queda abierto a medias.</p>
     *
     * @param deliveryId el intento que se acaba de abrir
     * @param questions  las preguntas que recibe: todas las del contenido o, con bolsa de
     *                   preguntas, las que le tocaron
     * @throws IllegalStateException si una formula no da un numero con ningun sorteo
     */
    void drawAll(UUID deliveryId, List<ContentItemEntity> questions);

    /**
     * El sorteo de una pregunta, sorteandola si todavia no lo estaba.
     *
     * <p>Si dos pedidos la sortean a la vez, gana el primero que se guarda y los dos
     * devuelven ese: nunca queda un sorteo distinto del que vio el alumno.</p>
     *
     * @param deliveryId    el intento
     * @param itemVersionId la version de la pregunta
     * @param type          su tipo, para saber si lleva opciones
     * @param payload       declara las variables
     * @param criterion     trae la formula
     * @return el sorteo guardado
     * @throws IllegalStateException si la formula no da un numero con ningun sorteo
     */
    CalculatedDrawResult drawOrGet(UUID deliveryId, Long itemVersionId, ItemType type,
                                   JsonNode payload, JsonNode criterion);

    /**
     * El sorteo ya guardado, sin sortear (lo que necesita la correccion, #3100).
     *
     * @param deliveryId    el intento
     * @param itemVersionId la version de la pregunta
     * @return el sorteo, o vacio si no existe
     */
    Optional<CalculatedDrawResult> find(UUID deliveryId, Long itemVersionId);
}
