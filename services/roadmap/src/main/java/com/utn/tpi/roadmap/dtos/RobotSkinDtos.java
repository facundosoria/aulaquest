package com.utn.tpi.roadmap.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;

/**
 * DTOs de la skin del robot.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.MissingStaticMethodInNonInstantiatableClass"})
public final class RobotSkinDtos {

    private RobotSkinDtos() {
        // Solo agrupa los records.
    }

    /**
     * Skin equipada.
     * @param skinId identificador de skin, por ejemplo {@code ROBOT_SKIN_RED}
     * @param robotVariant variante guardada en el avatar: {@code A}, {@code B}, {@code silver} o {@code gold}
     */
    public record RobotSkinView(@JsonProperty("skin_id") String skinId,
                                @JsonProperty("robot_variant") String robotVariant) {
    }

    /**
     * Pedido de equipar una skin.
     * @param skinId identificador de la skin a equipar
     */
    public record EquipRobotSkinRequest(@JsonProperty("skin_id") @NotBlank String skinId) {
    }
}
