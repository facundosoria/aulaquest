package com.utn.tpi.roadmap.clients.resilience;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.mock.http.client.MockClientHttpResponse;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/** Qué fallas se reintentan: solo las que prueban que el pedido no se procesó. */
class RetryInterceptorTest {

    /** Interceptor bajo prueba, con una espera mínima. */
    private final RetryInterceptor interceptor = new RetryInterceptor(Duration.ofMillis(1));

    /** Veces que se ejecutó el pedido. */
    private final AtomicInteger executions = new AtomicInteger();

    private final HttpRequest get = new MockClientHttpRequest(HttpMethod.GET, URI.create("http://gateway/test"));

    @AfterEach
    void clearInterrupt() {
        Thread.interrupted();
    }

    private ClientHttpRequestExecution failingOnceWith(IOException failure) {
        return (request, body) -> {
            if (executions.incrementAndGet() == 1) {
                throw failure;
            }
            return new MockClientHttpResponse(new byte[0], HttpStatus.OK);
        };
    }

    @Test
    @DisplayName("reintenta una conexión rechazada")
    void retriesARefusedConnection() throws IOException {
        ClientHttpResponse response = interceptor.intercept(get, new byte[0],
                failingOnceWith(new ConnectException("refused")));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(executions).hasValue(2);
    }

    @Test
    @DisplayName("reintenta un timeout de conexión, aunque venga envuelto")
    void retriesAWrappedConnectTimeout() throws IOException {
        interceptor.intercept(get, new byte[0], failingOnceWith(
                new IOException("wrapped", new HttpConnectTimeoutException("connect"))));

        assertThat(executions).hasValue(2);
    }

    @Test
    @DisplayName("no reintenta un timeout de lectura: el pedido pudo haberse procesado")
    void doesNotRetryAReadTimeout() {
        HttpTimeoutException timeout = new HttpTimeoutException("read");

        assertThatExceptionOfType(HttpTimeoutException.class).isThrownBy(() ->
                interceptor.intercept(get, new byte[0], failingOnceWith(timeout)));

        assertThat(executions).hasValue(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"POST", "PUT", "PATCH", "DELETE"})
    @DisplayName("solo reintenta lecturas")
    void doesNotRetryWrites(String method) {
        HttpRequest write = new MockClientHttpRequest(HttpMethod.valueOf(method), URI.create("http://gateway/test"));

        assertThatExceptionOfType(ConnectException.class).isThrownBy(() ->
                interceptor.intercept(write, new byte[0], failingOnceWith(new ConnectException("refused"))));

        assertThat(executions).hasValue(1);
    }

    @Test
    @DisplayName("cierra la respuesta 503 antes de reintentar")
    void closesTheFailedResponse() throws IOException {
        AtomicBoolean closed = new AtomicBoolean();
        MockClientHttpResponse unavailable = new MockClientHttpResponse(new byte[0], HttpStatus.SERVICE_UNAVAILABLE) {
            @Override
            public void close() {
                closed.set(true);
            }
        };
        AtomicInteger calls = new AtomicInteger();

        interceptor.intercept(get, new byte[0], (request, body) -> calls.incrementAndGet() == 1
                ? unavailable : new MockClientHttpResponse(new byte[0], HttpStatus.OK));

        assertThat(closed).isTrue();
    }

    @Test
    @DisplayName("si interrumpen la espera, corta y conserva la interrupción")
    void keepsTheInterruption() {
        Thread.currentThread().interrupt();

        assertThatExceptionOfType(InterruptedIOException.class).isThrownBy(() ->
                interceptor.intercept(get, new byte[0], failingOnceWith(new ConnectException("refused"))));

        assertThat(Thread.currentThread().isInterrupted()).isTrue();
        assertThat(executions).hasValue(1);
    }
}
