package com.utn.tpi.roadmap.clients.resilience;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;

import java.io.IOException;

/**
 * Evita llamar a un destino que viene fallando. Cuenta como fallo un error de
 * red o un 5xx; un 4xx es una respuesta válida del destino, no una caída. Mide
 * hasta los headers: una falla leyendo el cuerpo no llega a este interceptor.
 */
@RequiredArgsConstructor
class CircuitBreakerInterceptor implements ClientHttpRequestInterceptor {

    /** Breaker del destino. */
    private final CircuitBreaker breaker;

    @Override
    public ClientHttpResponse intercept(HttpRequest request, byte[] body, ClientHttpRequestExecution execution)
            throws IOException {
        if (!breaker.tryAcquirePermission()) {
            throw new CircuitOpenException(breaker.getName());
        }
        long start = breaker.getCurrentTimestamp();
        try {
            ClientHttpResponse response = execution.execute(request, body);
            if (response.getStatusCode().is5xxServerError()) {
                breaker.onError(elapsed(start), breaker.getTimestampUnit(),
                        new IOException("HTTP " + response.getStatusCode().value()));
            } else {
                breaker.onSuccess(elapsed(start), breaker.getTimestampUnit());
            }
            return response;
        } catch (IOException | RuntimeException failure) {
            breaker.onError(elapsed(start), breaker.getTimestampUnit(), failure);
            throw failure;
        }
    }

    private long elapsed(long start) {
        return breaker.getCurrentTimestamp() - start;
    }
}
