package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.CourseImportViolationDto;
import ar.edu.utn.frc.tup.p4.entities.CohortImport;
import ar.edu.utn.frc.tup.p4.exceptions.CourseException;
import ar.edu.utn.frc.tup.p4.security.OrganizationScope;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Worker of the course import creation queue. The POST only validates and enqueues; this creates
 * the course off the request, so a Gateway timeout cannot cut it and the client can poll the state.
 */
@Slf4j
@Component
@SuppressWarnings({"PMD.CommentSize", "PMD.NullAssignment"})
public class CourseImportWorker {

    /** Import service with the queue operations. */
    private final CourseImportService service;

    /** Queue parameters. */
    private final CourseImportJobProperties properties;

    /** Own pool, separate from HTTP threads. */
    private final TaskExecutor executor;

    /** Identity of this instance as a worker. */
    private final String workerId = UUID.randomUUID().toString();

    /** Imports this instance claimed and the pool accepted; only these leases are renewed. */
    private final Set<UUID> running = ConcurrentHashMap.newKeySet();

    /** Queue timestamps are absolute: the JVM or institution zone must never gate a retry. */
    private static final Clock QUEUE_CLOCK = Clock.systemUTC();

    /** How often the "queue unavailable" warning is repeated while the DB/schema is not ready. */
    private static final Duration UNAVAILABLE_WARNING_INTERVAL = Duration.ofMinutes(5);

    /** Last time the unavailable warning was logged; null after a successful dispatch. */
    private volatile Instant lastUnavailableWarningAt;

    /** Longest wait between creation attempts. */
    private static final long MAX_BACKOFF_SECONDS = 120L;
    /** First wait between attempts. */
    private static final long BASE_BACKOFF_SECONDS = 5L;
    /** Multiplier of each wait. */
    private static final int BACKOFF_FACTOR = 3;
    /** Cap of the exponent, so the wait does not overflow. */
    private static final int MAX_BACKOFF_EXPONENT = 4;

    /**
     * Creates the worker.
     *
     * @param importService import service
     * @param queueProperties queue parameters
     * @param taskExecutor execution pool
     */
    public CourseImportWorker(CourseImportService importService, CourseImportJobProperties queueProperties,
                              @Qualifier(CourseImportJobSchedulingConfig.EXECUTOR) TaskExecutor taskExecutor) {
        this.service = importService;
        this.properties = queueProperties;
        this.executor = taskExecutor;
    }

    /** Looks for ready imports and dispatches them to the pool. */
    @Scheduled(fixedDelayString = "${app.course-import.jobs.poll-ms:2000}",
            initialDelayString = "${app.course-import.jobs.initial-delay-ms:5000}")
    public void dispatch() {
        if (!properties.enabled()) {
            return;
        }
        try {
            service.failExhausted(properties.maxAttempts());
            for (UUID importId : service.claimable(properties.batchSize(), properties.maxAttempts())) {
                if (!service.claim(importId, workerId, properties.lease(), properties.maxAttempts())) {
                    continue;
                }
                running.add(importId);
                try {
                    executor.execute(() -> {
                        try {
                            run(importId);
                        } finally {
                            running.remove(importId);
                        }
                    });
                } catch (RuntimeException unavailable) {
                    // The pool refused it: release the claim now instead of renewing a job that never runs.
                    running.remove(importId);
                    service.release(importId, workerId);
                    log.warn("No se pudo despachar la creación del import {}: {}", importId,
                            unavailable.getMessage());
                }
            }
            lastUnavailableWarningAt = null;
        } catch (DataAccessException notReady) {
            // The external Flyway CLI may still be migrating: retry on the next tick, without
            // aborting the scheduler or printing a full stack trace every two seconds.
            warnQueueUnavailable(notReady);
        }
    }

    /**
     * Logs the unavailable queue with a rate limit, and the full stack only at DEBUG, so a long
     * migration cannot flood the log but the cause is still available when debugging.
     * @param notReady failure that says the queue schema/database is not available yet
     */
    private void warnQueueUnavailable(DataAccessException notReady) {
        Instant now = Instant.now();
        Instant last = lastUnavailableWarningAt;
        if (last == null || last.plus(UNAVAILABLE_WARNING_INTERVAL).isBefore(now)) {
            lastUnavailableWarningAt = now;
            log.warn("La cola de imports no está disponible; se reintenta en el próximo ciclo "
                    + "(¿migración en curso?): {}", notReady.getMessage());
        }
        log.debug("La cola de imports no está disponible", notReady);
    }

    /**
     * Identity of this worker; package-visible so the integration test can claim as it.
     * @return worker id
     */
    String identity() {
        return workerId;
    }

    /** Renews the lease of the creations the pool accepted on this instance. */
    @Scheduled(fixedDelayString = "${app.course-import.jobs.heartbeat-ms:20000}")
    public void heartbeat() {
        if (!properties.enabled()) {
            return;
        }
        try {
            service.heartbeat(workerId, properties.lease(), running);
        } catch (DataAccessException notReady) {
            warnQueueUnavailable(notReady);
        }
    }

    /**
     * Creates the course of a claimed import and records a failure with its code and violations.
     *
     * @param importId import
     */
    void run(UUID importId) {
        CohortImport item = service.load(importId);
        if (item == null || !CohortImport.CREATING.equals(item.getStatus())) {
            return;
        }
        try {
            runAsCreator(item, () -> service.process(importId, workerId));
        } catch (CourseException rejected) {
            service.fail(importId, rejected.getCode().getValue(), violationsOf(rejected.getParams()), null);
        } catch (ResponseStatusException rejected) {
            if (!isBusinessRejection(rejected)) {
                retryOrFail(importId, item, rejected);
                return;
            }
            // The reused services refuse most business rules with a bare status: retrying cannot
            // change the answer, so the import fails now instead of after every backoff.
            log.warn("La creación del import {} fue rechazada: {}", importId, rejected.getReason());
            String reason = rejected.getReason() == null ? "The import was rejected" : rejected.getReason();
            service.fail(importId, "COURSE_IMPORT_INVALID",
                    List.of(new CourseImportViolationDto("COURSE_IMPORT_INVALID", "payload", reason)), null);
        } catch (RuntimeException failure) {
            retryOrFail(importId, item, failure);
        }
    }

    /**
     * A 4xx other than an authorization, a timeout or a rate limit is the answer to the document,
     * not a transient failure.
     * @param rejected status raised by a reused service
     * @return true when retrying would get the same answer
     */
    private static boolean isBusinessRejection(ResponseStatusException rejected) {
        int status = rejected.getStatusCode().value();
        // 401/403 come from a downstream token or permission that may be renewed; 408/429 from load.
        return rejected.getStatusCode().is4xxClientError()
                && status != HttpStatus.UNAUTHORIZED.value()
                && status != HttpStatus.FORBIDDEN.value()
                && status != HttpStatus.REQUEST_TIMEOUT.value()
                && status != HttpStatus.TOO_MANY_REQUESTS.value();
    }

    private void retryOrFail(UUID importId, CohortImport item, RuntimeException failure) {
        log.error("La creación del import {} falló con un error inesperado", importId, failure);
        boolean retry = item.getAttempts() < properties.maxAttempts();
        LocalDateTime retryAt = retry
                ? LocalDateTime.now(QUEUE_CLOCK).plus(backoff(item.getAttempts())) : null;
        service.fail(importId, "COURSE_IMPORT_INVALID", List.of(), retryAt);
    }

    /**
     * Runs the creation as the user who requested the import, in the organization persisted with
     * it. The pool thread has no request, so the actor and the tenant are restored explicitly;
     * otherwise the creation would answer 401 or leak into another organization.
     *
     * @param item stored import
     * @param action creation work
     */
    private static void runAsCreator(CohortImport item, Runnable action) {
        SecurityContext previous = SecurityContextHolder.getContext();
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        List<SimpleGrantedAuthority> authorities = Boolean.TRUE.equals(item.getCreatorGestor())
                ? List.of(new SimpleGrantedAuthority("ROLE_GESTOR")) : List.of();
        context.setAuthentication(new UsernamePasswordAuthenticationToken(
                item.getCreatedBy().toString(), null, authorities));
        SecurityContextHolder.setContext(context);
        try {
            OrganizationScope.withEventOrganization(item.getOrganizationId(), action);
        } finally {
            SecurityContextHolder.setContext(previous);
        }
    }

    /**
     * Backoff between attempts: 5 s, 15 s, 45 s, capped at two minutes.
     *
     * @param attempts attempts consumed
     * @return the wait
     */
    private static Duration backoff(int attempts) {
        int exponent = Math.max(0, Math.min(attempts - 1, MAX_BACKOFF_EXPONENT));
        return Duration.ofSeconds(Math.min(MAX_BACKOFF_SECONDS,
                BASE_BACKOFF_SECONDS * (long) Math.pow(BACKOFF_FACTOR, exponent)));
    }

    /**
     * Reads the violations a rejection carries in its params.
     *
     * @param params rejection params
     * @return violations, possibly empty
     */
    private static List<CourseImportViolationDto> violationsOf(Map<String, Object> params) {
        Object raw = params.get("violations");
        if (!(raw instanceof List<?> entries)) {
            return List.of();
        }
        return entries.stream()
                .filter(Map.class::isInstance)
                .map(Map.class::cast)
                .map(CourseImportWorker::violationOf)
                .filter(java.util.Objects::nonNull)
                .toList();
    }

    @SuppressWarnings("unchecked")
    private static CourseImportViolationDto violationOf(Map<?, ?> map) {
        Object code = map.get("code");
        Object path = map.get("path");
        Object message = map.get("message");
        if (!(code instanceof String codeText) || !(path instanceof String pathText)) {
            return null;
        }
        Map<String, Object> itemParams = map.get("params") instanceof Map<?, ?> values
                ? (Map<String, Object>) values : null;
        return new CourseImportViolationDto(codeText, pathText,
                message instanceof String text ? text : codeText, itemParams);
    }
}
