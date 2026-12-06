package com.utn.tpi.roadmap.models;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.utn.tpi.roadmap.common.web.ApiException;
import org.springframework.http.HttpStatus;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Conversión de los efectos de ítem (HU-65) entre el request, la columna y el wire del Motor:
 * {@code null} es "sin override" y la lista vacía es "ninguno"; nunca se confunden.
 */
class ItemEffectsTest {

    @Test
    @DisplayName("fromRequest: null queda null (sin override)")
    void nullRequestIsNoOverride() {
        assertThat(ItemEffects.fromRequest(null)).isNull();
    }

    @Test
    @DisplayName("fromRequest: lista vacía queda cadena vacía (ninguno permitido)")
    void emptyRequestIsNone() {
        assertThat(ItemEffects.fromRequest(List.of())).isEmpty();
    }

    @Test
    @DisplayName("fromRequest: saca repetidos, normaliza mayúsculas y ordena")
    void keepsKnownSortedDistinct() {
        assertThat(ItemEffects.fromRequest(List.of(ItemEffects.XP_MULTIPLIER, "absorb_failure",
                ItemEffects.ABSORB_FAILURE, ItemEffects.XP_MULTIPLIER, "SHIELD")))
                .isEqualTo("ABSORB_FAILURE,SHIELD,XP_MULTIPLIER");
    }

    @Test
    @DisplayName("fromRequest: un código desconocido es 400 node.item-effect-invalid")
    void unknownCodeIsRejected() {
        ApiException exception = assertThrows(ApiException.class,
                () -> ItemEffects.fromRequest(List.of(ItemEffects.ABSORB_FAILURE, "LIFE_POTION")));

        assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(exception.getMessageKey()).isEqualTo("node.item-effect-invalid");
    }

    @Test
    @DisplayName("toWire: null queda null y blanco queda lista vacía")
    void toWireKeepsNullAndEmptyApart() {
        assertThat(ItemEffects.toWire(null)).isNull();
        assertThat(ItemEffects.toWire("")).isEmpty();
        assertThat(ItemEffects.toWire("   ")).isEmpty();
    }

    @Test
    @DisplayName("toWire: separa, recorta espacios e ignora segmentos vacíos")
    void toWireSplitsAndTrims() {
        assertThat(ItemEffects.toWire(" ABSORB_FAILURE , ,COIN_MULTIPLIER"))
                .containsExactly(ItemEffects.ABSORB_FAILURE, ItemEffects.COIN_MULTIPLIER);
    }

    @Test
    @DisplayName("ida y vuelta: lo que se guarda es lo que viaja al Motor")
    void roundTrip() {
        List<String> requested = List.of(ItemEffects.COIN_MULTIPLIER, ItemEffects.ABSORB_FAILURE);

        assertThat(ItemEffects.toWire(ItemEffects.fromRequest(requested)))
                .containsExactly(ItemEffects.ABSORB_FAILURE, ItemEffects.COIN_MULTIPLIER);
        assertThat(ItemEffects.CATALOG).containsExactlyInAnyOrder(ItemEffects.ABSORB_FAILURE,
                ItemEffects.XP_MULTIPLIER, ItemEffects.COIN_MULTIPLIER, "SHIELD", "BOOST_XP", "BOOST_COINS");
    }
}
