package ar.edu.utn.frc.tup.p4.administration.services.audit;

import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import lombok.Builder;
import lombok.Getter;

import java.util.UUID;

/** Request-scoped audit context captured before remote mutations run. */
@Getter
@Builder
public final class AuditInvocationContext {

    /** Active organization resolved before any external side effect. */
    private final UUID organizationId;

    /** Trusted caller identity captured on the request thread. */
    private final AuditActor actor;

    /** Gateway request correlation identifier. */
    private final String correlationId;

    /** Captures organization, actor and correlation before calling a peer.
     * @param actorResolver actor identity policy
     * @param correlationResolver request correlation policy
     * @return immutable context snapshot for delayed persistence
     */
    public static AuditInvocationContext capture(
            final AuditActorResolver actorResolver,
            final AuditCorrelationResolver correlationResolver) {
        UUID organizationId = OrganizationContext.requireOrganizationId();
        AuditActor actor = actorResolver.current();
        String correlationId = correlationResolver.current();
        return AuditInvocationContext.builder()
                .organizationId(organizationId)
                .actor(actor)
                .correlationId(correlationId)
                .build();
    }
}
