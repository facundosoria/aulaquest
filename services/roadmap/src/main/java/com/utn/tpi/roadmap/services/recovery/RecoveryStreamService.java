package com.utn.tpi.roadmap.services.recovery;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * SSE por curso para que la lista, el drawer y el mundo 3D se actualicen sin
 * recargar la página. Cada instancia empuja a sus conexiones locales; el
 * snapshot REST inicial cubre una reconexión o un cambio en otra instancia.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidCatchingGenericException"})
public class RecoveryStreamService implements CourseEventSink {

    /** Duración de una conexión SSE. */
    private static final long TIMEOUT_MS = 30L * 60L * 1000L;

    /** Cada cuánto se manda un comentario para mantener viva la conexión. */
    private static final long HEARTBEAT_MS = 25_000L;

    /** Conexiones abiertas por cohorte. */
    private final Map<UUID, List<SseEmitter>> emitters = new ConcurrentHashMap<>();

    /** Serializa los payloads. */
    private final ObjectMapper objectMapper;

    /**
     * Abre una conexión SSE para una cohorte.
     * @param courseCohortId cohorte
     * @return el emitter conectado
     */
    public SseEmitter subscribe(UUID courseCohortId) {
        SseEmitter emitter = new SseEmitter(TIMEOUT_MS);
        emitters.computeIfAbsent(courseCohortId, ignored -> new CopyOnWriteArrayList<>()).add(emitter);
        emitter.onCompletion(() -> remove(courseCohortId, emitter));
        emitter.onTimeout(() -> remove(courseCohortId, emitter));
        emitter.onError(failure -> remove(courseCohortId, emitter));
        send(emitter, "connected", Map.of("course_cohort_id", courseCohortId));
        return emitter;
    }

    /**
     * Publica un evento al confirmar la transacción actual. Si no hay
     * transacción, lo manda en el acto.
     * @param courseCohortId cohorte
     * @param event nombre del evento
     * @param payload datos
     */
    @Override
    public void publish(UUID courseCohortId, String event, Object payload) {
        if (courseCohortId == null) {
            return;
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    broadcast(courseCohortId, event, payload);
                }
            });
        } else {
            broadcast(courseCohortId, event, payload);
        }
    }

    /** Mantiene vivas las conexiones. */
    @Scheduled(fixedDelay = HEARTBEAT_MS)
    public void heartbeat() {
        emitters.forEach((courseCohortId, connections) -> connections.forEach(emitter -> {
            try {
                synchronized (emitter) {
                    emitter.send(SseEmitter.event().comment("keepalive"));
                }
            } catch (IOException | IllegalStateException failure) {
                remove(courseCohortId, emitter);
            }
        }));
    }

    private void broadcast(UUID courseCohortId, String event, Object payload) {
        List<SseEmitter> connections = emitters.get(courseCohortId);
        if (connections == null || connections.isEmpty()) {
            return;
        }
        String body = json(payload);
        connections.forEach(emitter -> {
            try {
                synchronized (emitter) {
                    emitter.send(SseEmitter.event().name(event).data(body));
                }
            } catch (IOException | IllegalStateException failure) {
                remove(courseCohortId, emitter);
            }
        });
    }

    private void send(SseEmitter emitter, String event, Object payload) {
        try {
            synchronized (emitter) {
                emitter.send(SseEmitter.event().name(event).data(json(payload)));
            }
        } catch (IOException | IllegalStateException failure) {
            emitter.complete();
        }
    }

    private String json(Object payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException failure) {
            log.warn("No se pudo serializar el evento SSE: {}", failure.getMessage());
            return "{}";
        }
    }

    private void remove(UUID courseCohortId, SseEmitter emitter) {
        List<SseEmitter> connections = emitters.get(courseCohortId);
        if (connections != null) {
            connections.remove(emitter);
            if (connections.isEmpty()) {
                emitters.remove(courseCohortId);
            }
        }
    }
}
