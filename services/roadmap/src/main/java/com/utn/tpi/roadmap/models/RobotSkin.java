package com.utn.tpi.roadmap.models;

import java.util.Arrays;
import java.util.Optional;

/**
 * Skins del robot del alumno. El identificador de skin ({@code ROBOT_SKIN_*}) es el
 * contrato entre micros; la variante es lo que se guarda en {@code robot_variant}
 * del avatar y lo que lee la mascota. La azul es el default gratuito: nunca se compra.
 */
@SuppressWarnings("PMD.CommentSize")
public enum RobotSkin {

    /** Default libre; la variante {@code A} es la que ya existía. */
    BLUE("ROBOT_SKIN_BLUE", "A", false),

    /** Skin roja de pago; la variante {@code B} es la segunda variante histórica. */
    RED("ROBOT_SKIN_RED", "B", true),

    /** Skin plateada de pago. */
    SILVER("ROBOT_SKIN_SILVER", "silver", true),

    /** Skin dorada de pago. */
    GOLD("ROBOT_SKIN_GOLD", "gold", true);

    /** Identificador estable entre micros. */
    private final String identifier;

    /** Valor de {@code robot_variant} en el avatar. */
    private final String variant;

    /** Si hay que poseerla para equiparla. */
    private final boolean paid;

    RobotSkin(String id, String storedVariant, boolean needsPurchase) {
        this.identifier = id;
        this.variant = storedVariant;
        this.paid = needsPurchase;
    }

    /**
     * Identificador de skin del contrato.
     * @return por ejemplo {@code ROBOT_SKIN_RED}
     */
    public String skinId() {
        return identifier;
    }

    /**
     * Variante que se guarda en el avatar.
     * @return {@code A}, {@code B}, {@code silver} o {@code gold}
     */
    public String toVariant() {
        return variant;
    }

    /**
     * Indica si la skin se compra en el market.
     * @return false solo para la azul
     */
    public boolean isPaid() {
        return paid;
    }

    /**
     * Resuelve una skin por su identificador exacto.
     * @param skinId identificador recibido
     * @return la skin, o vacío si no existe
     */
    public static Optional<RobotSkin> fromSkinId(String skinId) {
        return Arrays.stream(values()).filter(skin -> skin.identifier.equals(skinId)).findFirst();
    }

    /**
     * Resuelve la skin de una variante guardada. Cualquier valor ausente o desconocido es azul.
     * @param variant valor de {@code robot_variant}, puede ser nulo
     * @return la skin equipada
     */
    public static RobotSkin fromVariant(String variant) {
        return Arrays.stream(values()).filter(skin -> skin.variant.equals(variant)).findFirst().orElse(BLUE);
    }
}
