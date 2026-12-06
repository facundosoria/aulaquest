package ar.edu.utn.frc.tup.p4.grading;

import ar.edu.utn.frc.tup.p4.models.ItemType;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;

/**
 * Sabe corregir la respuesta de un unico {@link ItemType} contra su clave (HU32).
 *
 * <p>Es una funcion pura de {@code (criterion, response)}: no sabe de puntos, de
 * evaluaciones ni de base de datos. Los puntos se calculan afuera, en
 * {@code GradingService}. Asi el corrector no cambia salga como salga el acuerdo con
 * el G09 sobre quien nos pasa las respuestas.</p>
 *
 * <p>Una implementacion por tipo, registrada como {@code @Component} bajo
 * {@code grading.impl}, igual que los {@code PayloadValidator} de HU12: sumar un tipo
 * es agregar una clase, y el servicio no arranca si a algun tipo le falta la suya.</p>
 */
public interface Corrector {

    /**
     * El tipo de pregunta que esta implementacion sabe corregir.
     *
     * @return el {@link ItemType} soportado
     */
    ItemType supportedType();

    /**
     * Que parte de la pregunta acerto el alumno.
     *
     * <p>Nunca lanza por una respuesta ausente o mal formada: devuelve cero
     * (HU32-CA8), para que una pregunta rota no impida corregir el resto.</p>
     *
     * @param criterion la clave de correccion, ya validada al cargar la pregunta (HU12)
     * @param response  la respuesta del alumno tal como la guardo el borrador, o un
     *                  nodo ausente/{@code null} si no respondio
     * @return la fraccion acertada, de 0 a 1; negativa, hasta -1, solo cuando la
     *         clave trae una penalizacion ({@code scoring.floor}, ver
     *         {@link ScoringRule}) y el alumno contesto mal
     */
    BigDecimal score(JsonNode criterion, JsonNode response);
}
