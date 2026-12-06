package com.utn.tpi.roadmap.services;

import com.github.benmanes.caffeine.cache.CacheLoader;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.LoadingCache;
import com.github.benmanes.caffeine.cache.Ticker;
import com.utn.tpi.roadmap.clients.motor.MotorGrade;
import com.utn.tpi.roadmap.clients.motor.MotorGradesClient;
import com.utn.tpi.roadmap.clients.motor.MotorGradesUnavailableException;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.models.RankingScoreSource;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Nota del ranking por notas leída del Motor, la fuente oficial: aplica las
 * rectificaciones y la regla de agregación del curso. Con
 * {@code app.ranking.score-source=LOCAL} (por defecto) no se usa y el ranking
 * sigue con el promedio de mejores notas de {@code xp_movement}.
 *
 * <p>Se usa en dos pasos: {@link #challengeScopeOf} lee el alcance en la base
 * (desafíos vinculados del ámbito, el mismo filtro que los obligatorios del
 * ranking) y {@link #scoresOf} le pide las notas al Motor por red, sin
 * transacción abierta. El resultado, nota o falla, queda en una caché por
 * organización, ámbito y alcance.
 *
 * <p>Pasado el TTL se sigue sirviendo lo anterior mientras se recarga en
 * segundo plano. Si la recarga falla y había notas, se conservan las notas: una
 * caída corta del Motor no tira el ranking a la nota local. Las notas nunca se
 * sirven con más edad que {@code max-stale}, contada desde que se leyeron del
 * Motor y no desde la última recarga. La recarga corre en hilos virtuales
 * propios, no en el pool común de la JVM, porque espera una llamada HTTP.
 */
@Slf4j
@Component
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
public class RankingMotorScores {

    /** Prefijo de los hilos de la recarga, para reconocerlos en un volcado de hilos. */
    static final String REFRESH_THREAD_PREFIX = "ranking-motor-scores-";

    /** Fuente configurada de la nota. */
    private final RankingScoreSource source;

    /** Cliente de notas; ausente si el Motor no está en modo HTTP. */
    private final ObjectProvider<MotorGradesClient> grades;

    /** Roadmaps del ámbito del ranking. */
    private final XpScopeService xpScopes;

    /** Desafíos vinculados de esos roadmaps. */
    private final NodeRepository nodes;

    /** Falso cuando el TTL es cero: no se guarda ni se lee nada. */
    private final boolean cacheEnabled;

    /** Reloj de la caché, también para la edad de las notas. */
    private final Ticker ticker;

    /** Edad máxima de unas notas, en nanosegundos desde que se leyeron del Motor. */
    private final long maxStaleNanos;

    /** Ejecutor propio de la recarga, de hilos virtuales; se cierra con la aplicación. */
    private final ExecutorService ownedExecutor;

    /** Notas o fallas recientes por organización, ámbito y alcance. */
    private final LoadingCache<Key, Outcome> cache;

    /**
     * Crea el lector de notas con el reloj del sistema y su propio ejecutor de hilos virtuales.
     * @param properties fuente de la nota y caché
     * @param gradesClient cliente de notas del Motor, si existe
     * @param scopes roadmaps del ámbito
     * @param nodeRepository nodos de esos roadmaps
     */
    @Autowired
    public RankingMotorScores(RankingScoreProperties properties, ObjectProvider<MotorGradesClient> gradesClient,
                              XpScopeService scopes, NodeRepository nodeRepository) {
        this(properties, gradesClient, scopes, nodeRepository, Ticker.systemTicker(), null);
    }

    /**
     * Constructor para pruebas con reloj y ejecutor de la recarga configurables.
     * @param properties fuente de la nota y caché
     * @param gradesClient cliente de notas del Motor, si existe
     * @param scopes roadmaps del ámbito
     * @param nodeRepository nodos de esos roadmaps
     * @param cacheTicker reloj de la caché y de la edad de las notas
     * @param refreshExecutor dónde corre la recarga; null para el ejecutor propio de hilos virtuales
     */
    public RankingMotorScores(RankingScoreProperties properties, ObjectProvider<MotorGradesClient> gradesClient,
                              XpScopeService scopes, NodeRepository nodeRepository, Ticker cacheTicker,
                              Executor refreshExecutor) {
        this.source = properties.scoreSource();
        this.grades = gradesClient;
        this.xpScopes = scopes;
        this.nodes = nodeRepository;
        this.ticker = cacheTicker;
        RankingScoreProperties.MotorScoresCache cacheProperties = properties.motorScores();
        this.cacheEnabled = !cacheProperties.ttl().isZero();
        this.maxStaleNanos = cacheProperties.maxStale().toNanos();
        // Sin tareas no crea hilos: si quien construye da su ejecutor, este queda sin usar.
        this.ownedExecutor =
                Executors.newThreadPerTaskExecutor(Thread.ofVirtual().name(REFRESH_THREAD_PREFIX, 0).factory());
        Caffeine<Object, Object> builder = Caffeine.newBuilder()
                .expireAfterWrite(cacheProperties.maxStale())
                .maximumSize(cacheProperties.maxSize())
                .ticker(cacheTicker)
                .executor(refreshExecutor == null ? ownedExecutor : refreshExecutor);
        if (cacheEnabled) {
            builder.refreshAfterWrite(cacheProperties.ttl());
        }
        this.cache = builder.build(new MotorScoresLoader());
    }

    /**
     * Si el ranking por notas usa la nota del Motor.
     * @return true con {@code app.ranking.score-source=MOTOR}
     */
    public boolean enabled() {
        return source == RankingScoreSource.MOTOR;
    }

    /**
     * Desafíos del ámbito con los que se piden las notas. Lee la base: se llama
     * dentro de una transacción, antes de salir a la red.
     * @param scope ámbito del ranking
     * @param challengeTypes tipos de nodo que cuentan como desafío
     * @return desafíos y obligatorios del ámbito, sin repetir
     */
    public ChallengeScope challengeScopeOf(XpScope scope, Collection<NodeType> challengeTypes) {
        return challengeScopeOf(xpScopes.roadmapIdsOf(scope), challengeTypes);
    }

    /**
     * Desafíos de roadmaps ya resueltos. La foto del ranking lo usa con los
     * roadmaps que ya leyó, para comprobar que el alcance no cambió sin
     * volver a buscarlos.
     * @param roadmapIds roadmaps del ámbito
     * @param challengeTypes tipos de nodo que cuentan como desafío
     * @return desafíos y obligatorios, sin repetir
     */
    public ChallengeScope challengeScopeOf(List<UUID> roadmapIds, Collection<NodeType> challengeTypes) {
        if (roadmapIds.isEmpty()) {
            return ChallengeScope.EMPTY;
        }
        Set<UUID> challenges = new LinkedHashSet<>();
        Set<UUID> mandatory = new LinkedHashSet<>();
        for (Object[] row : nodes.findChallengeScope(roadmapIds, challengeTypes)) {
            UUID challengeId = (UUID) row[0];
            challenges.add(challengeId);
            if (Boolean.TRUE.equals(row[1])) {
                mandatory.add(challengeId);
            }
        }
        return new ChallengeScope(Set.copyOf(challenges), Set.copyOf(mandatory));
    }

    /**
     * Nota final de cada alumno según el Motor para ese alcance. Un alumno sin
     * entrada no tiene nota que cuente y va al final, como con la nota local.
     * Va por red: no se llama con una transacción abierta.
     * @param scope ámbito del ranking
     * @param challenges alcance leído con {@link #challengeScopeOf}
     * @return nota de 0 a 100 por alumno
     * @throws MotorGradesUnavailableException si no se pudo leer del Motor y no hay notas recientes
     */
    public Map<UUID, Double> scoresOf(XpScope scope, ChallengeScope challenges) {
        if (challenges.challengeIds().isEmpty()) {
            return Map.of();
        }
        Outcome outcome;
        if (cacheEnabled) {
            Key key = new Key(OrganizationContext.current().orElse(null), scope, challenges);
            outcome = cache.get(key);
            if (tooOld(outcome)) {
                // Notas conservadas tras recargas fallidas que ya superan max-stale:
                // no se sirven, se vuelve a pedir y se espera la respuesta.
                cache.invalidate(key);
                outcome = cache.get(key);
            }
        } else {
            outcome = fetch(scope, challenges);
        }
        if (outcome.failure() != null) {
            throw new MotorGradesUnavailableException(outcome.failure());
        }
        return outcome.scores();
    }

    /** Cierra el ejecutor propio de la recarga al apagar la aplicación. */
    @PreDestroy
    public void close() {
        ownedExecutor.shutdownNow();
    }

    private boolean tooOld(Outcome outcome) {
        return outcome.failure() == null && ticker.read() - outcome.loadedAt() > maxStaleNanos;
    }

    private Outcome load(Key key) {
        // La recarga corre en otro hilo: el token se pide con la organización
        // de la entrada, no con la del hilo que la dispara.
        return key.organizationId() == null
                ? fetch(key.scope(), key.challenges())
                : OrganizationContext.withOrganization(key.organizationId(),
                        () -> fetch(key.scope(), key.challenges()));
    }

    private Outcome fetch(XpScope scope, ChallengeScope challenges) {
        MotorGradesClient client = grades.getIfAvailable();
        if (client == null) {
            return failed("No hay cliente HTTP de notas del Motor (app.clients.motor.mode)");
        }
        try {
            Map<UUID, MotorGrade> byStudent = client.gradesOf(scope.courseCohortId(),
                    List.copyOf(challenges.challengeIds()), List.copyOf(challenges.mandatoryChallengeIds()));
            Map<UUID, Double> scores = new HashMap<>();
            byStudent.forEach((studentId, grade) -> {
                if (grade.finalScore() != null) {
                    scores.put(studentId, grade.finalScore().doubleValue());
                }
            });
            return new Outcome(Map.copyOf(scores), null, ticker.read());
        } catch (MotorGradesUnavailableException unavailable) {
            // Una vez por recarga, no por pedido.
            log.warn("Ranking por notas: no se pudo leer la nota del Motor para la cohorte {}: {}",
                    scope.courseCohortId(), unavailable.getMessage());
            return failed(unavailable.getMessage());
        }
    }

    private Outcome failed(String reason) {
        return new Outcome(Map.of(), reason, ticker.read());
    }

    /**
     * Carga y recarga de la caché. Una recarga que falla no pisa notas buenas
     * mientras no superen la edad máxima: se conservan con su momento de lectura
     * original, para que no se sirvan para siempre si el Motor sigue caído.
     */
    private final class MotorScoresLoader implements CacheLoader<Key, Outcome> {

        /** Crea el cargador; no tiene estado propio. */
        MotorScoresLoader() {
            // Usa los campos del lector que lo contiene.
        }

        @Override
        public Outcome load(Key key) {
            return RankingMotorScores.this.load(key);
        }

        @Override
        public Outcome reload(Key key, Outcome previous) {
            Outcome fresh = RankingMotorScores.this.load(key);
            if (fresh.failure() != null && previous.failure() == null && !tooOld(previous)) {
                log.info("Ranking por notas: se conservan las notas anteriores de la cohorte {} hasta que venzan",
                        key.scope().courseCohortId());
                return previous;
            }
            return fresh;
        }
    }

    /**
     * Alcance de una consulta de notas. Como conjuntos, para comparar el que
     * se mandó con el que ve la foto del ranking sin depender del orden.
     * @param challengeIds desafíos del ámbito
     * @param mandatoryChallengeIds obligatorios entre ellos
     */
    public record ChallengeScope(Set<UUID> challengeIds, Set<UUID> mandatoryChallengeIds) {

        /** Ámbito sin desafíos: no se le piden notas al Motor. */
        static final ChallengeScope EMPTY = new ChallengeScope(Set.of(), Set.of());
    }

    /**
     * Entrada de la caché.
     * @param organizationId organización de la request, que viaja en el token
     * @param scope ámbito del ranking
     * @param challenges alcance de la consulta
     */
    private record Key(UUID organizationId, XpScope scope, ChallengeScope challenges) {
    }

    /**
     * Notas o motivo de la falla, con el momento en que se leyeron del Motor.
     * @param scores nota por alumno; vacía si falló
     * @param failure motivo de la falla, o null
     * @param loadedAt lectura del reloj de la caché cuando se pidieron al Motor
     */
    private record Outcome(Map<UUID, Double> scores, String failure, long loadedAt) {
    }
}
