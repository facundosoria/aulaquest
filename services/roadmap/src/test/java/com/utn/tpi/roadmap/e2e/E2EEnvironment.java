package com.utn.tpi.roadmap.e2e;

import java.util.Locale;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Contrato de entorno del harness E2E: todo se lee de variables
 * {@code E2E_*}, con la system property equivalente (mismo nombre o su forma
 * en minúsculas con puntos, p. ej. {@code E2E_GATEWAY} y {@code e2e.gateway}).
 *
 * <p>Los datos sensibles (credenciales, cookies, bootstrap de Kafka) nunca se
 * versionan: se inyectan por entorno. Cuando falta un valor obligatorio el
 * escenario se <b>salta</b> con {@link org.junit.jupiter.api.Assumptions}, no
 * falla, para que la suite siga verde sin entorno integrado.
 */
final class E2EEnvironment {

    private E2EEnvironment() {
    }

    /**
     * @param name variable de entorno (por ejemplo {@code E2E_GATEWAY})
     * @return su valor, o {@code null} si no está definida
     */
    static String get(String name) {
        String value = System.getProperty(name);
        if (isBlank(value)) {
            value = System.getProperty(name.toLowerCase(Locale.ROOT).replace('_', '.'));
        }
        if (isBlank(value)) {
            value = System.getenv(name);
        }
        return isBlank(value) ? null : value.strip();
    }

    /**
     * @param name variable de entorno
     * @param fallback valor a usar si no está definida
     * @return el valor configurado, o el fallback
     */
    static String get(String name, String fallback) {
        String value = get(name);
        return value == null ? fallback : value;
    }

    /**
     * @param name variable de entorno obligatoria
     * @return su valor
     */
    static String required(String name) {
        String value = get(name);
        assumeTrue(value != null, "Sin entorno E2E: falta " + name);
        return value;
    }

    /**
     * Exige la primera variable definida de una lista de alternativas.
     * @param names variables aceptadas en orden de prioridad
     * @return el valor de la primera definida
     */
    static String firstRequired(String... names) {
        for (String name : names) {
            String value = get(name);
            if (value != null) {
                return value;
            }
        }
        assumeTrue(false, "Sin entorno E2E: falta alguna de " + String.join(", ", names));
        return null;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
