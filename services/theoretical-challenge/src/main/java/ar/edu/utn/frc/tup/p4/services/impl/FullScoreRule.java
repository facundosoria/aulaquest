package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Map;

/**
 * CI-69 / D-G - Los puntajes de un contenido suman 100,00, con la tolerancia de redondeo de D-G (HU49).
 *
 * <p>D-G reemplaza la parte de CI-69 que pedia la suma exacta: cada puntaje de 2 decimales se pasa de
 * redondeo hasta 0,005, asi que N puntajes se alejan de 100,00 hasta {@code 0,005 x N} (tope 0,05).
 * Con 3 x 33,33 = 99,99 el profesor ve y guarda lo que escribio; la nota se normaliza por el total
 * (obtenidos / posibles x 100) y sacar todo bien da 100,00.</p>
 *
 * <p>Una sola regla para componer (HU14) y para editar los puntajes despues: si
 * cada camino sumara por su cuenta, tarde o temprano uno aceptaria lo que el otro
 * rechaza.</p>
 *
 * <p>El rechazo es 422 y no 400: el cuerpo esta bien formado, pero los valores no
 * son unos que el servicio acepte (la misma convencion que la escala de nota,
 * HU71, y los tipos diferidos, HU13). El mensaje trae tres partes
 * {@code campo: valor}, que el front ya separa: la clave i18n en {@code points},
 * la suma actual en {@code sum} y la tolerancia aplicada en {@code tolerance}, para decir cuanto
 * falta o sobra sin tener que cambiar la forma de {@code ErrorApi}.</p>
 */
final class FullScoreRule {

    /** CI-69: la suma a la que apunta un contenido; D-G admite un desvio de redondeo alrededor. */
    static final BigDecimal REQUIRED_TOTAL = new BigDecimal("100.00");

    /** HU49 CA2: el campo y la clave i18n que traduce el front; la suma va despues. */
    static final String TOTAL_MISMATCH = "points: content.points.total_mismatch";

    /** HU49 CA2: el campo con la suma actual, para que el front diga cuanto falta. */
    static final String CURRENT_SUM_FIELD = "sum";

    /** D-G: el campo con la tolerancia aplicada, para que el front la muestre junto a la suma. */
    static final String TOLERANCE_FIELD = "tolerance";

    /** Los 2 decimales con los que se guarda el total. */
    private static final int POINTS_SCALE = 2;

    /** D-G: el desvio de redondeo de un solo puntaje de 2 decimales (medio centesimo). */
    private static final BigDecimal ROUNDING_PER_QUESTION = new BigDecimal("0.005");

    /** D-G: tope de la tolerancia, para que un error de carga de un puntaje no pase sin aviso. */
    private static final BigDecimal MAX_TOLERANCE = new BigDecimal("0.05");

    private FullScoreRule() {
    }

    /**
     * La suma de los puntajes, que tiene que dar 100,00 salvo el desvio de redondeo de D-G.
     *
     * <p>Se suma con {@link BigDecimal} y no con coma flotante, y se compara por {@code compareTo}
     * (no por {@code equals}, que distingue 100.0 de 100.00). Los puntajes de cada pregunta se guardan
     * como los escribio el profesor (33,33), pero el total del contenido es el nominal, 100,00: el CHECK
     * {@code ck_contents_total_points} de la base lo exige y la nota se calcula sobre los puntajes de las
     * preguntas, no sobre este total (D-G, D-A).</p>
     *
     * @param points los puntajes de cada pregunta
     * @return el total nominal 100,00, si la suma real esta dentro de la tolerancia
     * @throws TheoryException 422 con la clave i18n, la suma actual y la tolerancia si se aleja de 100,00
     */
    static BigDecimal requireFullScore(final List<BigDecimal> points) {
        final BigDecimal total = points.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        final BigDecimal tolerance = toleranceFor(points.size());
        if (total.subtract(REQUIRED_TOTAL).abs().compareTo(tolerance) > 0) {
            throw new TheoryException(TheoryErrorCode.THEORY_CONTENT_POINTS_TOTAL_MISMATCH,
                    mismatchMessage(total, tolerance), Map.of("total", total));
        }
        return REQUIRED_TOTAL;
    }

    /**
     * D-G: {@code 0,005 x N}, con tope en 0,05. Con 3 preguntas son 0,015; con 7, 0,035.
     *
     * @param questions la cantidad de preguntas
     * @return la tolerancia de la suma
     */
    static BigDecimal toleranceFor(final int questions) {
        return ROUNDING_PER_QUESTION.multiply(BigDecimal.valueOf(questions)).min(MAX_TOLERANCE);
    }

    /**
     * El mensaje del 422, por ejemplo
     * {@code points: content.points.total_mismatch; sum: 90.00; tolerance: 0.015}.
     *
     * @param total     la suma que llego
     * @param tolerance la tolerancia que se aplico
     * @return el mensaje, con la suma en 2 decimales como minimo
     */
    static String mismatchMessage(final BigDecimal total, final BigDecimal tolerance) {
        // Se completa a 2 decimales (90 -> 90.00) pero nunca se redondea: si alguien
        // llama sin pasar por @Digits, el profesor ve la suma que mando de verdad.
        final int scale = Math.max(total.scale(), POINTS_SCALE);
        return TOTAL_MISMATCH + "; " + CURRENT_SUM_FIELD + ": "
                + total.setScale(scale, RoundingMode.UNNECESSARY).toPlainString()
                + "; " + TOLERANCE_FIELD + ": " + tolerance.toPlainString();
    }
}
