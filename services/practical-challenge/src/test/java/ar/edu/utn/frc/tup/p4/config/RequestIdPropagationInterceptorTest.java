package ar.edu.utn.frc.tup.p4.config;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RequestIdPropagationInterceptorTest {

    private final RequestIdPropagationInterceptor interceptor = new RequestIdPropagationInterceptor();

    @AfterEach
    void clearRequestContext() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void copiesTheIncomingRequestIdToTheOutgoingRequest() throws Exception {
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(
                incomingRequest("req-1")));
        HttpRequest outgoingRequest = outgoingRequest();
        ClientHttpRequestExecution execution = mock(ClientHttpRequestExecution.class);

        interceptor.intercept(outgoingRequest, new byte[0], execution);

        assertThat(outgoingRequest.getHeaders().getFirst(IdentityHeaders.REQUEST_ID)).isEqualTo("req-1");
        verify(execution).execute(eq(outgoingRequest), any(byte[].class));
    }

    @Test
    void withoutIncomingRequestDoesNotPropagateAndDoesNotFail() throws Exception {
        HttpRequest outgoingRequest = outgoingRequest();
        ClientHttpRequestExecution execution = mock(ClientHttpRequestExecution.class);

        interceptor.intercept(outgoingRequest, new byte[0], execution);

        assertThat(outgoingRequest.getHeaders().getFirst(IdentityHeaders.REQUEST_ID)).isNull();
        verify(execution).execute(eq(outgoingRequest), any(byte[].class));
    }

    @Test
    void blankRequestIdIsNotPropagated() throws Exception {
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(
                incomingRequest(" ")));
        HttpRequest outgoingRequest = outgoingRequest();
        ClientHttpRequestExecution execution = mock(ClientHttpRequestExecution.class);

        interceptor.intercept(outgoingRequest, new byte[0], execution);

        assertThat(outgoingRequest.getHeaders().getFirst(IdentityHeaders.REQUEST_ID)).isNull();
    }

    private static MockHttpServletRequest incomingRequest(String requestId) {
        MockHttpServletRequest incomingRequest = new MockHttpServletRequest();
        incomingRequest.addHeader(IdentityHeaders.REQUEST_ID, requestId);
        return incomingRequest;
    }

    private static HttpRequest outgoingRequest() {
        HttpRequest outgoingRequest = mock(HttpRequest.class);
        when(outgoingRequest.getHeaders()).thenReturn(new HttpHeaders());
        return outgoingRequest;
    }
}
