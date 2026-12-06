package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActorKind;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActorResolver;

/** Classifies local audit actors without changing the Kafka identity contract. */
final class AdministrativeAuditActorKind {

    /** Prevents instantiation of the call-site identity policy. */
    private AdministrativeAuditActorKind() {
    }

    /** Resolves explicit service context, then the legacy actor convention.
     * @param actorId identifier used by the existing Kafka publication
     * @return origin of this administrative action
     */
    static AuditActorKind resolve(String actorId) {
        return AuditActorResolver.resolveKind(actorId);
    }
}
