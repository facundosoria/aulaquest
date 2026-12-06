package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.models.CalculatedDefinition;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.random.RandomGenerator;

/**
 * Arma las opciones de una calculada de opcion multiple (HU38, #3073).
 *
 * <p>Un distractor es la misma formula evaluada con otro sorteo de las variables: un
 * resultado del mismo orden de magnitud que el correcto, que es lo que lo hace
 * plausible. Todas las opciones son distintas entre si con
 * {@value CalculatedDefinition#OPTION_SCALE} decimales, que es como las ve el alumno
 * (HU38-CA4).</p>
 */
public interface CalculatedDistractorGenerator {

    /** Minimo de distractores que pide la regla de negocio. */
    int MIN_DISTRACTORS = 2;

    /** Maximo de distractores: mas no suma y hace mas dificil encontrarlos distintos. */
    int MAX_DISTRACTORS = 5;

    /**
     * Las opciones que ve el alumno: la correcta en una posicion al azar entre los distractores.
     *
     * <p>Nunca falla: si los sorteos no alcanzan para encontrar distractores distintos,
     * completa con resultados corridos del correcto. El alta ya rechazo las formulas que
     * no dan distractores distintos ({@link #canGenerate}), asi que ese relleno es la
     * excepcion y no la regla.</p>
     *
     * @param definition      la formula y las variables
     * @param values          los valores sorteados para el intento
     * @param distractorCount cuantos distractores
     * @param random          la fuente de azar del sorteo
     * @return {@code distractorCount + 1} opciones distintas, con
     *         {@value CalculatedDefinition#OPTION_SCALE} decimales
     */
    List<BigDecimal> options(CalculatedDefinition definition, Map<String, BigDecimal> values,
                             int distractorCount, RandomGenerator random);

    /**
     * Si la formula da suficientes distractores distintos, comprobado sobre las muestras
     * de {@link CalculatedDefinition#samples()} con una semilla fija: la misma pregunta
     * se acepta o se rechaza siempre igual (HU38, escenario 4).
     *
     * @param definition      la formula y las variables, ya validadas
     * @param distractorCount cuantos distractores
     * @return {@code true} si en todas las muestras se encuentran sin relleno
     */
    boolean canGenerate(CalculatedDefinition definition, int distractorCount);
}
