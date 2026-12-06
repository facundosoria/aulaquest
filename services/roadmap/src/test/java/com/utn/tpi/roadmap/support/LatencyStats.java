package com.utn.tpi.roadmap.support;

import java.util.Arrays;
import java.util.Locale;

/**
 * Percentiles de latencia con interpolación lineal entre vecinos (el método de k6), para que el P95
 * medido en proceso y el de k6 se calculen igual.
 */
public final class LatencyStats {

    private static final double NANOS_PER_MILLI = 1_000_000.0;

    private LatencyStats() {
    }

    /**
     * Percentil de unas muestras, en cualquier orden; no modifica el arreglo recibido.
     *
     * @param samples muestras, al menos una
     * @param percentile entre 0 y 100
     * @return el valor interpolado entre las dos muestras que rodean al rango
     */
    public static double percentile(double[] samples, double percentile) {
        if (samples.length == 0) {
            throw new IllegalArgumentException("Sin muestras no hay percentil");
        }
        if (percentile < 0 || percentile > 100) {
            throw new IllegalArgumentException("El percentil va de 0 a 100: " + percentile);
        }
        double[] sorted = samples.clone();
        Arrays.sort(sorted);
        double rank = percentile / 100.0 * (sorted.length - 1);
        int below = (int) Math.floor(rank);
        int above = (int) Math.ceil(rank);
        return sorted[below] + (sorted[above] - sorted[below]) * (rank - below);
    }

    /**
     * Resume una corrida.
     *
     * @param nanos duración de cada consulta, en nanosegundos
     * @return cantidad, P50, P95, P99 y máximo, en milisegundos
     */
    public static Summary summarize(long[] nanos) {
        double[] millis = Arrays.stream(nanos).mapToDouble(value -> value / NANOS_PER_MILLI).toArray();
        return new Summary(millis.length, percentile(millis, 50), percentile(millis, 95),
                percentile(millis, 99), percentile(millis, 100));
    }

    /**
     * Resumen de una corrida.
     *
     * @param count consultas medidas
     * @param p50 mediana, en milisegundos
     * @param p95 percentil 95, en milisegundos
     * @param p99 percentil 99, en milisegundos
     * @param max la más lenta, en milisegundos
     */
    public record Summary(int count, double p50, double p95, double p99, double max) {

        /** @return una línea legible, con punto decimal sin importar el idioma de la máquina */
        public String line() {
            return String.format(Locale.ROOT, "n=%d p50=%.2f ms p95=%.2f ms p99=%.2f ms max=%.2f ms",
                    count, p50, p95, p99, max);
        }
    }
}
