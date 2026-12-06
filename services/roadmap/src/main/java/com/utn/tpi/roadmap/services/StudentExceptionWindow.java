package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.dtos.GateDtos.StudentException;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.StudentNodeExceptionEntity;
import com.utn.tpi.roadmap.models.AvailabilityWindow;

import java.time.Instant;

/**
 * Ventana y vista de la excepción de un alumno, compartidas por gate y evaluador.
 * Con fin propio reemplaza la intersección de sección y nodo y descarta el inicio.
 * Progreso, calendario y disponibilidad usan la misma excepción vigente.
 */
final class StudentExceptionWindow {

    private StudentExceptionWindow() {
    }

    /**
     * Ventana efectiva del alumno en el nodo.
     * @param node nodo evaluado
     * @param exception excepción viva del alumno, o null
     * @return la ventana efectiva
     */
    static AvailabilityWindow of(NodeEntity node, StudentNodeExceptionEntity exception) {
        if (exception != null && exception.getAvailableUntil() != null) {
            return new AvailabilityWindow(null, exception.getAvailableUntil());
        }
        return AvailabilityWindow.of(node.getSection().getAvailableFrom(), node.getSection().getAvailableUntil(),
                node.getAvailableFrom(), node.getAvailableUntil());
    }

    /**
     * Fin efectivo de la ventana del alumno.
     * @param node nodo
     * @param exception excepción viva, o null
     * @return el fin de la ventana, o null si no tiene cierre
     */
    static Instant effectiveUntil(NodeEntity node, StudentNodeExceptionEntity exception) {
        return of(node, exception).until();
    }

    /**
     * Excepción como la ve el gate: solo ventana e intentos.
     * @param exception excepción viva, o null
     * @return la vista para el gate, o null si no hay excepción
     */
    static StudentException viewOf(StudentNodeExceptionEntity exception) {
        if (exception == null) {
            return null;
        }
        return new StudentException(exception.getAvailableUntil(), exception.getAllowedRetries());
    }
}
