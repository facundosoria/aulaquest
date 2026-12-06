package com.utn.tpi.roadmap.models;

import com.utn.tpi.roadmap.common.web.ApiException;
import org.springframework.http.HttpStatus;

import java.util.Arrays;
import java.util.Locale;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Catálogo cerrado de efectos de ítem de un desafío (HU-65): los códigos
 * del Motor ({@code AllowedItemEffect}) y sus alias de autoría
 * ({@code SHIELD}, {@code BOOST_XP}, {@code BOOST_COINS}). Los ítems de
 * vida no entran: el alumno los usa fuera del intento.
 */
public final class ItemEffects {

    /** Efecto que absorbe un fallo sin consumir vida. */
    public static final String ABSORB_FAILURE = "ABSORB_FAILURE";

    /** Efecto que multiplica el XP ganado. */
    public static final String XP_MULTIPLIER = "XP_MULTIPLIER";

    /** Efecto que multiplica las monedas ganadas. */
    public static final String COIN_MULTIPLIER = "COIN_MULTIPLIER";

    /** Catálogo cerrado que el docente puede marcar en un nodo. */
    public static final Set<String> CATALOG = Set.of(ABSORB_FAILURE, XP_MULTIPLIER, COIN_MULTIPLIER,
            "SHIELD", "BOOST_XP", "BOOST_COINS");

    /** Separador de la columna de efectos. */
    private static final String SEPARATOR = ",";

    private ItemEffects() {
    }

    /**
     * Lista del request a la columna: {@code null} es sin override,
     * vacía es ninguno y el resto, códigos del catálogo sin repetir
     * y ordenados.
     * @param requested efectos pedidos, o {@code null}
     * @return valor de la columna
     * @throws ApiException 400 si hay un código fuera del catálogo
     */
    public static String fromRequest(List<String> requested) {
        if (requested == null) {
            return null;
        }
        requested.forEach(code -> {
            if (code == null || !CATALOG.contains(code.trim().toUpperCase(Locale.ROOT))) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "node.item-effect-invalid", code);
            }
        });
        return requested.stream()
                .map(code -> code.trim().toUpperCase(Locale.ROOT))
                .distinct()
                .sorted()
                .collect(Collectors.joining(SEPARATOR));
    }

    /**
     * Columna al wire: {@code null} queda {@code null} (sin override), la cadena
     * vacía queda como lista vacía y el resto se separa.
     *
     * @param stored valor guardado, puede ser {@code null}
     * @return efectos para el Motor, o {@code null} si no hay override
     */
    // El null no es una lista vacía: null = sin override (decide el Motor) y
    // la lista vacía = el docente no permite ninguno.
    @SuppressWarnings("PMD.ReturnEmptyCollectionRatherThanNull")
    public static List<String> toWire(String stored) {
        if (stored == null) {
            return null;
        }
        if (stored.isBlank()) {
            return List.of();
        }
        return Arrays.stream(stored.split(SEPARATOR))
                .map(String::trim)
                .filter(effect -> !effect.isEmpty())
                .toList();
    }
}
