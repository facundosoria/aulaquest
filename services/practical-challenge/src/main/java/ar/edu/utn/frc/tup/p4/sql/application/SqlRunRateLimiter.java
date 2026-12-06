package ar.edu.utn.frc.tup.p4.sql.application;

import ar.edu.utn.frc.tup.p4.sql.engine.SqlProperties;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Limits what each student may ask of the SQL engine: how many trial runs they start in a minute and
 * how many executions they have in flight at the same time. The minute window slides: a run counts for
 * the 60 seconds after it started. The in-flight cap keeps one student from taking every slot of the
 * pool. The counters live in memory, per instance of the service.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class SqlRunRateLimiter {

    /**
     * Length of the window.
     */
    private static final Duration WINDOW = Duration.ofMinutes(1);

    /**
     * Students tracked before the idle ones are dropped.
     */
    private static final int MAX_TRACKED = 10_000;

    /**
     * Milliseconds in a second.
     */
    private static final long MILLIS_PER_SECOND = 1000;

    /**
     * Seconds to wait before asking again when the student has too many executions in flight.
     */
    private static final long IN_FLIGHT_RETRY_SECONDS = 1;

    /**
     * Runs allowed in the window.
     */
    private final int allowed;

    /**
     * Executions a student may have in flight.
     */
    private final int maxInFlight;

    /**
     * Clock.
     */
    private final Clock clock;

    /**
     * What each student did recently.
     */
    private final Map<String, Student> students = new ConcurrentHashMap<>();

    /**
     * Creates the limiter with the system clock.
     * @param properties the settings
     */
    @Autowired
    public SqlRunRateLimiter(SqlProperties properties) {
        this(properties, Clock.systemUTC());
    }

    /**
     * Creates the limiter with its own clock.
     * @param properties the settings
     * @param timeSource the clock
     */
    public SqlRunRateLimiter(SqlProperties properties, Clock timeSource) {
        this.allowed = properties.runsPerMinute();
        this.maxInFlight = properties.maxConcurrentPerStudent();
        this.clock = timeSource;
    }

    /**
     * An execution of a student that is in flight; closing it gives the place back.
     */
    public interface Permit extends AutoCloseable {

        /**
         * Gives the place back. Closing twice is harmless.
         */
        @Override
        void close();
    }

    /**
     * Counts a run of a student.
     * @param studentId the student
     * @throws SqlRateLimitedException when the student already ran as many times as allowed
     */
    public void acquire(String studentId) {
        long now = clock.millis();
        dropIdleStudents(now);
        while (true) {
            Student student = studentOf(studentId);
            Long waitMs = student.count(now, allowed);
            if (waitMs == null) {
                return;
            }
            if (waitMs >= 0) {
                throw new SqlRateLimitedException("You can run at most " + allowed + " scripts per minute",
                        Math.max(1, Duration.ofMillis(waitMs).plusMillis(MILLIS_PER_SECOND - 1).toSeconds()));
            }
        }
    }

    /**
     * Takes a place among the executions that a student has in flight.
     * @param studentId the student
     * @return the place, to close when the execution is over
     * @throws SqlRateLimitedException when the student already has as many executions as allowed
     */
    public Permit enter(String studentId) {
        while (true) {
            Student student = studentOf(studentId);
            if (student.enter(maxInFlight)) {
                return permitOf(student);
            }
            if (!student.isRetired()) {
                throw new SqlRateLimitedException("You already have " + maxInFlight
                        + " scripts running; wait for one to finish", IN_FLIGHT_RETRY_SECONDS);
            }
        }
    }

    private Student studentOf(String studentId) {
        return students.computeIfAbsent(studentId, id -> new Student());
    }

    // A place that gives itself back once.
    private static Permit permitOf(Student student) {
        AtomicBoolean open = new AtomicBoolean(true);
        return () -> {
            if (open.compareAndSet(true, false)) {
                student.leave();
            }
        };
    }

    // Drops the students with nothing in the window and nothing in flight, once too many are tracked.
    private void dropIdleStudents(long now) {
        if (students.size() > MAX_TRACKED) {
            students.values().removeIf(student -> student.retireIfIdle(now));
        }
    }

    /**
     * What one student did recently. Every access goes through the lock of the student, and a student
     * that was dropped is marked as retired so a late caller asks the map for a new one.
     */
    private static final class Student {

        /**
         * Instants of the recent runs.
         */
        private final Deque<Long> runs = new ArrayDeque<>();

        /**
         * Executions in flight.
         */
        private int inFlight;

        /**
         * Whether the student left the map.
         */
        private boolean retired;

        // Counts a run: null when it was counted, the milliseconds to wait when the limit is reached and
        // -1 when this student left the map and the caller has to look again.
        synchronized Long count(long now, int allowedRuns) {
            if (retired) {
                return -1L;
            }
            while (!runs.isEmpty() && now - runs.peekFirst() >= WINDOW.toMillis()) {
                runs.removeFirst();
            }
            if (runs.size() >= allowedRuns) {
                return WINDOW.toMillis() - (now - runs.peekFirst());
            }
            runs.addLast(now);
            return null;
        }

        synchronized boolean enter(int maxRunning) {
            if (retired || inFlight >= maxRunning) {
                return false;
            }
            inFlight++;
            return true;
        }

        synchronized void leave() {
            if (inFlight > 0) {
                inFlight--;
            }
        }

        synchronized boolean isRetired() {
            return retired;
        }

        synchronized boolean retireIfIdle(long now) {
            boolean idle = inFlight == 0 && (runs.isEmpty() || now - runs.peekLast() > WINDOW.toMillis());
            if (idle) {
                retired = true;
            }
            return idle;
        }
    }
}
