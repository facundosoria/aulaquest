package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.EvaluationItemEntity;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/**
 * HU33/HU54 - La nota de una evaluacion a partir de su detalle por pregunta.
 *
 * <p>Es la unica cuenta de la nota: la usan la correccion manual (HU33, HU34) y el recalculo de HU53,
 * asi un mismo detalle siempre da la misma nota. Suma los puntajes, incluso los negativos de una
 * penalizacion, y deja el total entre 0 y 100 con 2 decimales (CI-69).</p>
 *
 * <p>Contrato G04-Motor v0.4, §4.3: un puntaje manual que quedo por encima del maximo de su pregunta
 * (porque cambio la ponderacion) se informa pero no se toca. Hoy ningun flujo lo rechaza: la ponderacion
 * no cambia hasta HU53, y el recalculo de HU53 es quien debe no confirmar una combinacion incompatible.</p>
 */
// Sin estado: el constructor que pide AtLeastOneConstructor lo marca
// UnnecessaryConstructor, y las dos reglas estan activas.
@SuppressWarnings("PMD.AtLeastOneConstructor")
@Component
public class GradeConsolidator {

    /** Limite superior de la nota consolidada (CI-69). Lo comparten las dos clases de la nota. */
    public static final BigDecimal MAX_GRADE = new BigDecimal("100.00");

    /** Dos decimales para la nota consolidada (CI-69). Lo comparten las dos clases de la nota. */
    public static final int GRADE_SCALE = 2;

    /**
     * Consolida el detalle de una evaluacion.
     *
     * @param items el detalle por pregunta
     * @return el total, o {@code null} si queda alguna pregunta sin puntaje, y las preguntas incompatibles
     */
    public Consolidation consolidate(final List<EvaluationItemEntity> items) {
        final List<Long> incompatible = items.stream()
                .filter(item -> item.getPointsObtained() != null
                        && item.getPointsObtained().compareTo(item.getPointsAssigned()) > 0)
                .map(EvaluationItemEntity::getContentItemId)
                .toList();
        if (items.stream().anyMatch(item -> item.getPointsObtained() == null)) {
            return new Consolidation(null, incompatible);
        }
        final BigDecimal obtained = items.stream().map(EvaluationItemEntity::getPointsObtained)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        final BigDecimal possible = items.stream().map(EvaluationItemEntity::getPointsAssigned)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return new Consolidation(normalize(obtained, possible), incompatible);
    }

    /**
     * D-G: la nota es lo obtenido sobre lo posible, llevada a 100 con 2 decimales y {@code HALF_UP}.
     *
     * <p>Con puntajes que suman 100,00 el cociente es exacto y la nota no cambia; con 3 x 33,33 (99,99)
     * sacar todo bien da 100,00. Se parte siempre de los puntajes crudos, nunca de una nota ya redondeada,
     * asi dos recalculos del mismo intento dan lo mismo. Sin puntaje posible no hay con que normalizar y
     * queda la suma tal cual.</p>
     *
     * @param obtained lo obtenido, con penalizaciones incluidas
     * @param possible lo que valian las preguntas en total
     * @return la nota entre 0 y 100, con 2 decimales
     */
    public static BigDecimal normalize(final BigDecimal obtained, final BigDecimal possible) {
        final BigDecimal grade = possible.signum() > 0
                ? obtained.multiply(MAX_GRADE).divide(possible, GRADE_SCALE, RoundingMode.HALF_UP)
                : obtained;
        return grade.max(BigDecimal.ZERO).min(MAX_GRADE).setScale(GRADE_SCALE, RoundingMode.HALF_UP);
    }

    /**
     * La nota que resulta del detalle.
     *
     * @param total                   la nota, o {@code null} mientras falte corregir alguna pregunta
     * @param incompatibleManualItems las preguntas cuyo puntaje supera lo que valen
     */
    public record Consolidation(BigDecimal total, List<Long> incompatibleManualItems) {

        /**
         * Si ya estan todas las preguntas corregidas.
         *
         * @return {@code true} si hay total
         */
        public boolean isComplete() {
            return total != null;
        }

        /**
         * Si el detalle se puede confirmar tal como esta.
         *
         * @return {@code true} si ningun puntaje supera lo que vale su pregunta
         */
        public boolean isCompatible() {
            return incompatibleManualItems.isEmpty();
        }
    }
}
