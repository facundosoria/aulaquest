package ar.edu.utn.frc.tup.p4.models;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Arrays;
import java.util.Optional;
import java.util.random.RandomGenerator;

/**
 * Una variable de una pregunta calculada: su nombre, su rango cerrado y si se sortea
 * entera o con decimales (HU38).
 *
 * <p>El sorteo es uniforme sobre los valores representables: los enteros del rango, o
 * los centesimos del rango para una decimal. Se trabaja con {@code long} y no con
 * {@code double} para que el valor sorteado sea exactamente el que ve el alumno y el
 * que se usa al corregir, sin redondeos intermedios.</p>
 *
 * @param name el nombre con el que la usa la formula
 * @param min  el minimo, incluido
 * @param max  el maximo, incluido
 * @param kind si se sortea entera o decimal
 */
public record CalculatedVariable(String name, BigDecimal min, BigDecimal max, Kind kind) {

    /** Decimales con los que se sortea una variable {@link Kind#DECIMAL}. */
    public static final int DECIMAL_SCALE = 2;

    /** Como se sortea una variable. */
    public enum Kind {

        /** Solo valores enteros: el rango tiene que tener limites enteros. */
        INTEGER,

        /** Valores con {@value CalculatedVariable#DECIMAL_SCALE} decimales. */
        DECIMAL;

        /**
         * El tipo declarado en el payload, con coincidencia exacta: el contrato tiene una
         * sola grafia, asi que {@code integer} o {@code " INTEGER "} son tipos desconocidos.
         *
         * @param declared el texto del payload
         * @return el tipo, o vacio si no es uno de los conocidos
         */
        public static Optional<Kind> parse(final String declared) {
            return Arrays.stream(values())
                    .filter(kind -> kind.name().equals(declared))
                    .findFirst();
        }
    }

    /**
     * Sortea un valor dentro del rango.
     *
     * <p>Supone el rango ya validado al dar de alta la pregunta: limites enteros para
     * una entera y con hasta {@value #DECIMAL_SCALE} decimales para una decimal.</p>
     *
     * @param random la fuente de azar
     * @return el valor sorteado, con escala 0 o {@value #DECIMAL_SCALE}
     */
    public BigDecimal draw(final RandomGenerator random) {
        final int scale = kind == Kind.INTEGER ? 0 : DECIMAL_SCALE;
        final long lowest = min.setScale(scale, RoundingMode.CEILING).unscaledValue().longValueExact();
        final long highest = max.setScale(scale, RoundingMode.FLOOR).unscaledValue().longValueExact();
        return BigDecimal.valueOf(random.nextLong(lowest, highest + 1), scale);
    }
}
