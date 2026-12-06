package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActorContext;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;

/** Tests the defense-in-depth MVC cleanup interceptor. */
@Tag("unit")
@DisplayName("Audit actor name interceptor")
@ExtendWith(MockitoExtension.class)
class AuditActorNameInterceptorTest {

    /** Request holder. */
    @Mock
    private AuditActorContext context;

    /** Interceptor under test. */
    @InjectMocks
    private AuditActorNameInterceptor interceptor;

    /** Verifies preHandle always clears stale request state without issuing directory lookups. */
    @Test
    @DisplayName("preHandle clears stale state and allows the request to proceed")
    void preHandle_anyRequest_clearsContextAndProceeds() {
        // GIVEN
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/backoffice/parameters");
        // WHEN
        boolean proceed = interceptor.preHandle(request, new MockHttpServletResponse(), new Object());
        // THEN
        assertTrue(proceed);
        verify(context).clear();
    }

    /** Verifies cleanup even after handler failure. */
    @Test
    @DisplayName("Completion always removes the request state")
    void afterCompletion_handlerFailure_clearsContext() {
        // GIVEN
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/backoffice/parameters");
        // WHEN
        interceptor.afterCompletion(request, new MockHttpServletResponse(), new Object(), new IllegalStateException());
        // THEN
        verify(context).clear();
    }
}
