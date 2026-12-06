package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActorContext;
import ar.edu.utn.frc.tup.p4.administration.services.impl.AuditActorNameLookup;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.List;

/**
 * Resolves actor display names for {@code @ResolveAuditActor} endpoints.
 * Runs after validation and security checks, before {@code @Transactional}.
 */
@Slf4j
@Aspect
@Component
@Order(AuditActorNameAspect.ASPECT_ORDER)
@RequiredArgsConstructor
public class AuditActorNameAspect {

    /** Precedence inside security advisors and outside transactional services. */
    static final int ASPECT_ORDER = Ordered.LOWEST_PRECEDENCE - 10;

    /** Gateway discriminator for a human principal. */
    private static final String PERSON_TYPE = "user";

    /** Bounded, organization-scoped directory adapter. */
    private final AuditActorNameLookup lookup;

    /** Request-local actor name state consumed inside transactions. */
    private final AuditActorContext context;

    /**
     * Populates {@link AuditActorContext} around audited endpoints and clears it.
     *
     * @param joinPoint advised controller method invocation
     * @return value returned by the endpoint
     * @throws Throwable propagated from the endpoint invocation
     */
    @Around("@annotation(ar.edu.utn.frc.tup.p4.administration.services.audit.ResolveAuditActor)")
    public Object resolveActorName(ProceedingJoinPoint joinPoint) throws Throwable {
        context.clear();
        resolveFromCurrentRequest();
        try {
            return joinPoint.proceed();
        } finally {
            context.clear();
        }
    }

    /** Resolves and stores the person name when a user principal is present. */
    private void resolveFromCurrentRequest() {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (!(attributes instanceof ServletRequestAttributes servletAttributes)) {
            return;
        }
        HttpServletRequest request = servletAttributes.getRequest();
        if (request == null) {
            return;
        }
        String principalType = request.getHeader(GatewayAuthenticationFilter.HEADER_PRINCIPAL_TYPE);
        String actorId = request.getHeader(GatewayAuthenticationFilter.HEADER_USER_ID);
        if (!StringUtils.hasText(principalType)
                || !PERSON_TYPE.equalsIgnoreCase(principalType.trim())
                || !StringUtils.hasText(actorId)) {
            return;
        }
        try {
            String normalizedId = actorId.trim();
            String name = lookup.namesOf(
                            List.of(normalizedId),
                            OrganizationContext.currentOrganizationId().orElse(null))
                    .get(normalizedId);
            context.set(normalizedId, name);
        } catch (RuntimeException exception) {
            // Exception messages and stack traces may contain personal data.
            log.warn("Audit actor name lookup unavailable; continuing without a name");
        }
    }
}
