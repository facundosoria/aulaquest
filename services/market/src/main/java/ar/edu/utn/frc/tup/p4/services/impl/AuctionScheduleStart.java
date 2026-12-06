package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.exceptions.InvalidRequestException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import tools.jackson.databind.JsonNode;

import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.Map;

/**
 * Wire parsing of {@code scheduled_start_at}, shared by the edition and the
 * scheduling (US-8394 T02).
 */
final class AuctionScheduleStart {

    private AuctionScheduleStart() {
    }

    /**
     * Parses an informed {@code scheduled_start_at} value.
     * @param value body value, or {@code null} when the field is absent
     * @return the scheduled opening
     */
    static LocalDateTime parse(JsonNode value) {
        if (value == null || value.isNull()) {
            throw invalidStart(MarketErrorCode.VALIDATION_REQUIRED, null);
        }
        if (!value.isTextual()) {
            throw invalidStart(MarketErrorCode.VALIDATION_INVALID_FORMAT, null);
        }
        try {
            return LocalDateTime.parse(value.asText());
        } catch (DateTimeParseException ex) {
            throw invalidStart(MarketErrorCode.VALIDATION_INVALID_FORMAT, ex);
        }
    }

    private static InvalidRequestException invalidStart(MarketErrorCode code, Throwable cause) {
        return new InvalidRequestException(AuctionScheduleValidator.SCHEDULED_START_FIELD,
                "La fecha de inicio programada es obligatoria y debe tener formato ISO-8601.", code, Map.of(), cause);
    }
}
