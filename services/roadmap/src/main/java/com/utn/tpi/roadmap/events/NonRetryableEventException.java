package com.utn.tpi.roadmap.events;

/**
 * Error al procesar un evento que no mejora reintentando: envelope
 * malformado, {@code eventVersion} inválido, alumno no matriculado, nodo o
 * desafío ajenos al curso. {@link KafkaConsumerConfig} la clasifica como no
 * reintentable: va directo a la DLT del dominio origen sin reintentos (§8).
 */
public class NonRetryableEventException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /**
     * Crea el error con el mensaje ya resuelto de {@code messages.properties}
     * (i18n por diseño, RF-NFR-07).
     * @param message texto del error
     */
    public NonRetryableEventException(String message) {
        super(message);
    }

    /**
     * Crea el error con causa, para fallos de transporte (parseo) que
     * {@code EventParser} clasifica como no reintentables.
     * @param message texto técnico del error
     * @param cause causa original del fallo
     */
    public NonRetryableEventException(String message, Throwable cause) {
        super(message, cause);
    }
}
