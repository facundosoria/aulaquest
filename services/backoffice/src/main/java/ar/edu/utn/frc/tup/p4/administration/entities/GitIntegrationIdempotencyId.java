package ar.edu.utn.frc.tup.p4.administration.entities;

import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.io.Serializable;
import java.util.UUID;

/**
 * Composite identity of an Idempotency-Key: the organization and the key value.
 * The same key in two organizations is two different operations.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode
public class GitIntegrationIdempotencyId implements Serializable {

    /** Serialization identifier for the JPA key type. */
    private static final long serialVersionUID = 1L;

    /** Organization that owns the operation. */
    private UUID organizationId;

    /** Value of the Idempotency-Key header. */
    private String id;
}
