package com.utn.tpi.roadmap.models;

/**
 * Claves de dificultad de PAR-01 en el nodo.
 * <p>Los valores históricos del enum ({@code BASIC}, {@code MEDIUM}, {@code ADVANCED})
 * se normalizan a las claves de PAR-01 ({@code easy}, {@code medium}, {@code hard}).
 * Una clave custom se conserva tal como la publica Courses.</p>
 */
@SuppressWarnings("PMD.CommentSize")
public final class DifficultyKey {

    private DifficultyKey() {
    }

    /**
     * Normaliza una clave histórica o custom.
     * @param key clave pedida o guardada
     * @return la clave de PAR-01, o null si no vino
     */
    public static String normalize(String key) {
        if (key == null) {
            return null;
        }
        return switch (key) {
            case "BASIC" -> "easy";
            case "MEDIUM" -> "medium";
            case "ADVANCED" -> "hard";
            default -> key;
        };
    }

    /**
     * Traduce una clave guardada a la representación del wire. Las claves base vuelven al
     * enum histórico para no romper a los consumidores vigentes; una custom viaja tal cual.
     * @param key clave guardada
     * @return {@code BASIC}/{@code MEDIUM}/{@code ADVANCED}, la clave custom, o null
     */
    public static String toWire(String key) {
        if (key == null) {
            return null;
        }
        return switch (key) {
            case "easy" -> "BASIC";
            case "medium" -> "MEDIUM";
            case "hard" -> "ADVANCED";
            default -> key;
        };
    }
}
