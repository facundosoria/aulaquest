package ar.edu.utn.frc.tup.p4.common.integration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.mock.http.client.MockClientHttpResponse;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests of the retry of idempotent reads (04-T1).
 */
@Tag("unit")
public class IdempotentRetryInterceptorTest {

    private static final URI MODELS_URI = URI.create("http://gateway.test/api/llm/admin/models");

    @Test
    @DisplayName("The constructor rejects zero attempts")
    void constructor_zeroAttempts_throwsIllegalArgument() {
        // GIVEN
        Duration noPause = Duration.ZERO;

        // WHEN / THEN
        assertThrows(IllegalArgumentException.class, () -> new IdempotentRetryInterceptor(0, noPause));
    }

    @Test
    @DisplayName("The constructor rejects a negative pause")
    void constructor_negativePause_throwsIllegalArgument() {
        // GIVEN
        Duration negative = Duration.ofMillis(-1);

        // WHEN / THEN
        assertThrows(IllegalArgumentException.class, () -> new IdempotentRetryInterceptor(2, negative));
    }

    @Test
    @DisplayName("A HEAD is retried like a GET and waits the configured pause")
    void intercept_headUnavailableWithPause_retriesAfterWaiting() throws IOException {
        // GIVEN
        IdempotentRetryInterceptor interceptor = new IdempotentRetryInterceptor(2, Duration.ofMillis(50));
        ClientHttpRequestExecution execution = mock(ClientHttpRequestExecution.class);
        when(execution.execute(any(), any()))
                .thenReturn(new MockClientHttpResponse(new byte[0], HttpStatus.SERVICE_UNAVAILABLE))
                .thenReturn(new MockClientHttpResponse(new byte[0], HttpStatus.OK));
        long start = System.nanoTime();

        // WHEN
        int status = interceptor.intercept(new MockClientHttpRequest(HttpMethod.HEAD, MODELS_URI), new byte[0],
                execution).getStatusCode().value();

        // THEN
        assertEquals(HttpStatus.OK.value(), status);
        assertTrue(Duration.ofNanos(System.nanoTime() - start).toMillis() >= 50);
        verify(execution, times(2)).execute(any(), any());
    }

    @Test
    @DisplayName("A pause interrupted keeps the interrupt flag and fails with an I/O error")
    void intercept_interruptedDuringPause_throwsInterruptedIo() throws IOException {
        // GIVEN
        IdempotentRetryInterceptor interceptor = new IdempotentRetryInterceptor(2, Duration.ofSeconds(5));
        ClientHttpRequestExecution execution = mock(ClientHttpRequestExecution.class);
        when(execution.execute(any(), any()))
                .thenReturn(new MockClientHttpResponse(new byte[0], HttpStatus.SERVICE_UNAVAILABLE));
        Thread.currentThread().interrupt();

        // WHEN
        assertThrows(IOException.class, () -> interceptor.intercept(
                new MockClientHttpRequest(HttpMethod.GET, MODELS_URI), new byte[0], execution));

        // THEN
        assertTrue(Thread.interrupted());
    }

    @Test
    @DisplayName("The constructor rejects a null pause")
    void constructor_nullPause_throwsIllegalArgument() {
        // GIVEN / WHEN
        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                () -> new IdempotentRetryInterceptor(2, null));

        // THEN
        assertEquals("Retry needs at least 1 attempt and a non-negative pause", failure.getMessage());
    }

    @Test
    @DisplayName("The constructor rejects a negative number of attempts")
    void constructor_negativeAttempts_throwsIllegalArgument() {
        // GIVEN / WHEN
        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                () -> new IdempotentRetryInterceptor(-1, Duration.ZERO));

        // THEN
        assertEquals("Retry needs at least 1 attempt and a non-negative pause", failure.getMessage());
    }

    @Test
    @DisplayName("The constructor accepts a single attempt and zero pause")
    void constructor_oneAttemptZeroPause_isAllowed() {
        // GIVEN / WHEN / THEN
        assertDoesNotThrow(() -> new IdempotentRetryInterceptor(1, Duration.ZERO));
    }

    @Test
    @DisplayName("A POST is not retried even when the peer is unavailable")
    void intercept_postUnavailable_doesNotRetry() throws IOException {
        // GIVEN
        IdempotentRetryInterceptor interceptor = new IdempotentRetryInterceptor(3, Duration.ZERO);
        ClientHttpRequestExecution execution = mock(ClientHttpRequestExecution.class);
        when(execution.execute(any(), any()))
                .thenReturn(new MockClientHttpResponse(new byte[0], HttpStatus.SERVICE_UNAVAILABLE));

        // WHEN
        int status = interceptor.intercept(new MockClientHttpRequest(HttpMethod.POST, MODELS_URI), new byte[0],
                execution).getStatusCode().value();

        // THEN
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE.value(), status);
        verify(execution, times(1)).execute(any(), any());
    }

    @Test
    @DisplayName("A GET with a non-transient error is not retried")
    void intercept_getInternalServerError_doesNotRetry() throws IOException {
        // GIVEN
        IdempotentRetryInterceptor interceptor = new IdempotentRetryInterceptor(3, Duration.ZERO);
        ClientHttpRequestExecution execution = mock(ClientHttpRequestExecution.class);
        when(execution.execute(any(), any()))
                .thenReturn(new MockClientHttpResponse(new byte[0], HttpStatus.INTERNAL_SERVER_ERROR));

        // WHEN
        int status = interceptor.intercept(new MockClientHttpRequest(HttpMethod.GET, MODELS_URI), new byte[0],
                execution).getStatusCode().value();

        // THEN
        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR.value(), status);
        verify(execution, times(1)).execute(any(), any());
    }

    @Test
    @DisplayName("A GET is retried on 502 and 504")
    void intercept_getTransientStatuses_areRetried() throws IOException {
        // GIVEN
        IdempotentRetryInterceptor interceptor = new IdempotentRetryInterceptor(3, Duration.ZERO);
        ClientHttpRequestExecution execution = mock(ClientHttpRequestExecution.class);
        when(execution.execute(any(), any()))
                .thenReturn(new MockClientHttpResponse(new byte[0], HttpStatus.BAD_GATEWAY))
                .thenReturn(new MockClientHttpResponse(new byte[0], HttpStatus.GATEWAY_TIMEOUT))
                .thenReturn(new MockClientHttpResponse(new byte[0], HttpStatus.OK));

        // WHEN
        int status = interceptor.intercept(new MockClientHttpRequest(HttpMethod.GET, MODELS_URI), new byte[0],
                execution).getStatusCode().value();

        // THEN
        assertEquals(HttpStatus.OK.value(), status);
        verify(execution, times(3)).execute(any(), any());
    }

    @Test
    @DisplayName("A read that stays transient returns the last answer after the allowed attempts")
    void intercept_allAttemptsTransient_returnsLastResponse() throws IOException {
        // GIVEN
        IdempotentRetryInterceptor interceptor = new IdempotentRetryInterceptor(3, Duration.ZERO);
        ClientHttpRequestExecution execution = mock(ClientHttpRequestExecution.class);
        ClientHttpResponse first = mock(ClientHttpResponse.class);
        ClientHttpResponse second = mock(ClientHttpResponse.class);
        ClientHttpResponse third = mock(ClientHttpResponse.class);
        when(first.getStatusCode()).thenReturn(HttpStatus.SERVICE_UNAVAILABLE);
        when(second.getStatusCode()).thenReturn(HttpStatus.SERVICE_UNAVAILABLE);
        when(third.getStatusCode()).thenReturn(HttpStatus.SERVICE_UNAVAILABLE);
        when(execution.execute(any(), any())).thenReturn(first, second, third);

        // WHEN
        ClientHttpResponse result = interceptor.intercept(
                new MockClientHttpRequest(HttpMethod.GET, MODELS_URI), new byte[0], execution);

        // THEN
        assertEquals(third, result);
        verify(first).close();
        verify(second).close();
        verify(third, never()).close();
        verify(execution, times(3)).execute(any(), any());
    }

    @Test
    @DisplayName("An I/O failure during a read is retried and the next answer is returned")
    void intercept_ioFailureThenSuccess_retries() throws IOException {
        // GIVEN
        IdempotentRetryInterceptor interceptor = new IdempotentRetryInterceptor(2, Duration.ZERO);
        ClientHttpRequestExecution execution = mock(ClientHttpRequestExecution.class);
        when(execution.execute(any(), any()))
                .thenThrow(new IOException("reset"))
                .thenReturn(new MockClientHttpResponse(new byte[0], HttpStatus.OK));

        // WHEN
        int status = interceptor.intercept(new MockClientHttpRequest(HttpMethod.GET, MODELS_URI), new byte[0],
                execution).getStatusCode().value();

        // THEN
        assertEquals(HttpStatus.OK.value(), status);
        verify(execution, times(2)).execute(any(), any());
    }

    @Test
    @DisplayName("An I/O failure on the last allowed attempt propagates")
    void intercept_ioFailureOnFinalAttempt_propagates() throws IOException {
        // GIVEN
        IdempotentRetryInterceptor interceptor = new IdempotentRetryInterceptor(1, Duration.ZERO);
        ClientHttpRequestExecution execution = mock(ClientHttpRequestExecution.class);
        when(execution.execute(any(), any())).thenThrow(new IOException("still down"));

        // WHEN
        IOException failure = assertThrows(IOException.class, () -> interceptor.intercept(
                new MockClientHttpRequest(HttpMethod.GET, MODELS_URI), new byte[0], execution));

        // THEN
        assertEquals("still down", failure.getMessage());
        verify(execution, times(1)).execute(any(), any());
    }

    @Test
    @DisplayName("A zero backoff retries without waiting")
    void intercept_zeroBackoff_retriesImmediately() throws IOException {
        // GIVEN
        IdempotentRetryInterceptor interceptor = new IdempotentRetryInterceptor(2, Duration.ZERO);
        ClientHttpRequestExecution execution = mock(ClientHttpRequestExecution.class);
        when(execution.execute(any(), any()))
                .thenReturn(new MockClientHttpResponse(new byte[0], HttpStatus.SERVICE_UNAVAILABLE))
                .thenReturn(new MockClientHttpResponse(new byte[0], HttpStatus.OK));

        // WHEN
        int status = interceptor.intercept(new MockClientHttpRequest(HttpMethod.GET, MODELS_URI), new byte[0],
                execution).getStatusCode().value();

        // THEN the second call proves the retry (no fragile wall-clock assertion)
        assertEquals(HttpStatus.OK.value(), status);
        verify(execution, times(2)).execute(any(), any());
    }
}
