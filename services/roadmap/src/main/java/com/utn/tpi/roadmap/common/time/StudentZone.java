package com.utn.tpi.roadmap.common.time;

import java.time.ZoneId;

/**
 * Zonas horarias del dominio. Los cursos no traen zona propia de Courses,
 * así que el día calendario de los alumnos se corta en Argentina, igual que
 * las restricciones por fecha de Courses y los criterios de insignias.
 */
public final class StudentZone {

    /** Día calendario de los alumnos: de 00:00 a 23:59 en Argentina. */
    public static final ZoneId ID = ZoneId.of("America/Argentina/Buenos_Aires");

    /** No instanciable. */
    private StudentZone() {
    }
}
