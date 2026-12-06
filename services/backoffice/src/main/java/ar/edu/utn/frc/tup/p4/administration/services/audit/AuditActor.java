package ar.edu.utn.frc.tup.p4.administration.services.audit;

import lombok.Builder;
import lombok.Value;

/** Immutable local audit identity, never an HTTP or Kafka payload. */
@Value
@Builder
public class AuditActor {

    /** Principal user or service client identifier, when available. */
    private final String actorId;

    /** Trusted person role, MS for services, or null for system actors. */
    private final String actorRole;

    /** Origin of the administrative action. */
    private final AuditActorKind actorKind;
}
