package ar.edu.utn.frc.tup.p4.models;

import java.math.BigDecimal;
import java.util.List;

/**
 * El resultado de corregir una entrega (HU32): la nota y el detalle por pregunta.
 *
 * <p>No lleva aprobado: el umbral lo conoce el G09, que recibe la nota y decide.</p>
 *
 * @param grade la nota, de 0 a 100 con 2 decimales (CI-69), o null si quedan preguntas pendientes
 * @param items una entrada por pregunta del contenido, en el orden del contenido
 */
public record GradingResult(BigDecimal grade, List<ItemScore> items) {

    /**
     * Lo que valia y lo que obtuvo una pregunta.
     *
     * @param contentItemId la fila de {@code content_items} corregida
     * @param assigned      cuanto valia la pregunta en el contenido
     * @param obtained      cuanto obtuvo el alumno, o null si requiere correccion manual
     */
    public record ItemScore(Long contentItemId, BigDecimal assigned, BigDecimal obtained) {
    }
}
