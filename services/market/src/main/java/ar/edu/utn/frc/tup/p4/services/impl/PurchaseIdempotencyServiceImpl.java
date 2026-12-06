package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.models.enums.OrderKind;
import ar.edu.utn.frc.tup.p4.exceptions.ConcurrentPurchaseKeyException;
import ar.edu.utn.frc.tup.p4.dtos.order.PurchaseTarget;
import ar.edu.utn.frc.tup.p4.dtos.order.PurchaseIdempotencyContext;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.exceptions.IdempotencyKeyConflictException;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.services.PurchaseIdempotencyService;
import ar.edu.utn.frc.tup.p4.services.RequestFingerprintService;
import lombok.RequiredArgsConstructor;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/**
 * Implementation of {@link PurchaseIdempotencyService}. Not
 * {@code @Transactional}: the unique-constraint violation this class
 * recovers from is raised inside a transaction opened by
 * {@code firstExecution} itself, so the recovery re-read must run in a
 * transaction of its own, after that one has already rolled back.
 */
@Service
@RequiredArgsConstructor
public class PurchaseIdempotencyServiceImpl implements PurchaseIdempotencyService {

    /**
     * Repository used to look up an order by its idempotency key.
     */
    private final OrderRepository orderRepository;

    /**
     * Service computing the canonical fingerprint of a purchase's content.
     */
    private final RequestFingerprintService requestFingerprintService;

    /**
     * {@inheritDoc}
     */
    @Override
    public <T> T executeOnce(PurchaseIdempotencyContext ctx, Function<String, T> firstExecution, Function<OrderEntity, T> replay) {
        String fingerprint = fingerprintOf(ctx);

        Optional<OrderEntity> existing =
                orderRepository.findByOrganizationIdAndIdempotencyKeyAndStudentId(
                        ctx.organizationId(), ctx.idempotencyKey(), ctx.studentId());
        if (existing.isPresent()) {
            return replayOrConflict(existing.get(), ctx, fingerprint, replay);
        }

        try {
            return firstExecution.apply(fingerprint);
        } catch (DataIntegrityViolationException ex) {
            if (!isIdempotencyKeyViolation(ex)) {
                throw ex;
            }
            return replayWinner(ctx, fingerprint, replay, ex);
        } catch (ConcurrentPurchaseKeyException ex) {
            return replayWinner(ctx, fingerprint, replay, ex);
        }
    }

    /**
     * Fingerprint of the request content, by the kind of its target
     * (US-12004 T04): the direct one never changes.
     *
     * @param ctx the current request's context
     * @return the content fingerprint
     */
    private String fingerprintOf(PurchaseIdempotencyContext ctx) {
        PurchaseTarget target = ctx.target();
        return target.kind() == OrderKind.CHEST
                ? requestFingerprintService.fingerprintChest(ctx.studentId(), ctx.courseId(), target.id())
                : requestFingerprintService.fingerprint(ctx.studentId(), ctx.courseId(), target.id());
    }

    /**
     * Re-reads the order that won a concurrent first execution, in a
     * transaction of its own, and replays it or reports a conflict.
     *
     * @param ctx the current request's context
     * @param fingerprint the current request's computed fingerprint
     * @param replay builds the response from the existing order
     * @param lost what the losing execution threw, rethrown if no winner exists
     * @param <T> the mapped response type
     * @return the replayed response
     */
    private <T> T replayWinner(PurchaseIdempotencyContext ctx, String fingerprint, Function<OrderEntity, T> replay,
            RuntimeException lost) {
        return orderRepository.findByOrganizationIdAndIdempotencyKeyAndStudentId(
                        ctx.organizationId(), ctx.idempotencyKey(), ctx.studentId())
                .map(winner -> replayOrConflict(winner, ctx, fingerprint, replay))
                .orElseThrow(() -> lost);
    }

    /**
     * Narrows a caught {@link DataIntegrityViolationException} to the
     * specific {@code uk_orders_student_idempotency_key} constraint, so an unrelated
     * integrity violation racing with a coincidental insert is never
     * mistaken for a lost idempotency race. The constraint name comparison
     * is a case-insensitive substring match: H2 reports it embedded in a
     * verbose, schema-qualified index description, while other databases
     * (e.g. PostgreSQL) report the bare constraint name.
     *
     * @param ex the caught exception
     * @return whether {@code ex} was caused by the idempotency key constraint
     */
    private boolean isIdempotencyKeyViolation(DataIntegrityViolationException ex) {
        if (!(ex.getCause() instanceof ConstraintViolationException cve)) {
            return false;
        }
        String constraintName = cve.getConstraintName();
        return constraintName != null && constraintName.toUpperCase(Locale.ROOT)
                .contains(OrderEntity.IDEMPOTENCY_KEY_CONSTRAINT.toUpperCase(Locale.ROOT));
    }

    /**
     * Decides whether an existing order is a replay of {@code ctx} or a
     * conflict with it.
     *
     * @param existing the order already persisted under this key
     * @param ctx the current request's context
     * @param fingerprint the current request's computed fingerprint
     * @param replay builds the response from the existing order
     * @param <T> the mapped response type
     * @return the replayed response
     * @throws IdempotencyKeyConflictException when the owner or the content differs
     */
    private <T> T replayOrConflict(OrderEntity existing, PurchaseIdempotencyContext ctx, String fingerprint,
            Function<OrderEntity, T> replay) {
        boolean sameStudent = Objects.equals(existing.getStudentId(), ctx.studentId());
        boolean sameContent = fingerprint.equals(existing.getRequestFingerprint());
        if (sameStudent && sameContent) {
            return replay.apply(existing);
        }
        throw new IdempotencyKeyConflictException(ctx.idempotencyKey());
    }
}
