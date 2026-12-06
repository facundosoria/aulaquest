package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AttemptAbortFenceEntity;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AttemptAbortFenceJpaRepository;
import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;

import jakarta.servlet.http.HttpServletRequest;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.Clock;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Durable, organization-scoped identity fence shared by attempt creation and an
 * abort of an attempt that has no row yet.
 *
 * <p>Lock order is fixed: a create or an absent-abort takes the fence row, then
 * reads or inserts the attempt. The existing-attempt abort fast path takes only
 * the attempt row and never touches the fence, so the two orders cannot deadlock.
 * The fence row is retained forever: it is the sole stable lock target that makes
 * an acknowledged absent abort fence a late or in-flight create, including after a
 * restart.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class AttemptIdentityFenceService {

    /** Gateway principal type of a service token. */
    private static final String SERVICE_PRINCIPAL = "service";

    /** Expected diagnostics of a uniqueness race between two fence inserts. */
    private static final Logger LOGGER = LoggerFactory.getLogger(AttemptIdentityFenceService.class);

    /** Durable fences. */
    private final AttemptAbortFenceJpaRepository fences;

    /** Configured gateway header names. */
    private final AuthzProperties authorization;

    /** Server time source. */
    private final Clock clock;

    /** Transaction of the caller's create/abort work. */
    private final TransactionTemplate required;

    /** Short transaction that only reserves the fence, so its conflict rollback completes before the caller works. */
    private final TransactionTemplate requiresNew;

    /**
     * Creates the service.
     * @param fenceRepository durable fences
     * @param authorizationProperties configured gateway header names
     * @param transactions transaction manager of the service
     * @param timeSource server time source
     */
    public AttemptIdentityFenceService(AttemptAbortFenceJpaRepository fenceRepository,
            AuthzProperties authorizationProperties, PlatformTransactionManager transactions, Clock timeSource) {
        this.fences = fenceRepository;
        this.authorization = authorizationProperties;
        this.clock = timeSource;
        this.required = new TransactionTemplate(transactions);
        this.requiresNew = new TransactionTemplate(transactions);
        this.requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * Reads the organization of the authenticated service token, never a body or
     * an end-user identity. A missing, malformed or non-service principal yields no
     * fence, so an absent abort cannot become a broad success.
     * @return the authenticated service organization, or empty when it is not available
     */
    public Optional<UUID> callerOrganization() {
        HttpServletRequest request = currentRequest();
        if (request == null) {
            return Optional.empty();
        }
        AuthzProperties.Headers headers = authorization.getHeaders();
        if (headers == null || headers.getPrincipalType() == null || headers.getOrganizationId() == null) {
            return Optional.empty();
        }
        String principalType = request.getHeader(headers.getPrincipalType());
        if (!SERVICE_PRINCIPAL.equalsIgnoreCase(principalType)) {
            return Optional.empty();
        }
        return Optional.ofNullable(uuid(request.getHeader(headers.getOrganizationId())));
    }

    /**
     * Reads the durable fence of an identity.
     * @param organizationId authenticated service organization
     * @param attemptId attempt identity
     * @return the fence, or empty when the identity was never reserved
     */
    public Optional<AttemptAbortFenceEntity> find(UUID organizationId, String attemptId) {
        return fences.findByOrganizationIdAndAttemptId(organizationId, attemptId);
    }

    /**
     * Reserves the fence when it does not exist yet. The insert runs in its own
     * transaction that commits before the caller starts its create/abort work. A
     * uniqueness conflict means a concurrent transaction won the same identity, so
     * the winner is already committed; only this inner transaction rolls back and
     * the caller never continues in an aborted transaction.
     * @param organizationId authenticated service organization
     * @param attemptId attempt identity
     * @param state CREATING for a create, ABORTED for an absent abort
     */
    public void ensureFence(UUID organizationId, String attemptId, String state) {
        try {
            requiresNew.execute(status -> {
                if (fences.findByOrganizationIdAndAttemptId(organizationId, attemptId).isEmpty()) {
                    fences.saveAndFlush(AttemptAbortFenceEntity.builder()
                            .organizationId(organizationId)
                            .attemptId(attemptId)
                            .state(state)
                            .createdAt(clock.instant())
                            .build());
                }
                return null;
            });
        } catch (DataIntegrityViolationException concurrentInsert) {
            LOGGER.debug("Concurrent fence insert committed the winning identity for attempt " + attemptId,
                    concurrentInsert);
        }
    }

    /**
     * Runs work in the caller's create/abort transaction. The fence lock and the
     * attempt read/insert must share it.
     * @param work transactional work
     * @param <T> result type
     * @return the work result
     */
    public <T> T inTransaction(Supplier<T> work) {
        return required.execute(status -> work.get());
    }

    /**
     * Locks the existing fence for update. It must be called inside
     * {@link #inTransaction(Supplier)}; the row is retained, so a concurrent waiter
     * never loses its lock target.
     * @param organizationId authenticated service organization
     * @param attemptId attempt identity
     * @return the locked fence, or null only when the identity was never reserved
     */
    public AttemptAbortFenceEntity lock(UUID organizationId, String attemptId) {
        return fences.findByOrganizationIdAndAttemptIdForUpdate(organizationId, attemptId).orElse(null);
    }

    /**
     * Persists a changed fence inside the caller's transaction.
     * @param fence the locked fence
     * @return the saved fence
     */
    public AttemptAbortFenceEntity save(AttemptAbortFenceEntity fence) {
        return fences.saveAndFlush(fence);
    }

    private static UUID uuid(String value) {
        if (value == null) {
            return null;
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    private static HttpServletRequest currentRequest() {
        var attributes = RequestContextHolder.getRequestAttributes();
        return attributes instanceof ServletRequestAttributes servlet ? servlet.getRequest() : null;
    }
}
