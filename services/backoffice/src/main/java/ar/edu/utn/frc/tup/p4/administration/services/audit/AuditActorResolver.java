package ar.edu.utn.frc.tup.p4.administration.services.audit;

import ar.edu.utn.frc.tup.p4.configs.GatewayAuthenticationFilter;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.Set;
import java.util.regex.Pattern;

/** Resolves trusted request actors and legacy administrative actor kinds. */
@Component
@SuppressWarnings("PMD.AtLeastOneConstructor") // Stateless request resolver.
public class AuditActorResolver {

    /** Legacy markers used by background administrative actions. */
    private static final Pattern SYSTEM_ACTOR = Pattern.compile("^SYSTEM(_[A-Z0-9_]+)?$");

    /** Trusted Gateway principal type for service callers. */
    private static final String SERVICE_PRINCIPAL = "service";

    /** Spring Security role authority prefix. */
    private static final String ROLE_PREFIX = "ROLE_";

    /** Audit role for service principals. */
    private static final String SERVICE_ROLE = "MS";

    /** Person roles accepted by the Gateway contract. */
    private static final Set<String> PERSON_ROLES = Set.of("ADMIN", "GESTOR", "PROFESSOR", "STUDENT");

    /** Resolves the current HTTP actor without requiring thread-local context.
     * @return trusted identity, or SYSTEM with null identity fields
     */
    public AuditActor current() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (!(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes)
                || authentication == null || !authentication.isAuthenticated()
                || authentication instanceof AnonymousAuthenticationToken) {
            return AuditActor.builder().actorKind(AuditActorKind.SYSTEM).build();
        }
        String actorId = authentication.getName();
        AuditActorKind kind = resolveKind(actorId);
        if (kind == AuditActorKind.PERSON && authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority).anyMatch((ROLE_PREFIX + SERVICE_ROLE)::equals)) {
            kind = AuditActorKind.SERVICE;
        }
        String role = switch (kind) {
            case SERVICE -> SERVICE_ROLE;
            case SYSTEM -> null;
            case PERSON -> personRole(authentication);
        };
        return AuditActor.builder().actorId(actorId).actorRole(role).actorKind(kind).build();
    }

    /** Preserves explicit administrative IDs independently of authentication.
     * @param actorId identifier already used by the Kafka publication
     * @return service header classification, then legacy actor classification
     */
    public static AuditActorKind resolveKind(String actorId) {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes
                && SERVICE_PRINCIPAL.equalsIgnoreCase(attributes.getRequest()
                        .getHeader(GatewayAuthenticationFilter.HEADER_PRINCIPAL_TYPE))) {
            return AuditActorKind.SERVICE;
        }
        if (actorId != null && SYSTEM_ACTOR.matcher(actorId.trim()).matches()) {
            return AuditActorKind.SYSTEM;
        }
        return AuditActorKind.fromActorId(actorId);
    }

    /** Reads supported roles deterministically without interpreting scopes.
     * @param authentication trusted authenticated principal
     * @return first supported role alphabetically, or null
     */
    private String personRole(Authentication authentication) {
        return authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .filter(authority -> authority.startsWith(ROLE_PREFIX))
                .map(authority -> authority.substring(ROLE_PREFIX.length()))
                .filter(PERSON_ROLES::contains)
                .sorted().findFirst().orElse(null);
    }
}
