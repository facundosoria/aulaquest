package com.utn.tpi.roadmap.clients.courses;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Restricción de acceso de una unidad de Courses (acta T-10.1 §3.4/§4).
 * @param operator cómo se combinan todas las condiciones
 * @param groupIds comisiones exigidas; vacío = sin condición {@code GROUP}
 * @param dateWindows ventanas exigidas; vacío = sin condición {@code DATE}
 */
public record SectionGroupRestriction(Operator operator, List<UUID> groupIds, List<DateWindow> dateWindows) {

    /** Sección sin condiciones: la ven todas. */
    public static final SectionGroupRestriction NONE = new SectionGroupRestriction(Operator.ALL, List.of());

    /**
     * Restricción sin condiciones {@code DATE}.
     * @param restrictionOperator cómo se combinan las condiciones
     * @param restrictionGroupIds comisiones exigidas
     */
    public SectionGroupRestriction(Operator restrictionOperator, List<UUID> restrictionGroupIds) {
        this(restrictionOperator, restrictionGroupIds, List.of());
    }

    /** Copia defensiva de las condiciones. */
    public SectionGroupRestriction {
        groupIds = List.copyOf(groupIds);
        dateWindows = List.copyOf(dateWindows);
    }

    /**
     * Indica si el objetivo está limitado a ciertas comisiones.
     * @return true si tiene al menos una condición {@code GROUP}
     */
    public boolean restrictsByGroup() {
        return !groupIds.isEmpty();
    }

    /**
     * Indica si el objetivo tiene alguna ventana {@code DATE}.
     * @return true si tiene al menos una condición {@code DATE}
     */
    public boolean hasDateWindows() {
        return !dateWindows.isEmpty();
    }

    /** Operador de Courses sobre las condiciones del objetivo. */
    public enum Operator {

        /** Deben cumplirse todas las condiciones. */
        ALL,

        /** Alcanza con cumplir una. */
        ANY
    }

    /**
     * Ventana de una condición {@code DATE}, en la zona configurada del cliente
     * (acta T-10.1 §3.6). Un extremo {@code null} es abierto.
     * @param from apertura, inclusive; {@code null} = sin límite inferior
     * @param until cierre, exclusivo; {@code null} = sin límite superior
     */
    public record DateWindow(LocalDateTime from, LocalDateTime until) {

        /**
         * Indica si el instante cae dentro de la ventana: apertura inclusiva y
         * cierre exclusivo.
         * @param now instante de evaluación en la zona de Courses
         * @return true si la ventana está abierta en ese instante
         */
        public boolean satisfiedAt(LocalDateTime now) {
            if (from != null && now.isBefore(from)) {
                return false;
            }
            return until == null || now.isBefore(until);
        }
    }
}
