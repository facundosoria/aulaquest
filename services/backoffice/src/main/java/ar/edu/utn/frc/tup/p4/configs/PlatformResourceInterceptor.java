package ar.edu.utn.frc.tup.p4.configs;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

/** Checks the organization boundary before a platform controller handles a request. */
@Component
@SuppressWarnings("PMD.AtLeastOneConstructor")
public class PlatformResourceInterceptor implements HandlerInterceptor {

    @Override
    public final boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (handler instanceof HandlerMethod method
                && method.getBeanType().isAnnotationPresent(PlatformResource.class)) {
            OrganizationContext.requirePlatformContext();
        }
        return true;
    }
}
