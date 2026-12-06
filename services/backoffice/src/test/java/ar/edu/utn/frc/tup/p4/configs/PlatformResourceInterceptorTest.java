package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.method.HandlerMethod;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlatformResourceInterceptorTest {

    private final PlatformResourceInterceptor interceptor = new PlatformResourceInterceptor();

    @AfterEach
    void tearDown() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void preHandle_organizationOnPlatformResource_returnsForbidden() throws NoSuchMethodException {
        // GIVEN
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(OrganizationContext.ORGANIZATION_HEADER, "00000000-0000-4000-8000-0000000000b2");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        HandlerMethod method = new HandlerMethod(new PlatformController(),
                PlatformController.class.getMethod("handle"));

        // WHEN / THEN: an organization-scoped caller never reaches a platform resource
        BackofficeException error = assertThrows(BackofficeException.class,
                () -> interceptor.preHandle(request, new MockHttpServletResponse(), method));
        assertEquals(HttpStatus.FORBIDDEN, error.getStatusCode());
    }

    @Test
    void preHandle_platformPrincipal_allowsPlatformResource() throws Exception {
        // GIVEN
        MockHttpServletRequest request = new MockHttpServletRequest();
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        HandlerMethod method = new HandlerMethod(new PlatformController(),
                PlatformController.class.getMethod("handle"));

        // WHEN
        boolean allowed = interceptor.preHandle(request, new MockHttpServletResponse(), method);

        // THEN
        assertTrue(allowed);
    }

    @PlatformResource
    static class PlatformController {
        public void handle() {
        }
    }
}
