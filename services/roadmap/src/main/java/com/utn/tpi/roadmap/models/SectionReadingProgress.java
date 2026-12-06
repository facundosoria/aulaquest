package com.utn.tpi.roadmap.models;

import lombok.Builder;
import lombok.Value;

/**
 * Avance de lectura obligatoria de una sección para un estudiante (HU-06, T-06.3):
 * cuántos nodos de contenido obligatorios tiene la sección y cuántos de esos
 * ya leyó. Se usa para mostrar el avance de lectura de la unidad y calcular
 * su finalización obligatoria.
 */
@Value
@Builder
public class SectionReadingProgress {

    /** Nodos de contenido obligatorios que tiene la sección. */
    private int mandatoryTotal;

    /** Cuántos de esos nodos ya leyó el estudiante. */
    private int readCount;

    /**
     * Si el estudiante ya leyó todo el contenido obligatorio de la sección.
     * Una sección sin contenido obligatorio está completa por vacuidad.
     * @return true si no falta ninguna lectura
     */
    public boolean isComplete() {
        return readCount >= mandatoryTotal;
    }
}
