package ar.edu.utn.frc.tup.p4.assessment.contract;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;

import tools.jackson.databind.JsonNode;

/** RFC 8785 number serialization with ECMAScript exponent thresholds. */
final class JcsNumberFormatter {

    /** Largest precision needed to round-trip an IEEE-754 binary64 value. */
    private static final int MAX_DOUBLE_PRECISION = 17;
    /** Smallest base-10 exponent rendered with exponential notation. */
    private static final int MIN_EXPONENT = -7;
    /** Largest base-10 exponent rendered with decimal notation. */
    private static final int MAX_EXPONENT = 21;
    /** Zero exponent for negative zero comparison. */
    private static final double ZERO = 0.0d;
    /** Number of significant digits in a one-digit coefficient. */
    private static final int SINGLE_DIGIT_LENGTH = 1;

    private JcsNumberFormatter() {
    }

    /** Formats a JSON number using its shortest binary64 round-trip representation.
     *
     * @param node Jackson JSON number node
     * @return ECMAScript-compatible decimal representation
     */
    @SuppressWarnings("PMD.AvoidDecimalLiteralsInBigDecimalConstructor")
    static String format(JsonNode node) {
        double value = node.doubleValue();
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("JCS does not support non-finite numbers");
        }
        if (value == ZERO) {
            return "0";
        }

        BigDecimal exact = new BigDecimal(value);
        BigDecimal shortest = shortestRoundTrip(exact, value);
        boolean negative = value < ZERO;
        BigDecimal magnitude = shortest.abs().stripTrailingZeros();
        int exponent = magnitude.precision() - magnitude.scale() - 1;
        String digits = magnitude.unscaledValue().abs().toString();
        StringBuilder result = new StringBuilder();
        if (negative) {
            result.append('-');
        }
        if (exponent >= MAX_EXPONENT || exponent <= MIN_EXPONENT) {
            appendExponential(digits, exponent, result);
        } else {
            appendDecimal(digits, exponent, result);
        }
        return result.toString();
    }

    @SuppressWarnings("PMD.AvoidInstantiatingObjectsInLoops")
    private static BigDecimal shortestRoundTrip(BigDecimal exact, double value) {
        for (int precision = 1; precision <= MAX_DOUBLE_PRECISION; precision++) {
            MathContext context = new MathContext(precision, RoundingMode.HALF_EVEN);
            BigDecimal candidate = exact.round(context);
            if (Double.parseDouble(candidate.toString()) == value) {
                return candidate;
            }
        }
        return exact.round(new MathContext(MAX_DOUBLE_PRECISION, RoundingMode.HALF_EVEN));
    }

    private static void appendExponential(String digits, int exponent, StringBuilder result) {
        result.append(digits.charAt(0));
        if (digits.length() > SINGLE_DIGIT_LENGTH) {
            result.append('.').append(digits.substring(1));
        }
        result.append('e');
        if (exponent >= 0) {
            result.append('+');
        }
        result.append(exponent);
    }

    private static void appendDecimal(String digits, int exponent, StringBuilder result) {
        int decimalPoint = exponent + 1;
        if (decimalPoint <= 0) {
            result.append("0.").append("0".repeat(-decimalPoint)).append(digits);
        } else if (decimalPoint >= digits.length()) {
            result.append(digits).append("0".repeat(decimalPoint - digits.length()));
        } else {
            result.append(digits, 0, decimalPoint).append('.').append(digits.substring(decimalPoint));
        }
    }
}
