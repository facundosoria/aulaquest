package com.utn.socialnotifications.bienestar.message;

/**
 * Availability conditions a profile message variant may declare in its {@code requires} list.
 *
 * <p>A variant whose conditions do not hold is never shown. A condition the evaluator does not know
 * fails closed: an unknown feature is treated as unavailable.</p>
 */
@SuppressWarnings("PMD.CommentSize")
public enum MessageCondition {

    /** The student has zero lives; the recovery challenge message applies. */
    SIN_VIDAS("sin_vidas"),

    /** The student owns an item with an available effect; phase 2 feature. */
    TIENE_EQUIPAMIENTO("tiene_equipamiento"),

    /** The chat is enabled for the course. */
    CHAT_DISPONIBLE("chat_disponible"),

    /** The student has optional challenges available. */
    HAY_OPCIONALES("hay_opcionales"),

    /** The course has ten or more students, the student never lost a life and is near the top. */
    PROMOCION_APLICA("promocion_aplica");

    /** Key used inside the {@code requires} JSON array. */
    private final String conditionKey;

    MessageCondition(final String key) {
        this.conditionKey = key;
    }

    /**
     * Gets the key used in the stored JSON.
     *
     * @return condition key.
     */
    public String key() {
        return conditionKey;
    }

    /**
     * Resolves a stored key.
     *
     * @param key condition key.
     * @return the condition, or null when it is unknown.
     */
    public static MessageCondition fromKey(final String key) {
        for (final MessageCondition condition : values()) {
            if (condition.conditionKey.equals(key)) {
                return condition;
            }
        }
        return null;
    }
}
