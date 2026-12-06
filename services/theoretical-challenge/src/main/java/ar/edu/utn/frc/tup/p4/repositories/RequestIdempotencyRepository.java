package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.RequestIdempotencyEntity;

/**
 * Issue #180: the claimed {@code Idempotency-Key}s of {@code POST /items} and {@code POST /contents}.
 */
public interface RequestIdempotencyRepository
        extends NoDeleteRepository<RequestIdempotencyEntity, RequestIdempotencyEntity.Key> {
}
