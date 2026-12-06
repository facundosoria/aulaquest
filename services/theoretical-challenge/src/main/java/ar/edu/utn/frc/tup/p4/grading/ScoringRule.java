package ar.edu.utn.frc.tup.p4.grading;

import ar.edu.utn.frc.tup.p4.models.ScoringMode;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Optional;

/**
 * Lectura del {@code criterion.scoring} de una pregunta: su modo de correccion y
 * su piso. La comparten los correctores, que la aplican, y los validadores, que
 * rechazan un {@code scoring} mal cargado al dar de alta la pregunta.
 *
 * <p>{@code scoring} es opcional para no romper las preguntas que ya estan en el
 * banco: sin el, una opcion multiple con {@code weights} se corrige por pesos y
 * una sin pesos, con su unica correcta; y el piso es 0, como hasta ahora.</p>
 */
public final class ScoringRule {

    /** Piso por defecto: una pregunta mal respondida vale 0, nunca resta. */
    public static final int NO_PENALTY = 0;

    /** Piso con penalizacion: una pregunta mal respondida resta lo que vale. */
    public static final int FULL_PENALTY = -100;

    private ScoringRule() {
    }

    /**
     * El piso de la pregunta como fraccion de lo que vale: 0 o -1.
     *
     * <p>La lectura queda tolerante a proposito: antes de TIP-08 se aceptaban pisos
     * decimales como {@code -100.0}, que quedaron guardados en el
     * jsonb; exigir aca un entero cambiaria en silencio la nota de esas preguntas en
     * la proxima recorreccion. La regla estricta vive solo en {@link #hasValidFloor}.</p>
     *
     * @param criterion la clave de la pregunta
     * @return -1 si {@code scoring.floor} es {@value #FULL_PENALTY}; 0 en cualquier otro caso
     */
    public static BigDecimal floorOf(final JsonNode criterion) {
        final JsonNode floor = criterion.path("scoring").path("floor");
        return floor.canConvertToInt() && floor.asInt() == FULL_PENALTY ? BigDecimal.ONE.negate() : BigDecimal.ZERO;
    }

    /**
     * Si el piso cargado es uno de los admitidos, o no hay piso.
     *
     * <p>Un decimal sin parte fraccionaria ({@code -100.0}) vale como entero: es la
     * forma en que pudo quedar guardada una pregunta vieja, y rechazarlo impediria
     * volver a guardarla sin cambios.</p>
     *
     * @param criterion la clave de la pregunta
     * @return {@code true} si falta o es {@value #NO_PENALTY} o {@value #FULL_PENALTY}
     */
    public static boolean hasValidFloor(final JsonNode criterion) {
        final JsonNode floor = criterion.path("scoring").path("floor");
        return floor.isMissingNode() || floor.isNull()
                || isWholeNumber(floor) && (floor.asInt() == NO_PENALTY || floor.asInt() == FULL_PENALTY);
    }

    private static boolean isWholeNumber(final JsonNode value) {
        return value.isNumber() && value.canConvertToInt()
                && value.decimalValue().stripTrailingZeros().scale() <= 0;
    }

    /**
     * El modo pedido explicitamente en {@code scoring.mode}, si es uno conocido.
     *
     * <p>Se compara exacto contra el nombre del contrato, igual que {@code type}: el
     * contrato tiene una sola grafia, asi que {@code weighted} es un modo desconocido.</p>
     *
     * @param criterion la clave de la pregunta
     * @return el modo, o vacio si no vino o no es uno de {@link ScoringMode}
     */
    public static Optional<ScoringMode> declaredModeOf(final JsonNode criterion) {
        final JsonNode mode = criterion.path("scoring").path("mode");
        if (!mode.isString()) {
            return Optional.empty();
        }
        final String declared = mode.stringValue();
        return Arrays.stream(ScoringMode.values())
                .filter(known -> known.name().equals(declared))
                .findFirst();
    }

    /**
     * Con que modo se corrige una opcion multiple, con o sin {@code scoring.mode}.
     *
     * @param criterion la clave de la pregunta
     * @return el modo declarado; si no hay, {@link ScoringMode#WEIGHTED} cuando trae
     *         {@code weights} (aunque esten mal formados: asi el validador de HU69 dice
     *         que falla en los pesos) y {@link ScoringMode#SINGLE} cuando no
     */
    public static ScoringMode modeOf(final JsonNode criterion) {
        return declaredModeOf(criterion).orElseGet(() -> {
            final JsonNode weights = criterion.path("weights");
            return weights.isMissingNode() || weights.isNull() ? ScoringMode.SINGLE : ScoringMode.WEIGHTED;
        });
    }
}
