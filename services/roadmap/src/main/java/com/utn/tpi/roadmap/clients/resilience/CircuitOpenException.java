package com.utn.tpi.roadmap.clients.resilience;

import java.io.IOException;

/**
 * El circuito del destino está abierto y la llamada no salió. Extiende
 * {@link IOException} a propósito: {@code RestClient} la convierte en
 * {@code RestClientException}, que los clientes ya traducen a indisponibilidad.
 */
public class CircuitOpenException extends IOException {

    private static final long serialVersionUID = 1L;

    /**
     * Crea la excepción.
     * @param breakerName destino con el circuito abierto
     */
    public CircuitOpenException(String breakerName) {
        super("Circuito abierto hacia " + breakerName);
    }
}
