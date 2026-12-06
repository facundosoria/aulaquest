package com.utn.tpi.roadmap.clients;

import java.time.Duration;

/**
 * Tiempo total de una lectura paginada. El timeout de cada llamada no alcanza:
 * con 100 páginas de 2 s, una lectura lenta puede tardar 200 s sin que ninguna
 * llamada falle. Se comprueba entre páginas, así que el peor caso es este límite
 * más el timeout de la última llamada.
 */
public final class ReadDeadline {

    /** Inicio de la lectura, en el reloj monótono. */
    private final long startNanos;

    /** Tiempo total disponible, en nanosegundos. */
    private final long budgetNanos;

    private ReadDeadline(long start, long budget) {
        this.startNanos = start;
        this.budgetNanos = budget;
    }

    /**
     * Empieza a contar el tiempo de una lectura.
     * @param budget tiempo total disponible
     * @return el límite de esta lectura
     */
    public static ReadDeadline after(Duration budget) {
        return new ReadDeadline(System.nanoTime(), budget.toNanos());
    }

    /**
     * Indica si ya no hay tiempo para pedir otra página.
     * @return true si se consumió todo el tiempo disponible
     */
    public boolean expired() {
        return System.nanoTime() - startNanos >= budgetNanos;
    }
}
