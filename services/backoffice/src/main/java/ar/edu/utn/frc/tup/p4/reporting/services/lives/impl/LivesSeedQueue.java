package ar.edu.utn.frc.tup.p4.reporting.services.lives.impl;

import ar.edu.utn.frc.tup.p4.reporting.configs.LivesSeedExecutorConfig;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

// A course never has two runs at once, queued or running. A rejected run is
// dropped with a log, telling a full queue from a stopped executor; the next
// refresh of the panel asks again. The MDC of the caller (X-Request-Id and
// traceparent of the panel request) is copied into the run, so its logs and
// its call to T08 can be matched with the panel.
/**
 * Runs the background seeds of the current lives, one per course at a time.
 */
@Slf4j
@Component
public class LivesSeedQueue {

    /** Courses with a run queued or running. */
    private final Set<String> inFlight = ConcurrentHashMap.newKeySet();

    /** Pool of the seeds, managed by Spring. */
    private final ThreadPoolTaskExecutor executor;

    /**
     * Creates the queue over the seed executor.
     *
     * @param livesSeedTaskExecutor the executor of LivesSeedExecutorConfig
     */
    public LivesSeedQueue(
            @Qualifier(LivesSeedExecutorConfig.LIVES_SEED_EXECUTOR) ThreadPoolTaskExecutor livesSeedTaskExecutor) {
        this.executor = livesSeedTaskExecutor;
    }

    /**
     * Queues the run of a course, unless that course already has one.
     *
     * @param courseId course of the run
     * @param run the seed of that course
     * @return true when queued, false when the course had one or it was rejected
     */
    public boolean submit(String courseId, Runnable run) {
        if (!inFlight.add(courseId)) {
            log.debug("Lives seed of course {} already queued or running", courseId);
            return false;
        }
        Map<String, String> callerContext = MDC.getCopyOfContextMap();
        try {
            executor.execute(() -> runAndRelease(courseId, run, callerContext));
            return true;
        } catch (TaskRejectedException rejected) {
            inFlight.remove(courseId);
            if (executor.getThreadPoolExecutor().isShutdown()) {
                log.info("Lives seed of course {} dropped: the seed executor is stopped", courseId);
            } else {
                log.warn("Lives seed of course {} dropped: the seed queue is full", courseId);
            }
            return false;
        }
    }

    /**
     * Tells whether a course has a run queued or running.
     *
     * @param courseId course identifier
     * @return true while its run is pending
     */
    public boolean isInFlight(String courseId) {
        return inFlight.contains(courseId);
    }

    /**
     * Runs a seed with the context of its caller and frees its course.
     *
     * @param courseId course of the run
     * @param run the seed
     * @param callerContext MDC of the request that asked for it, or null
     */
    private void runAndRelease(String courseId, Runnable run, Map<String, String> callerContext) {
        if (callerContext != null) {
            MDC.setContextMap(callerContext);
        }
        try {
            run.run();
        } catch (RuntimeException unexpected) {
            log.warn("Lives seed of course {} failed: {}", courseId, unexpected.getClass().getSimpleName());
        } finally {
            inFlight.remove(courseId);
            MDC.clear();
        }
    }
}
