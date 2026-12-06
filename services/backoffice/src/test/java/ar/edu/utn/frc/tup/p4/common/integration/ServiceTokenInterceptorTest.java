package ar.edu.utn.frc.tup.p4.common.integration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.mock.http.client.MockClientHttpResponse;

import java.io.IOException;
import java.net.URI;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests of the service token interceptor: fixed scope, scope per
 * request, and the single renewal on 401 for the same scope.
 */
@Tag("unit")
class ServiceTokenInterceptorTest {

    private static final String AUDIENCE = "llm-service";
    private static final URI PROFILE_URI =
            URI.create("http://gateway.test/api/llm/admin/institutional-calibration/profile");

    @Test
    @DisplayName("A fixed scope is used for every request")
    void intercept_fixedScope_sendsTheTokenOfThatScope() throws IOException {
        // GIVEN
        ServiceTokenProvider tokens = mock(ServiceTokenProvider.class);
        when(tokens.tokenFor(AUDIENCE, "users.profile.read")).thenReturn("tok-fixed");
        ServiceTokenInterceptor interceptor = new ServiceTokenInterceptor(tokens, AUDIENCE, "users.profile.read");
        ClientHttpRequestExecution execution = mock(ClientHttpRequestExecution.class);
        when(execution.execute(any(), any())).thenReturn(new MockClientHttpResponse(new byte[0], HttpStatus.OK));
        MockClientHttpRequest request = new MockClientHttpRequest(HttpMethod.GET, PROFILE_URI);

        // WHEN
        int status = interceptor.intercept(request, new byte[0], execution).getStatusCode().value();

        // THEN
        assertEquals(HttpStatus.OK.value(), status);
        assertEquals("Bearer tok-fixed", request.getHeaders().getFirst(HttpHeaders.AUTHORIZATION));
        verify(tokens, never()).invalidate(any(), any());
    }

    @Test
    @DisplayName("The scope resolver picks the token of each request")
    void intercept_scopeResolver_sendsTheTokenOfTheResolvedScope() throws IOException {
        // GIVEN
        ServiceTokenProvider tokens = mock(ServiceTokenProvider.class);
        when(tokens.tokenFor(AUDIENCE, "llm.institutional-calibration.manage")).thenReturn("tok-inst");
        ServiceTokenInterceptor interceptor = new ServiceTokenInterceptor(tokens, AUDIENCE,
                request -> "llm.institutional-calibration.manage");
        ClientHttpRequestExecution execution = mock(ClientHttpRequestExecution.class);
        when(execution.execute(any(), any())).thenReturn(new MockClientHttpResponse(new byte[0], HttpStatus.OK));
        MockClientHttpRequest request = new MockClientHttpRequest(HttpMethod.GET, PROFILE_URI);

        // WHEN
        interceptor.intercept(request, new byte[0], execution);

        // THEN
        assertEquals("Bearer tok-inst", request.getHeaders().getFirst(HttpHeaders.AUTHORIZATION));
    }

    @Test
    @DisplayName("Signed actor delegation consumes the temporary header and requests an actor-specific token")
    void intercept_onBehalfOfEnabled_usesActorClaimAndRemovesHeader() throws IOException {
        // GIVEN
        String actorId = "3f2c1a9e-7b4d-4e8a-9c21-5d6f0a1b2c3d";
        ServiceTokenProvider tokens = mock(ServiceTokenProvider.class);
        when(tokens.tokenFor(AUDIENCE, "llm.institutional-calibration.manage", actorId)).thenReturn("tok-actor");
        ServiceTokenInterceptor interceptor = new ServiceTokenInterceptor(tokens, AUDIENCE,
                request -> "llm.institutional-calibration.manage", true);
        ClientHttpRequestExecution execution = mock(ClientHttpRequestExecution.class);
        when(execution.execute(any(), any())).thenReturn(new MockClientHttpResponse(new byte[0], HttpStatus.OK));
        MockClientHttpRequest request = new MockClientHttpRequest(HttpMethod.GET, PROFILE_URI);
        request.getHeaders().set("X-Delegated-User", actorId);

        // WHEN
        interceptor.intercept(request, new byte[0], execution);

        // THEN
        assertEquals("Bearer tok-actor", request.getHeaders().getFirst(HttpHeaders.AUTHORIZATION));
        assertFalse(request.getHeaders().containsHeader("X-Delegated-User"));
        verify(tokens).tokenFor(AUDIENCE, "llm.institutional-calibration.manage", actorId);
    }

    @Test
    @DisplayName("A 401 renews the token of the same scope once and repeats the call")
    void intercept_peerAnswers401_renewsTheSameScopeOnce() throws IOException {
        // GIVEN
        ServiceTokenProvider tokens = mock(ServiceTokenProvider.class);
        when(tokens.tokenFor(AUDIENCE, "llm.golden-set.manage")).thenReturn("tok-old", "tok-new");
        ServiceTokenInterceptor interceptor = new ServiceTokenInterceptor(tokens, AUDIENCE,
                request -> "llm.golden-set.manage");
        ClientHttpRequestExecution execution = mock(ClientHttpRequestExecution.class);
        when(execution.execute(any(), any()))
                .thenReturn(new MockClientHttpResponse(new byte[0], HttpStatus.UNAUTHORIZED))
                .thenReturn(new MockClientHttpResponse(new byte[0], HttpStatus.OK));
        MockClientHttpRequest request = new MockClientHttpRequest(HttpMethod.GET, PROFILE_URI);

        // WHEN
        int status = interceptor.intercept(request, new byte[0], execution).getStatusCode().value();

        // THEN
        assertEquals(HttpStatus.OK.value(), status);
        assertEquals("Bearer tok-new", request.getHeaders().getFirst(HttpHeaders.AUTHORIZATION));
        verify(tokens, times(1)).invalidate(AUDIENCE, "llm.golden-set.manage");
        verify(execution, times(2)).execute(any(), any());
    }

    @Test
    @DisplayName("The constructor rejects a null provider, peer or resolver")
    void constructor_nullCollaborator_throwsNullPointer() {
        // GIVEN
        ServiceTokenProvider tokens = mock(ServiceTokenProvider.class);
        Function<HttpRequest, String> noResolver = null;

        // WHEN / THEN
        assertThrows(NullPointerException.class, () -> new ServiceTokenInterceptor(null, AUDIENCE, request -> "s"));
        assertThrows(NullPointerException.class, () -> new ServiceTokenInterceptor(tokens, null, request -> "s"));
        assertThrows(NullPointerException.class, () -> new ServiceTokenInterceptor(tokens, AUDIENCE, noResolver));
    }

    @Test
    @DisplayName("A blank scope fails with 502 before asking for a token or calling the peer")
    void intercept_blankScope_throws502WithoutCallingThePeer() throws IOException {
        // GIVEN
        ServiceTokenProvider tokens = mock(ServiceTokenProvider.class);
        ServiceTokenInterceptor interceptor = new ServiceTokenInterceptor(tokens, AUDIENCE, request -> " ");
        ClientHttpRequestExecution execution = mock(ClientHttpRequestExecution.class);
        MockClientHttpRequest request = new MockClientHttpRequest(HttpMethod.GET, PROFILE_URI);

        // WHEN
        Executable call = () -> interceptor.intercept(request, new byte[0], execution);

        // THEN
        ServiceTokenException failure = assertThrows(ServiceTokenException.class, call);
        assertEquals(HttpStatus.BAD_GATEWAY, failure.getStatusCode());
        verify(tokens, never()).tokenFor(anyString(), anyString());
        verify(execution, never()).execute(any(), any());
    }

    @Test
    @DisplayName("A null scope fails with 502 before asking for a token")
    void intercept_nullScope_throws502() {
        // GIVEN
        ServiceTokenProvider tokens = mock(ServiceTokenProvider.class);
        ServiceTokenInterceptor interceptor = new ServiceTokenInterceptor(tokens, AUDIENCE, request -> null);
        ClientHttpRequestExecution execution = mock(ClientHttpRequestExecution.class);
        MockClientHttpRequest request = new MockClientHttpRequest(HttpMethod.GET, PROFILE_URI);

        // WHEN
        Executable call = () -> interceptor.intercept(request, new byte[0], execution);

        // THEN
        assertThrows(ServiceTokenException.class, call);
        verify(tokens, never()).tokenFor(anyString(), anyString());
    }
}
