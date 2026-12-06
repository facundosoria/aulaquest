package com.utn.tpi.roadmap.services;

import lombok.NoArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.function.Supplier;

/**
 * Lee el ranking sobre una sola foto de la base (T-25.2). Las vistas leen
 * primero lo que viene por red (Accounting, Backoffice) y recién después
 * abren acá la transacción de solo lectura: las consultas del orden y de los
 * datos por fila ven los mismos XP, insignias y completados, y la conexión
 * no queda retenida mientras se espera a otro servicio.
 */
@Component
@NoArgsConstructor
public class RankingSnapshot {

    /**
     * Ejecuta las lecturas dentro de una transacción de solo lectura.
     * @param reads consultas a la base, sin llamadas de red
     * @param <T> resultado de las lecturas
     * @return lo que devuelvan las lecturas
     */
    @Transactional(readOnly = true)
    public <T> T read(Supplier<T> reads) {
        return reads.get();
    }
}
