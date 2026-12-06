package com.utn.socialnotifications.bienestar.message;

import com.utn.socialnotifications.bienestar.engine.WeakestComponent;
import com.utn.socialnotifications.bienestar.model.WellbeingState;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Everything a profile message needs to be chosen and resolved.
 *
 * @param studentId student identifier, used by the variant rotation.
 * @param courseId course identifier, used by the variant rotation.
 * @param state state of the running calculation.
 * @param weakest lowest component; null when the student is balanced.
 * @param placeholders values for the message markers; a marker without a value discards the variant.
 * @param sinVidas true when the student has zero lives.
 * @param tieneEquipamiento true when the student owns an item with an available effect.
 * @param chatDisponible true when the chat is enabled for the course.
 * @param hayOpcionales true when the student has optional challenges available.
 * @param promocionAplica true when the promotion message may be shown.
 */
@SuppressWarnings("PMD.CommentSize")
public record MessageContext(
        UUID studentId,
        UUID courseId,
        WellbeingState state,
        WeakestComponent weakest,
        Map<String, String> placeholders,
        boolean sinVidas,
        boolean tieneEquipamiento,
        boolean chatDisponible,
        boolean hayOpcionales,
        boolean promocionAplica) {

    /**
     * Validates and copies the context.
     *
     * @param studentId student identifier.
     * @param courseId course identifier.
     * @param state running state.
     * @param weakest weakest component.
     * @param placeholders marker values.
     * @param sinVidas zero lives flag.
     * @param tieneEquipamiento equipment flag.
     * @param chatDisponible chat flag.
     * @param hayOpcionales optional challenges flag.
     * @param promocionAplica promotion flag.
     */
    public MessageContext {
        Objects.requireNonNull(studentId, "studentId must not be null");
        Objects.requireNonNull(courseId, "courseId must not be null");
        Objects.requireNonNull(state, "state must not be null");
        placeholders = Map.copyOf(Objects.requireNonNull(placeholders, "placeholders must not be null"));
    }

    /**
     * Returns whether one condition holds.
     *
     * @param condition condition to evaluate.
     * @return true when the condition holds.
     */
    public boolean holds(final MessageCondition condition) {
        return switch (condition) {
            case SIN_VIDAS -> sinVidas;
            case TIENE_EQUIPAMIENTO -> tieneEquipamiento;
            case CHAT_DISPONIBLE -> chatDisponible;
            case HAY_OPCIONALES -> hayOpcionales;
            case PROMOCION_APLICA -> promocionAplica;
        };
    }
}
