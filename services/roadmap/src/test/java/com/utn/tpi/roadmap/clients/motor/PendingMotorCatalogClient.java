package com.utn.tpi.roadmap.clients.motor;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Doble pendiente hasta el acta con el Motor (endpoint y auth): siempre
 * señala indisponibilidad para que nadie lo confunda con un catálogo
 * vacío. Los consumidores degradan sin bloquear (RF-NFR-04): el alta
 * sigue, con aviso en el log, hasta que llegue el cliente real.
 */
public final class PendingMotorCatalogClient implements MotorCatalogClient {

    private static final Logger LOG = LoggerFactory.getLogger(PendingMotorCatalogClient.class);

    /** Configuración externa, para el mensaje de diagnóstico. */
    private final MotorCatalogProperties properties;

    public PendingMotorCatalogClient(MotorCatalogProperties properties) {
        this.properties = properties;
    }

    @Override
    public boolean existsChallenge(UUID challengeId) {
        LOG.warn("Catálogo del Motor pendiente de acta ({}): no se pudo validar el desafío {}",
                properties.existsPath(), challengeId);
        throw new MotorCatalogUnavailableException(
                new IllegalStateException("Sin acta con el Motor: " + properties.existsPath()));
    }

    @Override
    public Optional<MotorChallengeDetail> findChallenge(UUID challengeId) {
        LOG.warn("Catálogo del Motor pendiente de acta ({}): no se pudo leer el desafío {}",
                properties.existsPath(), challengeId);
        throw new MotorCatalogUnavailableException(
                new IllegalStateException("Sin acta con el Motor: " + properties.existsPath()));
    }

    @Override
    public List<MotorChallenge> fetchPublishedChallenges() {
        LOG.warn("Catálogo del Motor pendiente de acta ({}): no hay pool de desafíos", properties.poolPath());
        throw new MotorCatalogUnavailableException(
                new IllegalStateException("Sin acta con el Motor: " + properties.poolPath()));
    }

    @Override
    public List<MotorChallenge> lookupChallenges(List<UUID> challengeIds) {
        if (challengeIds == null || challengeIds.isEmpty()) {
            return List.of();
        }
        LOG.warn("Catálogo del Motor pendiente de acta ({}): no hay lookup de desafíos", properties.poolPath());
        throw new MotorCatalogUnavailableException(
                new IllegalStateException("Sin acta con el Motor: " + properties.poolPath()));
    }
}
