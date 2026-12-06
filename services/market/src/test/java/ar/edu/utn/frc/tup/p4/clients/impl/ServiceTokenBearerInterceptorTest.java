package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.clients.CourseCallOrganization;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.exceptions.ServiceTokenUnavailableException;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.mock.http.client.MockClientHttpResponse;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/**
 * Behaviour of the bearer interceptor (US-5202 T02, design AD10) on top of the shared provider of the authz
 * starter: the provider is a Mockito mock and the next element of the chain is a lambda that records what it
 * receives. The token is requested for the organization of the call: the Gateway header of the request being served,
 * or the one bound for a listener or a job.
 */
class ServiceTokenBearerInterceptorTest {

    private static final String AUDIENCE = "course-service";
    private static final String SCOPE = "course.enrollment.read";
    private static final byte[] BODY = "{\"enrollment\":\"payload\"}".getBytes(StandardCharsets.UTF_8);
    private static final int OK = 200;

    private final ServiceTokenProvider provider = mock(ServiceTokenProvider.class);
    private final ServiceTokenBearerInterceptor interceptor =
            new ServiceTokenBearerInterceptor(provider, AUDIENCE, SCOPE);
    private final MockClientHttpRequest request =
            new MockClientHttpRequest(HttpMethod.POST, URI.create("http://gateway/api/course/enrollments"));
    private final List<List<String>> sentAuthorization = new ArrayList<>();
    private final List<byte[]> sentBodies = new ArrayList<>();
    private int status = OK;
    private final ClientHttpRequestExecution execution = (sent, body) -> {
        sentAuthorization.add(new ArrayList<>(sent.getHeaders().getOrEmpty(HttpHeaders.AUTHORIZATION)));
        sentBodies.add(body);
        return new MockClientHttpResponse(new byte[0], status);
    };

    @AfterEach
    void clearRequest() {
        RequestContextHolder.resetRequestAttributes();
    }

    private static void servingRequestOf(UUID organization) {
        MockHttpServletRequest incoming = new MockHttpServletRequest();
        if (organization != null) {
            incoming.addHeader(IdentityHeaders.ORGANIZATION_ID, organization.toString());
        }
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(incoming));
    }

    @Test
    @DisplayName("Given a valid token, when a request goes through, then the peer receives Authorization: Bearer "
            + "<token> and the provider is asked for the audience and the single scope, for nobody delegated")
    void setsTheBearerHeader() throws IOException {
        when(provider.token(eq(AUDIENCE), eq(List.of(SCOPE)), isNull(), any())).thenReturn("t1");

        ClientHttpResponse result = interceptor.intercept(request, BODY, execution);

        assertThat(sentAuthorization).containsExactly(List.of("Bearer t1"));
        assertThat(sentBodies.get(0)).isSameAs(BODY);
        assertThat(result.getStatusCode().value()).isEqualTo(OK);
        verify(provider).token(AUDIENCE, List.of(SCOPE), null, null);
        verifyNoMoreInteractions(provider);
    }

    @Test
    @DisplayName("Given a comma-separated scope, when a request goes through, then one token carries every scope")
    void asksForEveryScopeOfACommaSeparatedList() throws IOException {
        ServiceTokenBearerInterceptor llm = new ServiceTokenBearerInterceptor(provider, "llm-service",
                " llm.credit-purchase.manage , llm.credit-pool.manage,");
        when(provider.token(eq("llm-service"), eq(List.of("llm.credit-purchase.manage", "llm.credit-pool.manage")),
                isNull(), any())).thenReturn("l1");

        llm.intercept(request, BODY, execution);

        assertThat(sentAuthorization).containsExactly(List.of("Bearer l1"));
    }

    @Test
    @DisplayName("Given another audience and scope, when a request goes through, then the token of that pair is used")
    void usesTheAudienceAndScopeItIsBoundTo() throws IOException {
        ServiceTokenBearerInterceptor other = new ServiceTokenBearerInterceptor(provider, "users-service", "users.read");
        when(provider.token(eq("users-service"), eq(List.of("users.read")), isNull(), any())).thenReturn("u1");

        other.intercept(request, BODY, execution);

        assertThat(sentAuthorization).containsExactly(List.of("Bearer u1"));
    }

    @Test
    @DisplayName("Given a request that already has Authorization headers, when it goes through, then they are replaced")
    void replacesExistingAuthorizationHeaders() throws IOException {
        request.getHeaders().add(HttpHeaders.AUTHORIZATION, "Bearer stale");
        request.getHeaders().add(HttpHeaders.AUTHORIZATION, "Basic other");
        when(provider.token(anyString(), anyCollection(), any(), any())).thenReturn("t1");

        interceptor.intercept(request, BODY, execution);

        assertThat(sentAuthorization).containsExactly(List.of("Bearer t1"));
    }

    @Test
    @DisplayName("Given the Gateway header of the request being served, then the token is requested for that "
            + "organization")
    void requestsTheTokenForTheOrganizationOfTheServedRequest() throws IOException {
        servingRequestOf(TestOrganizations.ORG_A);
        when(provider.token(AUDIENCE, List.of(SCOPE), null, TestOrganizations.ORG_A)).thenReturn("token-a");

        interceptor.intercept(request, BODY, execution);

        assertThat(sentAuthorization).containsExactly(List.of("Bearer token-a"));
    }

    @Test
    @DisplayName("Given a listener or job that bound the organization of a stored row, then the token is requested "
            + "for it, and for no other organization")
    void requestsTheTokenForTheBoundOrganization() {
        when(provider.token(AUDIENCE, List.of(SCOPE), null, TestOrganizations.ORG_A)).thenReturn("token-a");
        when(provider.token(AUDIENCE, List.of(SCOPE), null, TestOrganizations.ORG_B)).thenReturn("token-b");

        String forA = CourseCallOrganization.runAs(TestOrganizations.ORG_A, () -> send(interceptor));
        String forB = CourseCallOrganization.runAs(TestOrganizations.ORG_B, () -> send(interceptor));

        assertThat(forA).isEqualTo("Bearer token-a");
        assertThat(forB).isEqualTo("Bearer token-b");
        verify(provider, never()).token(AUDIENCE, List.of(SCOPE), null, null);
    }

    @Test
    @DisplayName("Given no request and no bound organization, then the token carries no organization: Mercado never "
            + "assumes one")
    void requestsTheTokenWithoutOrganizationWhenTheCallHasNone() throws IOException {
        when(provider.token(AUDIENCE, List.of(SCOPE), null, null)).thenReturn("orgless");

        interceptor.intercept(request, BODY, execution);

        assertThat(sentAuthorization).containsExactly(List.of("Bearer orgless"));
    }

    @Test
    @DisplayName("Given a request without the Gateway header, then the token carries no organization")
    void aServedRequestWithoutTheHeaderHasNoOrganization() throws IOException {
        servingRequestOf(null);
        when(provider.token(AUDIENCE, List.of(SCOPE), null, null)).thenReturn("orgless");

        interceptor.intercept(request, BODY, execution);

        assertThat(sentAuthorization).containsExactly(List.of("Bearer orgless"));
    }

    @Test
    @DisplayName("Given a malformed organization header, then no token is requested and nothing reaches the peer")
    void aMalformedOrganizationFailsClosed() {
        MockHttpServletRequest incoming = new MockHttpServletRequest();
        incoming.addHeader(IdentityHeaders.ORGANIZATION_ID, "not-a-uuid");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(incoming));

        assertThatThrownBy(() -> interceptor.intercept(request, BODY, execution))
                .isInstanceOf(ServiceTokenUnavailableException.class)
                .hasMessage("Service token unavailable");
        assertThat(sentAuthorization).isEmpty();
        verifyNoMoreInteractions(provider);
    }

    @ParameterizedTest(name = "status {0} is returned untouched, sent once")
    @ValueSource(ints = {200, 401, 403, 500})
    @DisplayName("Given any peer status, then the answer is returned as it comes and the request is never retried")
    void neverRetries(int peerStatus) throws IOException {
        status = peerStatus;
        when(provider.token(anyString(), anyCollection(), any(), any())).thenReturn("t1");

        ClientHttpResponse result = interceptor.intercept(request, BODY, execution);

        assertThat(result.getStatusCode().value()).isEqualTo(peerStatus);
        assertThat(sentAuthorization).hasSize(1);
        verify(provider).token(AUDIENCE, List.of(SCOPE), null, null);
        verifyNoMoreInteractions(provider);
    }

    @Test
    @DisplayName("Given the provider cannot issue a token, then nothing reaches the peer and the failure keeps the "
            + "cause but not its message")
    void providerFailureIsReportedWithAFixedMessage() {
        var cause = new ar.edu.utn.frc.tup.p4.authz.ServiceTokenUnavailableException();
        when(provider.token(anyString(), anyCollection(), any(), any())).thenThrow(cause);

        assertThatThrownBy(() -> interceptor.intercept(request, BODY, execution))
                .isInstanceOf(ServiceTokenUnavailableException.class)
                .hasMessage("Service token unavailable")
                .hasCause(cause);
        assertThat(sentAuthorization).isEmpty();
        assertThat(request.getHeaders().containsHeader(HttpHeaders.AUTHORIZATION)).isFalse();
    }

    @Test
    @DisplayName("Given the execution fails, then the IOException propagates")
    void executionFailurePropagates() {
        when(provider.token(anyString(), anyCollection(), any(), any())).thenReturn("t1");
        IOException failure = new IOException("connection reset");

        assertThatThrownBy(() -> interceptor.intercept(request, BODY, (sent, body) -> {
            throw failure;
        })).isSameAs(failure);
    }

    private String send(ServiceTokenBearerInterceptor target) {
        MockClientHttpRequest outgoing =
                new MockClientHttpRequest(HttpMethod.GET, URI.create("http://gateway/api/course/ping"));
        try {
            target.intercept(outgoing, BODY, (sent, body) -> new MockClientHttpResponse(new byte[0], OK));
        } catch (IOException ex) {
            throw new AssertionError(ex);
        }
        return outgoing.getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
    }
}
