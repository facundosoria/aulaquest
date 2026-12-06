package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.models.RobotSkin;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/** Equivalencias entre el identificador de skin del contrato y la variante guardada. */
class RobotSkinTest {

    @ParameterizedTest
    @CsvSource({"ROBOT_SKIN_BLUE,A", "ROBOT_SKIN_RED,B", "ROBOT_SKIN_SILVER,silver", "ROBOT_SKIN_GOLD,gold"})
    void skinIdAndVariantAreInverse(String skinId, String variant) {
        RobotSkin skin = RobotSkin.fromSkinId(skinId).orElseThrow();

        assertThat(skin.toVariant()).isEqualTo(variant);
        assertThat(skin.skinId()).isEqualTo(skinId);
        assertThat(RobotSkin.fromVariant(variant)).isEqualTo(skin);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "robot_skin_red", "ROBOT_SKIN_PLATINUM", "A", "gold"})
    @NullSource
    void anUnknownSkinIdDoesNotResolve(String skinId) {
        assertThat(RobotSkin.fromSkinId(skinId)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "C", "GOLD", "platinum", "ROBOT_SKIN_RED"})
    @NullSource
    void anUnknownOrMissingVariantReadsAsBlue(String variant) {
        assertThat(RobotSkin.fromVariant(variant)).isEqualTo(RobotSkin.BLUE);
    }

    @Test
    void onlyTheBlueOneIsFree() {
        assertThat(RobotSkin.values()).filteredOn(skin -> !skin.isPaid()).containsExactly(RobotSkin.BLUE);
    }
}
