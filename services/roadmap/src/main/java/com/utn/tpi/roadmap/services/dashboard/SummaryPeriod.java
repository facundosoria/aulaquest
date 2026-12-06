package com.utn.tpi.roadmap.services.dashboard;

import com.utn.tpi.roadmap.common.time.StudentZone;
import com.utn.tpi.roadmap.common.web.ApiException;
import java.time.Instant;
import java.time.LocalDate;
import org.springframework.http.HttpStatus;

/** Rango inclusivo de fechas de StudentZone sobre el que se calcula el resumen de cohorte (#355).
 * Usa el mismo tope y el mismo código de error que xp-timeline, para que el Backoffice valide
 * los dos selectores de período con una sola regla.
 * @param from primer día incluido
 * @param to último día incluido
 */
@SuppressWarnings("PMD.CommentSize")
public record SummaryPeriod(LocalDate from, LocalDate to) {
    /** Máximo de semanas del rango, igual que xp-timeline. */
    public static final int MAX_RANGE_WEEKS = 53;

    /** Valida el rango al construirlo.
     * @throws ApiException 400 timeline.range-invalid si falta una fecha, está invertido o supera 53 semanas
     */
    public SummaryPeriod {
        if (from == null || to == null || from.isAfter(to) || from.isBefore(to.minusWeeks(MAX_RANGE_WEEKS))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "timeline.range-invalid");
        }
    }

    /** Arma el período desde los parámetros opcionales del request.
     * @param from inicio pedido; obligatorio si se pide un fin
     * @param to fin pedido; sin él, el rango termina hoy
     * @param today fecha actual en StudentZone
     * @return el período, o null si no se pidió ninguno
     * @throws ApiException 400 timeline.range-invalid si el rango no es válido
     */
    public static SummaryPeriod of(LocalDate from, LocalDate to, LocalDate today) {
        if (from == null && to == null) {
            return null;
        }
        return new SummaryPeriod(from, to == null ? today : to);
    }

    /** Primer instante incluido: la medianoche de StudentZone de from.
     * @return inicio inclusivo
     */
    public Instant start() {
        return from.atStartOfDay(StudentZone.ID).toInstant();
    }

    /** Primer instante excluido: la medianoche de StudentZone del día siguiente a to.
     * @return fin exclusivo
     */
    public Instant end() {
        return to.plusDays(1).atStartOfDay(StudentZone.ID).toInstant();
    }
}
