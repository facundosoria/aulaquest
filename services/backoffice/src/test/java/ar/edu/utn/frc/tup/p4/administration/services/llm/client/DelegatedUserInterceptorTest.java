package ar.edu.utn.frc.tup.p4.administration.services.llm.client;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Tests of the interceptor that sends the user of the call to llm-service as
 * X-Delegated-User (contract C1).
 */
@Tag("unit")
class DelegatedUserInterceptorTest {

    private static final String ADMIN_ID = "3f2c1a9e-7b4d-4e8a-9c21-5d6f0a1b2c3d";

    private static final byte[] BODY = new byte[0];

    private DelegatedUserInterceptor interceptor;

    private HttpHeaders headers;

    private HttpRequest request;

    private ClientHttpRequestExecution execution;

    private ClientHttpResponse response;

    @BeforeEach
    void setUp() throws IOException {
        interceptor = new DelegatedUserInterceptor();
        headers = new HttpHeaders();
        request = mock(HttpRequest.class);
        when(request.getHeaders()).thenReturn(headers);
        execution = mock(ClientHttpRequestExecution.class);
        response = mock(ClientHttpResponse.class);
        when(execution.execute(request, BODY)).thenReturn(response);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("The ADMIN of the call is sent as X-Delegated-User and the call goes on")
    void intercept_authenticatedUser_sendsItsIdAndProceeds() throws IOException {
        // GIVEN
        signIn(ADMIN_ID, "ROLE_ADMIN");

        // WHEN
        ClientHttpResponse result = interceptor.intercept(request, BODY, execution);

        // THEN
        assertEquals(ADMIN_ID, headers.getFirst(DelegatedUserInterceptor.HEADER_DELEGATED_USER));
        assertSame(response, result);
        verify(execution).execute(request, BODY);
    }

    @Test
    @DisplayName("A user id with spaces or upper case is sent as the canonical UUID")
    void intercept_userIdWithSpacesAndUpperCase_sendsTheCanonicalUuid() throws IOException {
        // GIVEN
        signIn("  " + ADMIN_ID.toUpperCase() + " ", "ROLE_ADMIN");

        // WHEN
        interceptor.intercept(request, BODY, execution);

        // THEN
        assertEquals(ADMIN_ID, headers.getFirst(DelegatedUserInterceptor.HEADER_DELEGATED_USER));
    }

    @Test
    @DisplayName("The header replaces one the request already carried")
    void intercept_requestAlreadyCarriesTheHeader_replacesIt() throws IOException {
        // GIVEN
        headers.set(DelegatedUserInterceptor.HEADER_DELEGATED_USER, "9d7b1f0e-2c3a-4b5d-8e6f-0a1b2c3d4e5f");
        signIn(ADMIN_ID, "ROLE_ADMIN");

        // WHEN
        interceptor.intercept(request, BODY, execution);

        // THEN
        assertEquals(1, headers.get(DelegatedUserInterceptor.HEADER_DELEGATED_USER).size());
        assertEquals(ADMIN_ID, headers.getFirst(DelegatedUserInterceptor.HEADER_DELEGATED_USER));
    }

    @Test
    @DisplayName("A job with no security context calls without X-Delegated-User")
    void intercept_noSecurityContext_sendsNoHeaderAndProceeds() throws IOException {
        // GIVEN
        SecurityContextHolder.clearContext();

        // WHEN
        ClientHttpResponse result = interceptor.intercept(request, BODY, execution);

        // THEN
        assertFalse(headers.containsHeader(DelegatedUserInterceptor.HEADER_DELEGATED_USER));
        assertSame(response, result);
        verify(execution).execute(request, BODY);
    }

    @Test
    @DisplayName("A call with no user drops an X-Delegated-User the request already carried")
    void intercept_noUserAndRequestCarriesTheHeader_removesIt() throws IOException {
        // GIVEN
        headers.set(DelegatedUserInterceptor.HEADER_DELEGATED_USER, ADMIN_ID);
        SecurityContextHolder.clearContext();

        // WHEN
        interceptor.intercept(request, BODY, execution);

        // THEN
        assertFalse(headers.containsHeader(DelegatedUserInterceptor.HEADER_DELEGATED_USER));
        verify(execution).execute(request, BODY);
    }

    @ParameterizedTest(name = "principal \"{0}\"")
    @ValueSource(strings = {"course-service", "anonymousUser", "   ", "3f2c1a9e-7b4d-4e8a", "1-2-3-4-5"})
    @DisplayName("An ADMIN whose principal is not a canonical UUID is never delegated")
    void intercept_adminPrincipalIsNotAUserId_sendsNoHeader(String principal) throws IOException {
        // GIVEN
        // an ADMIN with a malformed id
        signIn(principal, "ROLE_ADMIN");

        // WHEN
        interceptor.intercept(request, BODY, execution);

        // THEN
        assertFalse(headers.containsHeader(DelegatedUserInterceptor.HEADER_DELEGATED_USER));
        verify(execution).execute(request, BODY);
    }

    @ParameterizedTest(name = "role {0}")
    @ValueSource(strings = {"ROLE_MS", "ROLE_PROFESSOR", "ROLE_STUDENT", "ROLE_GESTOR"})
    @DisplayName("A caller without the ADMIN role is never delegated, even with a UUID principal")
    void intercept_uuidPrincipalWithoutAdminRole_sendsNoHeader(String role) throws IOException {
        // GIVEN
        // a service or a non-ADMIN user whose principal looks like a user id
        signIn(ADMIN_ID, role);

        // WHEN
        interceptor.intercept(request, BODY, execution);

        // THEN
        assertFalse(headers.containsHeader(DelegatedUserInterceptor.HEADER_DELEGATED_USER));
        verify(execution).execute(request, BODY);
    }

    @Test
    @DisplayName("An ADMIN with a malformed id is logged once as a warning, without the id")
    void intercept_adminWithMalformedId_logsAWarning() throws IOException {
        // GIVEN
        Logger interceptorLogger = (Logger) LoggerFactory.getLogger(DelegatedUserInterceptor.class);
        ListAppender<ILoggingEvent> logAppender = new ListAppender<>();
        logAppender.start();
        interceptorLogger.addAppender(logAppender);
        signIn("usr-admin-1", "ROLE_ADMIN");

        try {
            // WHEN
            interceptor.intercept(request, BODY, execution);

            // THEN
            assertEquals(1, logAppender.list.size());
            assertEquals(Level.WARN, logAppender.list.get(0).getLevel());
            assertFalse(logAppender.list.get(0).getFormattedMessage().contains("usr-admin-1"));
        } finally {
            interceptorLogger.detachAppender(logAppender);
            logAppender.stop();
        }
    }

    @Test
    @DisplayName("A service is not logged as a warning: having no user is expected")
    void intercept_serviceCaller_logsNothing() throws IOException {
        // GIVEN
        Logger interceptorLogger = (Logger) LoggerFactory.getLogger(DelegatedUserInterceptor.class);
        ListAppender<ILoggingEvent> logAppender = new ListAppender<>();
        logAppender.start();
        interceptorLogger.addAppender(logAppender);
        signIn("course-service", "ROLE_MS");

        try {
            // WHEN
            interceptor.intercept(request, BODY, execution);

            // THEN
            assertTrue(logAppender.list.isEmpty());
        } finally {
            interceptorLogger.detachAppender(logAppender);
            logAppender.stop();
        }
    }

    @Test
    @DisplayName("An authentication that is not authenticated is never delegated")
    void intercept_unauthenticatedToken_sendsNoHeader() throws IOException {
        // GIVEN
        // a token still to be authenticated, even with a valid user id
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.unauthenticated(ADMIN_ID, "secret"));

        // WHEN
        interceptor.intercept(request, BODY, execution);

        // THEN
        assertFalse(headers.containsHeader(DelegatedUserInterceptor.HEADER_DELEGATED_USER));
    }

    @Test
    @DisplayName("An authentication without a name is never delegated")
    void intercept_authenticationWithoutName_sendsNoHeader() throws IOException {
        // GIVEN
        // an authenticated ADMIN token whose name is null
        Authentication nameless = mock(Authentication.class);
        when(nameless.isAuthenticated()).thenReturn(true);
        doReturn(AuthorityUtils.createAuthorityList("ROLE_ADMIN")).when(nameless).getAuthorities();
        when(nameless.getName()).thenReturn(null);
        SecurityContextHolder.getContext().setAuthentication(nameless);

        // WHEN
        interceptor.intercept(request, BODY, execution);

        // THEN
        assertFalse(headers.containsHeader(DelegatedUserInterceptor.HEADER_DELEGATED_USER));
        verify(execution).execute(request, BODY);
    }

    @Test
    @DisplayName("An anonymous caller is never delegated")
    void intercept_anonymousCaller_sendsNoHeader() throws IOException {
        // GIVEN
        SecurityContextHolder.getContext().setAuthentication(new AnonymousAuthenticationToken(
                "key", "anonymousUser", AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS")));

        // WHEN
        interceptor.intercept(request, BODY, execution);

        // THEN
        assertFalse(headers.containsHeader(DelegatedUserInterceptor.HEADER_DELEGATED_USER));
    }

    private static void signIn(String principal, String role) {
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                principal, null, AuthorityUtils.createAuthorityList(role)));
    }
}
