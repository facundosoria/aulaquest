package com.utn.tpi.roadmap.models;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Íconos válidos para una insignia: los {@link IconKey} genéricos más el arte
 * de hito de XP, nivel y racha. Es aparte de {@link IconKey} porque ese
 * catálogo es de los desafíos (HU-43) y no debe ampliarse por las insignias.
 * Los códigos de arte van en minúsculas porque así los guarda la semilla
 * de las insignias del sistema (V17, V61) y así los resuelve el front.
 */
public final class BadgeIconKey {

    /** Arte de hito de XP, nivel y racha. */
    private static final Set<String> ART = Set.of(
            "badge_milestone_xp_bronze",
            "badge_milestone_xp_silver",
            "badge_milestone_xp_gold",
            "badge_level_up",
            "badge_streak_flame",
            "badge_first_steps",
            "badge_explorer",
            "badge_marathon",
            "badge_pioneer",
            "badge_perfect_section",
            "badge_first_try",
            "badge_second_chance",
            "badge_elite_zone",
            "badge_boss",
            "badge_event",
            "badge_ide_tutorial");

    /** Todos los códigos aceptados. */
    private static final Set<String> VALID = allowed();

    private BadgeIconKey() {
    }

    /**
     * Indica si el código es un ícono permitido para una insignia.
     * @param code código recibido
     * @return {@code true} si está en el catálogo
     */
    public static boolean isValid(String code) {
        return code != null && VALID.contains(code);
    }

    /**
     * Arma el conjunto de códigos aceptados.
     * @return genéricos más arte
     */
    private static Set<String> allowed() {
        Set<String> all = new LinkedHashSet<>();
        Arrays.stream(IconKey.values()).forEach(k -> all.add(k.name()));
        all.addAll(ART);
        return Set.copyOf(all);
    }
}
