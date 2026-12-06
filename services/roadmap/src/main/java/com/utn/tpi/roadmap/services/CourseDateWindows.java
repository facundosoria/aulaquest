package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.clients.courses.SectionGroupRestriction;
import com.utn.tpi.roadmap.clients.courses.SectionGroupRestriction.DateWindow;
import com.utn.tpi.roadmap.clients.courses.SectionGroupRestriction.Operator;
import com.utn.tpi.roadmap.models.AvailabilityWindow;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Ventana temporal que imponen las condiciones {@code DATE} de una sección de
 * Courses (HU-44, #269), con la misma lógica que el gate: {@code ALL} interseca
 * las fechas y {@code ANY} toma la envolvente. La comparten la ventana del
 * desafío por cohorte y los próximos desafíos del alumno.
 */
@SuppressWarnings("PMD.CommentSize")
public final class CourseDateWindows {

    private CourseDateWindows() {
    }

    /**
     * Ventana de la sección para toda la cohorte. Con {@code ANY} y condición
     * por comisión no hay cierre global (la comisión puede habilitar sin fecha):
     * esa combinación la evalúa el gate por alumno.
     * @param restriction restricción de la sección, o null si no tiene
     * @param zone zona de las condiciones DATE
     * @return la ventana, o null si Courses no limita por fecha
     */
    public static AvailabilityWindow cohortWindow(SectionGroupRestriction restriction, ZoneId zone) {
        if (restriction == null || restriction.operator() == Operator.ANY && restriction.restrictsByGroup()) {
            return null;
        }
        return datesWindow(restriction, zone);
    }

    /**
     * Ventana de la sección para un alumno. Con {@code ANY}, estar en una de
     * las comisiones habilitadas alcanza y la fecha deja de importar; si no
     * está, rigen solo las fechas.
     * @param restriction restricción de la sección, o null si no tiene
     * @param zone zona de las condiciones DATE
     * @param studentGroupIds comisiones del alumno
     * @return la ventana, o null si Courses no limita por fecha a ese alumno
     */
    public static AvailabilityWindow studentWindow(SectionGroupRestriction restriction, ZoneId zone,
                                                   Set<UUID> studentGroupIds) {
        if (restriction == null) {
            return null;
        }
        if (restriction.operator() == Operator.ANY && restriction.restrictsByGroup()
                && restriction.groupIds().stream().anyMatch(studentGroupIds::contains)) {
            return null;
        }
        return datesWindow(restriction, zone);
    }

    private static AvailabilityWindow datesWindow(SectionGroupRestriction restriction, ZoneId zone) {
        List<DateWindow> windows = restriction.dateWindows();
        if (windows.isEmpty()) {
            return null;
        }
        return restriction.operator() == Operator.ANY ? anyWindow(windows, zone) : allWindow(windows, zone);
    }

    private static AvailabilityWindow anyWindow(List<DateWindow> windows, ZoneId zone) {
        LocalDateTime minFrom = null;
        boolean anyFromNull = false;
        LocalDateTime maxUntil = null;
        boolean anyUntilNull = false;
        for (DateWindow window : windows) {
            if (window.from() == null) {
                anyFromNull = true;
            } else if (minFrom == null || window.from().isBefore(minFrom)) {
                minFrom = window.from();
            }
            if (window.until() == null) {
                anyUntilNull = true;
            } else if (maxUntil == null || window.until().isAfter(maxUntil)) {
                maxUntil = window.until();
            }
        }
        return new AvailabilityWindow(toInstant(anyFromNull ? null : minFrom, zone),
                toInstant(anyUntilNull ? null : maxUntil, zone));
    }

    private static AvailabilityWindow allWindow(List<DateWindow> windows, ZoneId zone) {
        LocalDateTime maxFrom = null;
        LocalDateTime minUntil = null;
        for (DateWindow window : windows) {
            if (window.from() != null && (maxFrom == null || window.from().isAfter(maxFrom))) {
                maxFrom = window.from();
            }
            if (window.until() != null && (minUntil == null || window.until().isBefore(minUntil))) {
                minUntil = window.until();
            }
        }
        return new AvailabilityWindow(toInstant(maxFrom, zone), toInstant(minUntil, zone));
    }

    private static Instant toInstant(LocalDateTime value, ZoneId zone) {
        return value == null ? null : value.atZone(zone).toInstant();
    }
}
