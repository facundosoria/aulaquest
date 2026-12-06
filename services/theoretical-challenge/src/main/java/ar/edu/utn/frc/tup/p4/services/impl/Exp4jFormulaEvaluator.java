package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.services.FormulaEvaluator;
import net.objecthunter.exp4j.Expression;
import net.objecthunter.exp4j.ExpressionBuilder;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * {@link FormulaEvaluator} sobre {@code exp4j} (HU38).
 *
 * <p>exp4j es un parser de expresiones aritmeticas: numeros, variables, los operadores
 * {@code + - * / ^ %} y un conjunto fijo de funciones matematicas. No tiene reflection,
 * ni acceso a clases, ni IO: una formula no puede hacer otra cosa que calcular. Aca no
 * se le registra ninguna funcion ni operador propio, asi que la whitelist es la de la
 * libreria y nada mas.</p>
 *
 * <p>BAN-06: las formulas compiladas se guardan en una cache LRU acotada a {@value #MAX_CACHED} entradas, asi
 * miles de formulas distintas (incluso de pedidos rechazados) no pueden retener memoria sin limite. Solo la llena
 * {@link #evaluate}; {@link #isValid} y {@link #extractVariables} la consultan pero no insertan. La cache guarda
 * una plantilla que nunca se evalua; cada evaluacion trabaja sobre una copia propia, porque
 * {@link Expression} guarda los valores de las variables y no es segura entre hilos.</p>
 */
// El constructor que pide AtLeastOneConstructor lo marca UnnecessaryConstructor, y las dos reglas estan activas.
@SuppressWarnings("PMD.AtLeastOneConstructor")
@Service
public final class Exp4jFormulaEvaluator implements FormulaEvaluator {

    /** BAN-06: cuantas formulas compiladas se conservan; las menos usadas salen primero. */
    static final int MAX_CACHED = 512;

    /** Funciones matematicas built-in de exp4j (en minusculas). */
    private static final Set<String> BUILTIN_FUNCTIONS = Set.of(
            "sin", "cos", "tan", "cot", "asin", "acos", "atan",
            "sinh", "cosh", "tanh", "abs", "sqrt", "cbrt", "floor",
            "ceil", "log", "log10", "log2", "log1p", "exp", "expm1", "signum", "pow"
    );

    /** Constantes matematicas built-in de exp4j (exp4j 0.4.8 es sensible a mayusculas). */
    private static final Set<String> BUILTIN_CONSTANTS = Set.of(
            "pi", "e", "π", "φ"
    );

    /** Patron para encontrar posibles identificadores de variables en la formula. */
    private static final Pattern IDENTIFIER_PATTERN = Pattern.compile("\\b[a-zA-Z_][a-zA-Z0-9_]*\\b");

    /** Factor de carga por defecto de {@link java.util.HashMap}, para el mapa en orden de acceso. */
    private static final float LOAD_FACTOR = 0.75f;

    /** BAN-06: formula a plantilla compilada, en orden de acceso; se usa siempre bajo su propio monitor. */
    private final Map<String, Compiled> cache = new LinkedHashMap<>(MAX_CACHED, LOAD_FACTOR, true) {
        @Override
        protected boolean removeEldestEntry(final Map.Entry<String, Compiled> eldest) {
            return size() > MAX_CACHED;
        }
    };

    /**
     * Una formula compilada y sus variables. La plantilla no se evalua nunca: solo se copia.
     *
     * @param template  la expresion compilada
     * @param variables los identificadores que no son funciones ni constantes
     */
    private record Compiled(Expression template, Set<String> variables) {
    }

    @Override
    public boolean isValid(final String formula) {
        return lookupOrCompile(formula) != null;
    }

    @Override
    public Set<String> extractVariables(final String formula) {
        final Compiled compiled = lookupOrCompile(formula);
        return compiled == null ? Collections.emptySet() : compiled.variables();
    }

    @Override
    public boolean isReservedName(final String name) {
        return name != null && (BUILTIN_FUNCTIONS.contains(name) || BUILTIN_CONSTANTS.contains(name));
    }

    @Override
    public double evaluate(final String formula, final Map<String, Double> variables) {
        final Compiled compiled = cached(formula);
        if (compiled == null) {
            throw new IllegalArgumentException("La formula no es una expresion matematica valida");
        }
        final Expression expression = new Expression(compiled.template());
        for (final String required : compiled.variables()) {
            final Double value = variables == null ? null : variables.get(required);
            if (value == null) {
                throw new IllegalArgumentException("Falta el valor para la variable requerida: " + required);
            }
            expression.setVariable(required, value);
        }
        final double result;
        try {
            result = expression.evaluate();
        } catch (ArithmeticException | IllegalArgumentException ex) {
            // exp4j tira ArithmeticException en una division por cero.
            throw new IllegalArgumentException("La formula no da un numero con esos valores: " + ex.getMessage(), ex);
        }
        if (!Double.isFinite(result)) {
            throw new IllegalArgumentException("La formula no da un numero finito con esos valores");
        }
        return result;
    }

    /**
     * BAN-06: cuantas formulas hay en la cache, para comprobar el limite.
     *
     * @return la cantidad de entradas
     */
    int cachedCount() {
        synchronized (cache) {
            return cache.size();
        }
    }

    /**
     * Para validar: usa la cache si ya tiene la formula, pero no la llena.
     *
     * @param formula la expresion
     * @return la formula compilada, o {@code null} si no es valida
     */
    private Compiled lookupOrCompile(final String formula) {
        if (formula == null || formula.isBlank()) {
            return null;
        }
        final Compiled hit;
        synchronized (cache) {
            hit = cache.get(formula);
        }
        return hit != null ? hit : compile(formula);
    }

    /**
     * Para evaluar: compila fuera del lock y guarda la formula valida. Si dos hilos compilan la misma a la vez,
     * queda la primera y la otra se descarta; las dos son equivalentes.
     *
     * @param formula la expresion
     * @return la formula compilada, o {@code null} si no es valida (no se guarda)
     */
    private Compiled cached(final String formula) {
        if (formula == null || formula.isBlank()) {
            return null;
        }
        synchronized (cache) {
            final Compiled hit = cache.get(formula);
            if (hit != null) {
                return hit;
            }
        }
        final Compiled compiled = compile(formula);
        if (compiled == null) {
            return null;
        }
        synchronized (cache) {
            final Compiled raced = cache.putIfAbsent(formula, compiled);
            return raced != null ? raced : compiled;
        }
    }

    /**
     * Compila la formula declarando como variables todos los identificadores que no son
     * funciones ni constantes del motor.
     *
     * @param formula la expresion, no vacia
     * @return la formula compilada, o {@code null} si no es valida
     */
    private Compiled compile(final String formula) {
        try {
            final Set<String> candidates = findCandidateVariables(formula);
            final ExpressionBuilder builder = new ExpressionBuilder(formula);
            if (!candidates.isEmpty()) {
                builder.variables(candidates);
            }
            final Expression expression = builder.build();
            return expression.validate(false).isValid()
                    ? new Compiled(expression, Collections.unmodifiableSet(candidates))
                    : null;
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    private Set<String> findCandidateVariables(final String formula) {
        final Set<String> candidates = new HashSet<>();
        final Matcher matcher = IDENTIFIER_PATTERN.matcher(formula);
        while (matcher.find()) {
            final String word = matcher.group();
            if (!isReservedName(word)) {
                candidates.add(word);
            }
        }
        return candidates;
    }
}
