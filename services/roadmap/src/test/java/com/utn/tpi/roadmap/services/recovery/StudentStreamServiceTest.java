package com.utn.tpi.roadmap.services.recovery;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/**
 * #508: las conexiones de alumnos se registran por curso y por alumno, con un tope por alumno para que una
 * sesión no abra conexiones sin límite.
 */
class StudentStreamServiceTest {

    private final StudentStreamService stream = new StudentStreamService(new ObjectMapper());

    private final UUID course = UUID.randomUUID();

    private final UUID ana = UUID.randomUUID();

    private final UUID beto = UUID.randomUUID();

    @Test
    @DisplayName("cada conexión se cuenta por alumno dentro del curso")
    void connectionsAreCountedPerStudentInTheCourse() {
        stream.subscribe(course, ana);
        stream.subscribe(course, ana);
        stream.subscribe(course, beto);
        stream.subscribe(UUID.randomUUID(), ana);

        assertThat(stream.openConnections(course, ana)).isEqualTo(2);
        assertThat(stream.openConnections(course, beto)).isEqualTo(1);
    }

    @Test
    @DisplayName("al pasar el tope se cierra la conexión más vieja del alumno y las de otros no se tocan")
    void theOldestConnectionIsDroppedPastTheCap() {
        stream.subscribe(course, beto);
        for (int index = 0; index < StudentStreamService.MAX_CONNECTIONS_PER_STUDENT + 3; index++) {
            stream.subscribe(course, ana);
        }

        assertThat(stream.openConnections(course, ana)).isEqualTo(StudentStreamService.MAX_CONNECTIONS_PER_STUDENT);
        assertThat(stream.openConnections(course, beto)).isEqualTo(1);
    }

    @Test
    @DisplayName("suscripciones concurrentes respetan el tope por alumno")
    void concurrentSubscriptionsRespectThePerStudentCap() throws Exception {
        int subscriptions = 40;
        CountDownLatch ready = new CountDownLatch(10);
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService executor = Executors.newFixedThreadPool(10)) {
            List<Future<?>> results = new ArrayList<>();
            for (int index = 0; index < subscriptions; index++) {
                results.add(executor.submit(() -> {
                    ready.countDown();
                    start.await();
                    stream.subscribe(course, ana);
                    return null;
                }));
            }
            ready.await();
            start.countDown();
            for (Future<?> result : results) {
                result.get();
            }
        }

        assertThat(stream.openConnections(course, ana))
                .isEqualTo(StudentStreamService.MAX_CONNECTIONS_PER_STUDENT);
    }

    @Test
    @DisplayName("publicar a un curso o alumno sin conexiones no falla")
    void publishingWithoutConnectionsDoesNothing() {
        assertThatCode(() -> {
            stream.publishToCourse(course, "ranking_changed", java.util.Map.of());
            stream.publishToStudent(course, ana, "badges_changed", java.util.Map.of());
            stream.heartbeat();
        }).doesNotThrowAnyException();
    }

    /** Emitter que anota lo que se le manda, sin handler de respuesta. */
    private static final class Recording extends SseEmitter {

        private final List<String> sent = new ArrayList<>();

        private boolean completed;

        @Override
        public synchronized void send(SseEventBuilder builder) {
            StringBuilder text = new StringBuilder();
            builder.build().forEach(part -> text.append(part.getData()));
            sent.add(text.toString());
        }

        @Override
        public synchronized void complete() {
            completed = true;
        }

        private long count(String event) {
            return sent.stream().filter(text -> text.contains("event:" + event)).count();
        }
    }

    @Test
    @DisplayName("la conexión que se expulsa por el tope recibe evicted antes de cerrarse")
    void theEvictedConnectionIsToldNotToReconnect() {
        Recording first = new Recording();
        stream.subscribe(course, ana, first);
        for (int index = 1; index < StudentStreamService.MAX_CONNECTIONS_PER_STUDENT; index++) {
            stream.subscribe(course, ana, new Recording());
        }
        assertThat(first.count(StudentStreamService.EVICTED)).isZero();

        stream.subscribe(course, ana, new Recording());

        assertThat(first.count(StudentStreamService.EVICTED)).isEqualTo(1);
        assertThat(first.completed).isTrue();
        assertThat(stream.openConnections(course, ana)).isEqualTo(StudentStreamService.MAX_CONNECTIONS_PER_STUDENT);
    }

    @Test
    @DisplayName("connected es lo primero que recibe una conexión, antes que cualquier aviso")
    void connectedIsTheFirstThingAConnectionGets() {
        Recording emitter = new Recording();

        stream.subscribe(course, ana, emitter);
        stream.publishToStudent(course, ana, "badges_changed", java.util.Map.of());

        assertThat(emitter.sent).hasSize(2);
        assertThat(emitter.sent.get(0)).contains("event:connected");
        assertThat(emitter.sent.get(1)).contains("event:badges_changed");
    }

    @Test
    @DisplayName("ranking_changed sale el primero en el acto y los de la ventana se juntan en uno al terminar")
    void rankingChangedIsCoalescedPerCohort() {
        long[] now = {0L};
        stream.useClock(() -> now[0]);
        Recording emitter = new Recording();
        stream.subscribe(course, ana, emitter);

        stream.publishRankingChanged(course);
        stream.publishRankingChanged(course);
        stream.publishRankingChanged(course);
        assertThat(emitter.count(CourseEventSink.RANKING_CHANGED)).isEqualTo(1);

        now[0] = (StudentStreamService.RANKING_WINDOW_MS - 1) * 1_000_000L;
        stream.flushRanking();
        assertThat(emitter.count(CourseEventSink.RANKING_CHANGED)).isEqualTo(1);

        now[0] = StudentStreamService.RANKING_WINDOW_MS * 1_000_000L;
        stream.flushRanking();
        stream.flushRanking();
        assertThat(emitter.count(CourseEventSink.RANKING_CHANGED)).isEqualTo(2);

        stream.publishRankingChanged(course);
        assertThat(emitter.count(CourseEventSink.RANKING_CHANGED)).isEqualTo(2);
    }

    @Test
    @DisplayName("sin aviso pendiente, flushRanking no manda nada")
    void flushWithoutPendingNoticeSendsNothing() {
        Recording emitter = new Recording();
        stream.subscribe(course, ana, emitter);

        stream.flushRanking();

        assertThat(emitter.count(CourseEventSink.RANKING_CHANGED)).isZero();
    }
}
