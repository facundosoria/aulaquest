package com.utn.tpi.roadmap.clients.resilience;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.ConnectException;
import java.net.http.HttpConnectTimeoutException;
import java.time.Duration;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Reintenta una vez un GET que no llegó a procesarse: conexión fallida o 503.
 * Un timeout de lectura no se reintenta porque el destino pudo haber procesado
 * el pedido y solo sumaría espera. Tiene que ser el último interceptor de la
 * cadena: un reintento no vuelve a pasar por los que vengan después.
 */
@RequiredArgsConstructor
class RetryInterceptor implements ClientHttpRequestInterceptor {

    /** Espera base; se le suma una parte aleatoria para no reintentar todos juntos. */
    private final Duration delay;

    @Override
    public ClientHttpResponse intercept(HttpRequest request, byte[] body, ClientHttpRequestExecution execution)
            throws IOException {
        if (!HttpMethod.GET.equals(request.getMethod())) {
            return execution.execute(request, body);
        }
        ClientHttpResponse response;
        try {
            response = execution.execute(request, body);
        } catch (IOException failure) {
            if (!isConnectionFailure(failure)) {
                throw failure;
            }
            pause();
            return execution.execute(request, body);
        }
        if (!HttpStatus.SERVICE_UNAVAILABLE.isSameCodeAs(response.getStatusCode())) {
            return response;
        }
        response.close();
        pause();
        return execution.execute(request, body);
    }

    private static boolean isConnectionFailure(Throwable failure) {
        for (Throwable current = failure; current != null; current = current.getCause()) {
            if (current instanceof ConnectException || current instanceof HttpConnectTimeoutException) {
                return true;
            }
        }
        return false;
    }

    private void pause() throws InterruptedIOException {
        long base = delay.toMillis();
        try {
            Thread.sleep(base + ThreadLocalRandom.current().nextLong(base + 1));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            InterruptedIOException failure = new InterruptedIOException("Reintento interrumpido");
            failure.initCause(interrupted);
            throw failure;
        }
    }
}
