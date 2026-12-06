package com.utn.tpi.roadmap.clients.support;

import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpRequest;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.mock.http.client.MockClientHttpResponse;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Fábrica HTTP de prueba que bloquea la primera request hasta liberarla y
 * cuenta cuántas llegaron al downstream. Permite comprobar que una caché
 * single-flight invoca al cargador una sola vez ante misses concurrentes.
 */
public final class BlockingRequestFactory implements ClientHttpRequestFactory {

    /** Tiempo máximo de espera para llegada o liberación. */
    private static final long WAIT_SECONDS = 5;

    /** Requests que llegaron al downstream. */
    private final AtomicInteger requests = new AtomicInteger();

    /** Se libera con la primera request. */
    private final CountDownLatch firstRequest = new CountDownLatch(1);

    /** Se libera cuando el test deja responder. */
    private final CountDownLatch released = new CountDownLatch(1);

    /** Estado de la respuesta simulada. */
    private final HttpStatusCode status;

    /** Cuerpo JSON de la respuesta simulada. */
    private final byte[] body;

    /**
     * @param status estado de la respuesta simulada
     * @param body cuerpo JSON de la respuesta simulada
     */
    public BlockingRequestFactory(HttpStatusCode status, String body) {
        this.status = status;
        this.body = body.getBytes(StandardCharsets.UTF_8);
    }

    @Override
    public ClientHttpRequest createRequest(URI uri, HttpMethod httpMethod) {
        return new MockClientHttpRequest(httpMethod, uri) {
            @Override
            protected ClientHttpResponse executeInternal() throws IOException {
                requests.incrementAndGet();
                firstRequest.countDown();
                awaitRelease();
                MockClientHttpResponse response = new MockClientHttpResponse(body, status);
                response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
                setResponse(response);
                return response;
            }
        };
    }

    /**
     * Espera a que el downstream reciba la primera request.
     * @return true si llegó dentro del plazo
     * @throws InterruptedException si se interrumpe la espera
     */
    public boolean awaitFirstRequest() throws InterruptedException {
        return firstRequest.await(WAIT_SECONDS, TimeUnit.SECONDS);
    }

    /**
     * Libera las requests bloqueadas.
     */
    public void release() {
        released.countDown();
    }

    /**
     * @return cantidad de requests que llegaron al downstream
     */
    public int requests() {
        return requests.get();
    }

    /**
     * Espera la liberación del test.
     * @throws IOException si no se libera a tiempo o la espera se interrumpe
     */
    private void awaitRelease() throws IOException {
        try {
            if (!released.await(WAIT_SECONDS, TimeUnit.SECONDS)) {
                throw new IOException("La request de prueba no fue liberada a tiempo");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Espera interrumpida", e);
        }
    }
}
