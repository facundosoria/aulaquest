package com.utn.tpi.roadmap.services.recovery;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.LongSupplier;
import java.util.function.Predicate;

/**
 * SSE de los alumnos matriculados de un curso (#508), para que su ranking y sus insignias se actualicen sin
 * recargar. A diferencia del stream del staff, cada conexión es de un alumno: así un aviso puede ir solo a ese
 * alumno o a todos los del curso. Cada instancia empuja a sus conexiones locales; el REST cubre la reconexión.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidCatchingGenericException"})
public class StudentStreamService {

    /** Duración de una conexión SSE. */
    private static final long TIMEOUT_MS = 30L * 60L * 1000L;

    /** Cada cuánto se manda un comentario para mantener viva la conexión. */
    private static final long HEARTBEAT_MS = 25_000L;

    /** Conexiones abiertas de un mismo alumno en un curso; al pasarse se cierra la más vieja. */
    static final int MAX_CONNECTIONS_PER_STUDENT = 5;

    /** Mínimo entre dos {@code ranking_changed} de una misma cohorte: los que caen en medio se juntan en uno. */
    static final long RANKING_WINDOW_MS = 3_000L;

    /** La ventana de {@link #RANKING_WINDOW_MS} en nanosegundos. */
    private static final long RANKING_WINDOW_NANOS = RANKING_WINDOW_MS * 1_000_000L;

    /** Cada cuánto se revisan los {@code ranking_changed} que esperan su turno. */
    private static final long RANKING_FLUSH_MS = 1_000L;

    /** Evento terminal: el servidor cerró esta conexión por el tope; el cliente no debe reconectar. */
    static final String EVICTED = "evicted";

    /** Conexiones abiertas por cohorte. */
    private final Map<UUID, List<Connection>> connections = new ConcurrentHashMap<>();

    /** Cuándo (nanoTime) salió el último {@code ranking_changed} de cada cohorte. */
    private final Map<UUID, Long> lastRanking = new ConcurrentHashMap<>();

    /** Cohortes con un {@code ranking_changed} esperando su turno. */
    private final Set<UUID> pendingRanking = ConcurrentHashMap.newKeySet();

    /** Reloj en nanosegundos; los tests lo reemplazan. */
    private LongSupplier clock = System::nanoTime;

    /** Serializa los payloads. */
    private final ObjectMapper objectMapper;

    /**
     * Una conexión abierta.
     * @param studentId alumno dueño de la conexión
     * @param emitter canal SSE
     */
    private record Connection(UUID studentId, SseEmitter emitter) {
    }

    /**
     * Abre una conexión SSE para un alumno de una cohorte. Con demasiadas conexiones abiertas del mismo alumno
     * cierra la más vieja, avisándole antes con {@code evicted} para que el navegador no la reconecte y expulse a
     * otra pestaña en bucle. La conexión se publica recién cuando ya tiene sus callbacks y el {@code connected}
     * enviado, así ningún aviso le llega antes de presentarse.
     * @param courseCohortId cohorte
     * @param studentId alumno autenticado
     * @return el emitter conectado
     */
    public SseEmitter subscribe(UUID courseCohortId, UUID studentId) {
        return subscribe(courseCohortId, studentId, new SseEmitter(TIMEOUT_MS));
    }

    /**
     * Igual que {@link #subscribe(UUID, UUID)} con el emitter dado; los tests lo usan para ver lo que se envía.
     * @param courseCohortId cohorte
     * @param studentId alumno autenticado
     * @param emitter canal a registrar
     * @return el mismo emitter
     */
    final SseEmitter subscribe(UUID courseCohortId, UUID studentId, SseEmitter emitter) {
        emitter.onCompletion(() -> remove(courseCohortId, emitter));
        emitter.onTimeout(() -> remove(courseCohortId, emitter));
        emitter.onError(failure -> remove(courseCohortId, emitter));
        if (!send(emitter, "connected", Map.of("course_cohort_id", courseCohortId))) {
            return emitter;
        }
        AtomicReference<Connection> oldest = new AtomicReference<>();
        connections.compute(courseCohortId, (ignored, open) -> {
            List<Connection> inCourse = open == null ? new CopyOnWriteArrayList<>() : open;
            List<Connection> ofStudent = inCourse.stream()
                    .filter(connection -> connection.studentId().equals(studentId))
                    .toList();
            if (ofStudent.size() >= MAX_CONNECTIONS_PER_STUDENT) {
                oldest.set(ofStudent.get(0));
                inCourse.remove(oldest.get());
            }
            inCourse.add(new Connection(studentId, emitter));
            return inCourse;
        });
        if (oldest.get() != null) {
            send(oldest.get().emitter(), EVICTED, Map.of("course_cohort_id", courseCohortId));
            oldest.get().emitter().complete();
        }
        return emitter;
    }

    /**
     * Manda un evento a las conexiones de un alumno.
     * @param courseCohortId cohorte
     * @param studentId alumno destinatario
     * @param event nombre del evento
     * @param payload datos
     */
    public void publishToStudent(UUID courseCohortId, UUID studentId, String event, Object payload) {
        broadcast(courseCohortId, connection -> connection.studentId().equals(studentId), event, payload);
    }

    /**
     * Manda un evento a todos los alumnos conectados de la cohorte.
     * @param courseCohortId cohorte
     * @param event nombre del evento
     * @param payload datos
     */
    public void publishToCourse(UUID courseCohortId, String event, Object payload) {
        broadcast(courseCohortId, connection -> true, event, payload);
    }

    /**
     * Avisa a todos los alumnos de la cohorte que el ranking cambió, sin mandar más de uno cada
     * {@link #RANKING_WINDOW_MS}: el primero sale en el acto y los que llegan en la ventana se juntan en uno que
     * sale al terminarla. Así un curso con mucha actividad no hace que cada alumno pida el ranking sin parar.
     * @param courseCohortId cohorte
     */
    public void publishRankingChanged(UUID courseCohortId) {
        long now = clock.getAsLong();
        AtomicReference<Boolean> sendNow = new AtomicReference<>(false);
        lastRanking.compute(courseCohortId, (ignored, last) -> {
            if (last == null || now - last >= RANKING_WINDOW_NANOS) {
                sendNow.set(true);
                return now;
            }
            return last;
        });
        if (sendNow.get()) {
            pendingRanking.remove(courseCohortId);
            publishToCourse(courseCohortId, CourseEventSink.RANKING_CHANGED, Map.of());
        } else {
            pendingRanking.add(courseCohortId);
        }
    }

    /** Manda los {@code ranking_changed} que esperaban su turno y olvida las cohortes sin conexiones. */
    @Scheduled(fixedDelay = RANKING_FLUSH_MS)
    public void flushRanking() {
        long now = clock.getAsLong();
        for (UUID courseCohortId : Set.copyOf(pendingRanking)) {
            Long last = lastRanking.get(courseCohortId);
            if (last == null || now - last >= RANKING_WINDOW_NANOS) {
                pendingRanking.remove(courseCohortId);
                lastRanking.put(courseCohortId, now);
                publishToCourse(courseCohortId, CourseEventSink.RANKING_CHANGED, Map.of());
            }
        }
        lastRanking.keySet().removeIf(id -> !connections.containsKey(id) && !pendingRanking.contains(id));
    }

    /**
     * Reemplaza el reloj de la ventana de {@code ranking_changed}; solo para tests.
     * @param source reloj en nanosegundos
     */
    final void useClock(LongSupplier source) {
        this.clock = source;
    }

    /**
     * Cuántas conexiones abiertas tiene un alumno en una cohorte.
     * @param courseCohortId cohorte
     * @param studentId alumno
     * @return la cantidad
     */
    int openConnections(UUID courseCohortId, UUID studentId) {
        return (int) connections.getOrDefault(courseCohortId, List.of()).stream()
                .filter(connection -> connection.studentId().equals(studentId))
                .count();
    }

    /** Mantiene vivas las conexiones. */
    @Scheduled(fixedDelay = HEARTBEAT_MS)
    public void heartbeat() {
        connections.forEach((courseCohortId, open) -> open.forEach(connection -> {
            try {
                synchronized (connection.emitter()) {
                    connection.emitter().send(SseEmitter.event().comment("keepalive"));
                }
            } catch (IOException | IllegalStateException failure) {
                remove(courseCohortId, connection.emitter());
            }
        }));
    }

    private void broadcast(UUID courseCohortId, Predicate<Connection> to, String event, Object payload) {
        List<Connection> open = connections.get(courseCohortId);
        if (open == null || open.isEmpty()) {
            return;
        }
        String body = json(payload);
        open.stream().filter(to).forEach(connection -> {
            try {
                synchronized (connection.emitter()) {
                    connection.emitter().send(SseEmitter.event().name(event).data(body));
                }
            } catch (IOException | IllegalStateException failure) {
                remove(courseCohortId, connection.emitter());
            }
        });
    }

    private boolean send(SseEmitter emitter, String event, Object payload) {
        try {
            synchronized (emitter) {
                emitter.send(SseEmitter.event().name(event).data(json(payload)));
            }
            return true;
        } catch (IOException | IllegalStateException failure) {
            emitter.complete();
            return false;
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
        connections.computeIfPresent(courseCohortId, (ignored, open) -> {
            open.removeIf(connection -> connection.emitter().equals(emitter));
            return open.isEmpty() ? null : open;
        });
    }
}
