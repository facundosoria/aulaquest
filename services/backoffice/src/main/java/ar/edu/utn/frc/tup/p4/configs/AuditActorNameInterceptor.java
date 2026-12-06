package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActorContext;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * Defense-in-depth cleanup ensuring {@link AuditActorContext} stays empty
 * on every matched administrative path. Resolution runs inside
 * {@link AuditActorNameAspect} after validation and authorization succeed.
 */
@Component
@RequiredArgsConstructor
public class AuditActorNameInterceptor implements HandlerInterceptor {

    /** Request-local result populated only by {@link AuditActorNameAspect}. */
    private final AuditActorContext context;

    @Override
    public final boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        context.clear();
        return true;
    }

    @Override
    public final void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler,
                                      Exception ex) {
        context.clear();
    }
}
