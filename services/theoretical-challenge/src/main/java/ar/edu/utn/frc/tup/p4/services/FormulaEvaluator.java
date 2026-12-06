package ar.edu.utn.frc.tup.p4.services;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * Evalua las formulas de las preguntas calculadas con un motor restringido a
 * operaciones matematicas (HU38).
 *
 * <p>La formula es texto que carga el profesor y se ejecuta en el servidor: nunca se
 * evalua con un motor de scripting general ({@code ScriptEngine}, Groovy, SpEL), solo
 * con uno que no sabe hacer otra cosa que aritmetica.</p>
 */
public interface FormulaEvaluator {

    /**
     * Comprueba si la formula tiene sintaxis matematica valida.
     *
     * @param formula expresion matematica a verificar
     * @return {@code true} si la sintaxis es valida, {@code false} en caso contrario
     */
    boolean isValid(String formula);

    /**
     * Extrae el conjunto de nombres de variables requeridas por la formula.
     *
     * @param formula expresion matematica
     * @return nombres de variables encontradas, vacio si no tiene o la formula es invalida
     */
    Set<String> extractVariables(String formula);

    /**
     * Si un nombre no puede ser una variable porque el motor ya lo usa (una funcion o una
     * constante, como {@code sqrt} o {@code pi}).
     *
     * @param name el nombre declarado
     * @return {@code true} si esta reservado
     */
    boolean isReservedName(String name);

    /**
     * Evalua la expresion matematica asignando los valores provistos a cada variable.
     *
     * @param formula   expresion matematica a evaluar
     * @param variables mapa con los valores de cada variable requerida
     * @return el resultado, siempre un numero finito
     * @throws IllegalArgumentException si falta alguna variable, la formula es invalida o
     *                                  el resultado no es un numero finito (division por
     *                                  cero, raiz de un negativo, desborde)
     */
    double evaluate(String formula, Map<String, Double> variables);

    /**
     * El resultado de la formula con los valores de un sorteo, listo para comparar.
     *
     * @param formula la expresion
     * @param values  el valor de cada variable
     * @return el resultado de la evaluacion
     * @throws IllegalArgumentException en los mismos casos que {@link #evaluate(String, Map)}
     */
    default BigDecimal result(final String formula, final Map<String, BigDecimal> values) {
        final Map<String, Double> doubles = new HashMap<>();
        values.forEach((name, value) -> doubles.put(name, value.doubleValue()));
        return BigDecimal.valueOf(evaluate(formula, doubles));
    }
}
