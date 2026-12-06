package com.utn.tpi.roadmap.support;

import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogUnavailableException;
import com.utn.tpi.roadmap.clients.motor.MotorChallenge;
import com.utn.tpi.roadmap.clients.motor.MotorChallengeDetail;
import com.utn.tpi.roadmap.models.NodeType;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Doble fijo del catálogo del Motor para escenarios BDD del editor.
 * Los pasos Cucumber no procesan {@code @MockitoBean}: este doble mutable
 * se registra {@code @Primary} en {@code BddSpringConfiguration} y cada
 * escenario fija el modo antes de actuar.
 */
public final class FixedMotorCatalogClient implements MotorCatalogClient {

    /** Modos del doble: conocido, desconocido o caído. */
    public enum Mode {

        /** El Motor conoce el desafío. */
        PUBLISHED,

        /** El Motor no conoce el desafío. */
        UNKNOWN,

        /** El Motor no responde. */
        DOWN
    }

    /** Modo vigente; arranca publicado. */
    private final AtomicReference<Mode> mode = new AtomicReference<>(Mode.PUBLISHED);

    /** Profesor autenticado dueño de los desafíos publicados. */
    private final AtomicReference<UUID> owner = new AtomicReference<>();

    /** Desafíos publicados registrados por los pasos. */
    private final ConcurrentMap<UUID, MotorChallengeDetail> published = new ConcurrentHashMap<>();

    @Override
    public boolean existsChallenge(UUID challengeId) {
        return switch (mode.get()) {
            case PUBLISHED -> true;
            case UNKNOWN -> false;
            case DOWN -> throw new MotorCatalogUnavailableException(
                    new IllegalStateException("Motor caído en escenario BDD"));
        };
    }

    @Override
    public Optional<MotorChallengeDetail> findChallenge(UUID challengeId) {
        return switch (mode.get()) {
            case PUBLISHED -> Optional.of(published.getOrDefault(challengeId,
                    new MotorChallengeDetail(challengeId, "PUBLISHED", NodeType.PRACTICAL_CHALLENGE, owner.get())));
            case UNKNOWN -> Optional.empty();
            case DOWN -> throw new MotorCatalogUnavailableException(
                    new IllegalStateException("Motor caído en escenario BDD"));
        };
    }

    @Override
    public List<MotorChallenge> fetchPublishedChallenges() {
        return switch (mode.get()) {
            case PUBLISHED, UNKNOWN -> published.values().stream()
                    .map(detail -> new MotorChallenge(detail.id(), detail.nodeType(), null, null, detail.authorId()))
                    .toList();
            case DOWN -> throw new MotorCatalogUnavailableException(
                    new IllegalStateException("Motor caído en escenario BDD"));
        };
    }

    @Override
    public List<MotorChallenge> lookupChallenges(List<UUID> challengeIds) {
        if (challengeIds == null || challengeIds.isEmpty()) {
            return List.of();
        }
        return switch (mode.get()) {
            case PUBLISHED -> challengeIds.stream()
                    .distinct()
                    .map(id -> {
                        MotorChallengeDetail detail = published.get(id);
                        if (detail != null) {
                            return new MotorChallenge(id, detail.nodeType(), null, null, detail.authorId());
                        }
                        return new MotorChallenge(id, NodeType.PRACTICAL_CHALLENGE, null, null, owner.get());
                    })
                    .toList();
            case UNKNOWN -> challengeIds.stream()
                    .distinct()
                    .filter(published::containsKey)
                    .map(published::get)
                    .map(detail -> new MotorChallenge(detail.id(), detail.nodeType(), null, null, detail.authorId()))
                    .toList();
            case DOWN -> throw new MotorCatalogUnavailableException(
                    new IllegalStateException("Motor caído en escenario BDD"));
        };
    }

    /**
     * Fija el modo del doble.
     * @param mode modo a usar desde ahora
     */
    public void setMode(Mode mode) {
        this.mode.set(mode);
    }

    /**
     * Fija el profesor dueño de los desafíos publicados.
     * @param professorId profesor autenticado
     */
    public void setOwner(UUID professorId) {
        this.owner.set(professorId);
    }

    /**
     * Registra un desafío publicado del profesor para el detalle del catálogo.
     * @param challengeId identificador del desafío
     * @param type tipo de nodo del desafío
     * @param authorId autor del desafío
     */
    public void publish(UUID challengeId, NodeType type, UUID authorId) {
        this.owner.set(authorId);
        this.published.put(challengeId, new MotorChallengeDetail(challengeId, "PUBLISHED", type, authorId));
    }
}
