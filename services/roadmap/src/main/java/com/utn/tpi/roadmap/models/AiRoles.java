package com.utn.tpi.roadmap.models;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Catálogo cerrado de asistentes de IA que un nodo puede pedir.
 *
 * <p>El tutor acompaña al alumno durante el intento; el corrector evalúa la
 * entrega cuando termina. La columna guarda los códigos separados por coma y
 * {@code null} significa «sin override»: el nodo hereda los del desafío, igual
 * que {@link ItemEffects} con los efectos de ítem.</p>
 */
public final class AiRoles {

    /** Asistente que acompaña durante el intento. */
    public static final String TUTOR = "TUTOR";

    /** Asistente que evalúa la entrega. */
    public static final String CORRECTOR = "CORRECTOR";

    /** Catálogo cerrado que el docente puede marcar en un nodo. */
    public static final Set<String> CATALOG = Set.of(TUTOR, CORRECTOR);

    /** Separador de la columna de asistentes. */
    private static final String SEPARATOR = ",";

    /** Largo de la columna: dos códigos de ocho caracteres y el separador. */
    public static final int MAX_LENGTH = 64;

    private AiRoles() {
    }

    /**
     * Lista del request a la columna: {@code null} se guarda como {@code null}
     * (sin override), una lista vacía como cadena vacía (ninguno) y el resto
     * como códigos conocidos, sin repetir y ordenados.
     *
     * @param requested asistentes pedidos, puede ser {@code null}
     * @return valor de la columna
     */
    public static String fromRequest(List<String> requested) {
        if (requested == null) {
            return null;
        }
        return requested.stream()
                .filter(role -> role != null && CATALOG.contains(role))
                .distinct()
                .sorted()
                .collect(Collectors.joining(SEPARATOR));
    }

    /**
     * Columna al wire: {@code null} queda {@code null} (sin override), la cadena
     * vacía queda como lista vacía y el resto se separa.
     *
     * @param stored valor guardado, puede ser {@code null}
     * @return asistentes del nodo, o {@code null} si no hay override
     */
    // El null no es una lista vacía: null = sin override (hereda el desafío) y
    // la lista vacía = el docente no habilita ninguno.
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
                .filter(role -> !role.isEmpty())
                .toList();
    }
}
