package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.telemetry.TelemetryBatchRequest;
import ar.edu.utn.frc.tup.p4.dtos.telemetry.TelemetryBatchRequest.TelemetryEventRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

/**
 * HU113: valida la forma de cada hecho del lote (secuencia e instante UTC) y delega sus datos en
 * {@link TelemetryEventData}.
 */
@Component
@SuppressWarnings("PMD.AtLeastOneConstructor")
public class TelemetryPayloadValidator {

    /**
     * Valida los eventos y devuelve sus instantes en el mismo orden del lote.
     * @param request lote recibido
     * @return instantes UTC validados
     */
    public List<Instant> validate(final TelemetryBatchRequest request) {
        final List<Instant> timestamps = new ArrayList<>(request.events().size());
        for (final TelemetryEventRequest event : request.events()) {
            if (event.seq() < 0) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "seq: debe ser no negativo");
            }
            timestamps.add(validateEvent(event));
        }
        return timestamps;
    }

    private Instant validateEvent(final TelemetryEventRequest event) {
        final Instant timestamp;
        try {
            timestamp = Instant.parse(event.clientTs());
            if (!event.clientTs().endsWith("Z")) {
                throw new DateTimeParseException("timestamp sin UTC", event.clientTs(), 0);
            }
        } catch (DateTimeParseException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "client_ts: debe ser un instante UTC ISO-8601", exception);
        }
        TelemetryEventData.validate(event.type(), event.data());
        return timestamp;
    }
}
