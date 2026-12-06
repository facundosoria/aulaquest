package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActorContext;
import ar.edu.utn.frc.tup.p4.administration.services.impl.AuditActorNameLookup;
import org.aspectj.lang.ProceedingJoinPoint;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/** Unit tests for pre-transaction actor name resolution via {@link AuditActorNameAspect}. */
@Tag("unit")
@DisplayName("Audit actor name aspect")
@ExtendWith(MockitoExtension.class)
class AuditActorNameAspectTest {

    /** Directory tenant. */
    private static final UUID ORGANIZATION_ID = UUID.randomUUID();

    /** Remote directory adapter. */
    @Mock
    private AuditActorNameLookup lookup;

    /** Request-local actor name state. */
    @Mock
    private AuditActorContext context;

    /** Advised controller invocation. */
    @Mock
    private ProceedingJoinPoint joinPoint;

    /** Aspect under test. */
    @InjectMocks
    private AuditActorNameAspect aspect;

    /** Releases request attributes between tests. */
    @AfterEach
    void clearRequest() {
        RequestContextHolder.resetRequestAttributes();
    }

    private MockHttpServletRequest personRequest(String method) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, "/api/backoffice/parameters/PAR-01");
        request.addHeader(GatewayAuthenticationFilter.HEADER_PRINCIPAL_TYPE, "user");
        request.addHeader(GatewayAuthenticationFilter.HEADER_USER_ID, "  actor-1  ");
        request.addHeader(OrganizationContext.ORGANIZATION_HEADER, ORGANIZATION_ID.toString());
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        return request;
    }

    /** Verifies person calls across mutating and GET export verbs resolve once and clear on exit.
     * @param method HTTP verb on an annotated endpoint
     * @throws Throwable propagated from joinPoint mock
     */
    @ParameterizedTest
    @ValueSource(strings = {"GET", "POST", "PUT", "PATCH", "DELETE"})
    @DisplayName("Person calls to annotated endpoints resolve once and always clear in finally")
    void resolveActorName_personRequest_resolvesAndClears(String method) throws Throwable {
        // GIVEN
        personRequest(method);
        when(lookup.namesOf(List.of("actor-1"), ORGANIZATION_ID)).thenReturn(Map.of("actor-1", "Ana Gomez"));
        when(joinPoint.proceed()).thenReturn("ok");

        // WHEN
        Object result = aspect.resolveActorName(joinPoint);

        // THEN
        assertEquals("ok", result);
        InOrder order = inOrder(context, lookup, joinPoint);
        order.verify(context).clear();
        order.verify(lookup).namesOf(List.of("actor-1"), ORGANIZATION_ID);
        order.verify(context).set("actor-1", "Ana Gomez");
        order.verify(joinPoint).proceed();
        order.verify(context).clear();
        verifyNoMoreInteractions(lookup);
    }

    /** Verifies non-person principals skip directory lookups.
     * @param principal principal discriminator header
     * @throws Throwable propagated from joinPoint mock
     */
    @ParameterizedTest
    @ValueSource(strings = {"service", "", "unknown"})
    @DisplayName("Only person principals resolve names")
    void resolveActorName_nonPerson_skipsLookup(String principal) throws Throwable {
        // GIVEN
        MockHttpServletRequest request = personRequest("PUT");
        request.removeHeader(GatewayAuthenticationFilter.HEADER_PRINCIPAL_TYPE);
        if (!principal.isEmpty()) {
            request.addHeader(GatewayAuthenticationFilter.HEADER_PRINCIPAL_TYPE, principal);
        }
        when(joinPoint.proceed()).thenReturn("ok");

        // WHEN
        aspect.resolveActorName(joinPoint);

        // THEN
        verifyNoInteractions(lookup);
        verify(joinPoint).proceed();
    }

    /** Verifies missing request context or missing user header skips lookup safely. */
    @Test
    @DisplayName("Missing request attributes or user id skips directory calls cleanly")
    void resolveActorName_missingUserOrRequest_skipsLookup() throws Throwable {
        // GIVEN
        when(joinPoint.proceed()).thenReturn("ok");

        // WHEN: no bound request attributes
        aspect.resolveActorName(joinPoint);

        // GIVEN: request without X-User-Id
        MockHttpServletRequest request = personRequest("PUT");
        request.removeHeader(GatewayAuthenticationFilter.HEADER_USER_ID);

        // WHEN
        aspect.resolveActorName(joinPoint);

        // THEN
        verifyNoInteractions(lookup);
    }

    /** Verifies lookup failure still executes endpoint and clears context. */
    @Test
    @DisplayName("A failing directory leaves no name, runs the endpoint and clears state even when endpoint throws")
    void resolveActorName_lookupAndEndpointFail_clearsContextInFinally() throws Throwable {
        // GIVEN
        personRequest("PUT");
        when(lookup.namesOf(List.of("actor-1"), ORGANIZATION_ID)).thenThrow(new IllegalStateException("Unavailable"));
        when(joinPoint.proceed()).thenThrow(new IllegalArgumentException("Domain failure"));

        // WHEN / THEN
        assertThrows(IllegalArgumentException.class, () -> aspect.resolveActorName(joinPoint));
        InOrder order = inOrder(context, joinPoint);
        order.verify(context).clear();
        order.verify(joinPoint).proceed();
        order.verify(context).clear();
        verifyNoMoreInteractions(context);
    }
}
