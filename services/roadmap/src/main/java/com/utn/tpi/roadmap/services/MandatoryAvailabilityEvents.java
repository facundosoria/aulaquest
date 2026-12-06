package com.utn.tpi.roadmap.services;

import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Pide el recálculo de disponibilidad después del commit de la operación que
 * lo originó (#252). Así un fallo al consultar Courses o al persistir el
 * evento no revierte el XP, el completado ni la matrícula.
 *
 * <p>Este bean solo publica: no depende del recalculador, para no cerrar el
 * ciclo {@code CourseCohortSyncService -> EnrollmentResolver} durante el
 * armado del contexto. El listener vive en
 * {@link MandatoryAvailabilityEventListener}.</p>
 */
@Component
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class MandatoryAvailabilityEvents {

    /** Publicador de eventos de aplicación. */
    private final ApplicationEventPublisher publisher;

    /**
     * Encola un recálculo para cuando confirme la transacción actual.
     *
     * @param courseCohortId cohorte escolar
     * @param studentId estudiante
     */
    public void request(UUID courseCohortId, UUID studentId) {
        publisher.publishEvent(new Requested(courseCohortId, studentId));
    }

    /**
     * Pedido de recálculo de un estudiante en una cohorte.
     *
     * @param courseCohortId cohorte escolar
     * @param studentId estudiante
     */
    public record Requested(UUID courseCohortId, UUID studentId) {
    }
}
