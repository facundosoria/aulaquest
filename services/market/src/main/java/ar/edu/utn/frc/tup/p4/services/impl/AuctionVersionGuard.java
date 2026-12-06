package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionVersionConflictException;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidRequestException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import org.springframework.dao.OptimisticLockingFailureException;
import tools.jackson.databind.JsonNode;

import java.util.Map;
import java.util.Objects;

/**
 * Optimistic concurrency of auction writes (US-8394 T02): every edit,
 * schedule and cancel sends the {@code version} it read in the body, and a
 * mismatch is a 409 that changes nothing.
 */
public final class AuctionVersionGuard {

    /** Wire key of the optimistic version in a write body. */
    public static final String VERSION_FIELD = "version";

    private AuctionVersionGuard() {
    }

    /**
     * Reads the mandatory {@code version} of a write body.
     * @param body JSON object sent by the client
     * @return non-negative version the client read
     */
    public static long requireVersion(JsonNode body) {
        if (body == null || !body.isObject()) {
            throw invalid("body", MarketErrorCode.VALIDATION_INVALID_FORMAT, Map.of());
        }
        JsonNode version = body.get(VERSION_FIELD);
        if (version == null || version.isNull()) {
            throw invalid(VERSION_FIELD, MarketErrorCode.VALIDATION_REQUIRED, Map.of());
        }
        if (!version.isIntegralNumber() || !version.canConvertToLong()) {
            throw invalid(VERSION_FIELD, MarketErrorCode.VALIDATION_INVALID_FORMAT, Map.of());
        }
        if (version.asLong() < 0) {
            throw invalid(VERSION_FIELD, MarketErrorCode.VALIDATION_OUT_OF_RANGE, Map.of("min", 0));
        }
        return version.asLong();
    }

    /**
     * Rejects a write prepared from another version of the auction, before
     * anything changes.
     * @param auction loaded auction
     * @param expectedVersion version sent by the client
     */
    public static void requireMatch(AuctionEntity auction, long expectedVersion) {
        if (!Objects.equals(auction.getVersion(), expectedVersion)) {
            throw new AuctionVersionConflictException(auction.getVersion(), null);
        }
    }

    /**
     * Maps a concurrent write detected at flush time to the same conflict.
     * @param cause optimistic locking failure raised by the persistence layer
     * @return conflict to throw
     */
    public static AuctionVersionConflictException lostUpdate(OptimisticLockingFailureException cause) {
        return new AuctionVersionConflictException(null, cause);
    }

    private static InvalidRequestException invalid(String field, MarketErrorCode code, Map<String, Object> params) {
        return new InvalidRequestException(field, "La versión de la subasta es obligatoria y debe ser un entero.",
                code, params);
    }
}
