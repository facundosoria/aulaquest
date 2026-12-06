package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.grading.ScoringRule;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.ScoringMode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * HU78 - Las reglas de armado del cuestionario del mago, que se validan al componer.
 *
 * <p>Cada pregunta tiene que ser de opcion multiple ({@code TRUE_FALSE} y las calculadas
 * son otros tipos y quedan afuera), con 4 opciones o mas, una sola correcta y sin
 * penalizacion. Una sola correcta es el modo {@code SINGLE}: los demas modos dan puntaje
 * parcial o restan por opcion, y en el mago una respuesta esta bien o mal. Sin
 * penalizacion porque en el mago una incorrecta vale 0. El modo y el piso se leen con
 * {@link ScoringRule}, la misma lectura que usa el corrector, para que la regla no se
 * separe de como se corrige.</p>
 *
 * <p>El rechazo es 422, como los puntajes (HU49) y la escala (HU71): el cuerpo esta bien
 * formado, pero las preguntas no sirven para este modo. Se informa solo la primera
 * pregunta que falla, y de ella la primera regla, sin cambiar la forma de
 * {@code ErrorApi}: {@code items[i]: clave; item_version_id: id}.</p>
 */
@Component
@RequiredArgsConstructor
public class WizardQuizRules {

    /** Cantidad minima de opciones de una pregunta del mago. */
    static final int MIN_OPTIONS = 4;

    /** La pregunta no es de opcion multiple. */
    static final String MULTIPLE_CHOICE_ONLY = "content.wizard.multiple_choice_only";

    /** La pregunta tiene menos de {@value #MIN_OPTIONS} opciones. */
    static final String MIN_OPTIONS_KEY = "content.wizard.min_options";

    /** La pregunta no se corrige con una sola correcta ({@code SINGLE}). */
    static final String SINGLE_CORRECT = "content.wizard.single_correct";

    /** La pregunta resta lo que vale si esta mal. */
    static final String PENALTY_NOT_ALLOWED = "content.wizard.penalty_not_allowed";

    /** El campo con el id de la pregunta que falla, como viaja en el pedido. */
    static final String ITEM_VERSION_ID_FIELD = "item_version_id";

    /** Para leer el payload y el criterio guardados como JSON. */
    private final JsonMapper mapper;

    /**
     * Rechaza la composicion si alguna pregunta no sirve para el cuestionario del mago.
     *
     * @param requestedIds los ids pedidos, en el orden del pedido, para nombrar la pregunta
     * @param versions     las versiones del banco, alineadas una a una con {@code requestedIds}
     * @throws TheoryException 422 con la primera pregunta y la primera regla que fallan
     */
    public void requireCompatible(final List<Long> requestedIds, final List<ItemVersionEntity> versions) {
        for (int i = 0; i < versions.size(); i++) {
            final Optional<String> broken = brokenRuleOf(versions.get(i));
            if (broken.isPresent()) {
                throw new TheoryException(TheoryErrorCode.THEORY_QUIZ_ITEMS_INVALID,
                        "items[" + i + "]: " + broken.get() + "; " + ITEM_VERSION_ID_FIELD + ": "
                                + requestedIds.get(i),
                        Map.of("index", i, "itemVersionId", requestedIds.get(i), "rule", broken.get()));
            }
        }
    }

    /**
     * El codigo estable (issue #93) de una regla del mago, que sigue viajando como clave dentro de {@code message}.
     *
     * @param key la clave de {@link #brokenRuleOf}
     * @return el codigo {@code THEORY_CONTENT_WIZARD_*} de esa regla
     */
    static TheoryErrorCode codeOf(final String key) {
        return switch (key) {
            case MULTIPLE_CHOICE_ONLY -> TheoryErrorCode.THEORY_CONTENT_WIZARD_MULTIPLE_CHOICE_ONLY;
            case MIN_OPTIONS_KEY -> TheoryErrorCode.THEORY_CONTENT_WIZARD_MIN_OPTIONS;
            case SINGLE_CORRECT -> TheoryErrorCode.THEORY_CONTENT_WIZARD_SINGLE_CORRECT;
            case PENALTY_NOT_ALLOWED -> TheoryErrorCode.THEORY_CONTENT_WIZARD_PENALTY_NOT_ALLOWED;
            default -> throw new IllegalArgumentException("regla del mago desconocida: " + key);
        };
    }

    /**
     * Los datos variables de una regla del mago: solo la de las opciones minimas tiene uno.
     *
     * @param key la clave de {@link #brokenRuleOf}
     * @return {@code min} para la regla de opciones, vacio para las demas
     */
    static Map<String, Object> paramsOf(final String key) {
        return MIN_OPTIONS_KEY.equals(key) ? Map.of("min", MIN_OPTIONS) : Map.of();
    }

    /**
     * La primera regla que no cumple una pregunta, en el orden en que se explican en la HU.
     *
     * @param version la version de la pregunta
     * @return la clave i18n de la regla, o vacio si la pregunta sirve
     */
    private Optional<String> brokenRuleOf(final ItemVersionEntity version) {
        return brokenRuleOf(version.getType(), mapper.readTree(version.getPayload()),
                mapper.readTree(version.getCriterion()));
    }

    /**
     * La primera regla que no cumple una version todavia sin guardar. HU52 (CI-68) la usa al
     * editar: desde que se corrige con la version vigente, una edicion podria meter en un
     * cuestionario del mago lo que la composicion no deja (ver {@link WizardContentGuard}).
     *
     * @param type      el tipo de la version
     * @param payload   su payload, ya normalizado
     * @param criterion su clave, ya normalizada
     * @return la clave i18n de la regla, o vacio si la pregunta sirve
     */
    Optional<String> brokenRuleOf(final ItemType type, final JsonNode payload, final JsonNode criterion) {
        if (type != ItemType.MULTIPLE_CHOICE) {
            return Optional.of(MULTIPLE_CHOICE_ONLY);
        }
        final JsonNode options = payload.path("options");
        if (!options.isArray() || options.size() < MIN_OPTIONS) {
            return Optional.of(MIN_OPTIONS_KEY);
        }
        if (ScoringRule.modeOf(criterion) != ScoringMode.SINGLE) {
            return Optional.of(SINGLE_CORRECT);
        }
        if (ScoringRule.floorOf(criterion).signum() < 0) {
            return Optional.of(PENALTY_NOT_ALLOWED);
        }
        return Optional.empty();
    }
}
