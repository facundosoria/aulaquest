package com.utn.tpi.roadmap.clients;

import com.utn.tpi.roadmap.common.web.CorrelationContext;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;

import java.io.IOException;

/** Copies correlation headers on outbound requests. */
public final class CorrelationPropagationInterceptor implements ClientHttpRequestInterceptor {

    private CorrelationPropagationInterceptor() {
    }

    /**
     * Instancia reutilizable por cualquier cliente HTTP saliente.
     * @return interceptor de propagación de correlación
     */
    public static CorrelationPropagationInterceptor propagate() {
        return new CorrelationPropagationInterceptor();
    }

    @Override
    public ClientHttpResponse intercept(HttpRequest request, byte[] body, ClientHttpRequestExecution execution)
            throws IOException {
        copyIfAbsent(request, CorrelationContext.TRACEPARENT);
        copyIfAbsent(request, CorrelationContext.REQUEST_ID);
        return execution.execute(request, body);
    }

    /**
     * Copies an active correlation header when absent.
     * @param outgoing request saliente
     * @param name nombre del header
     */
    private static void copyIfAbsent(HttpRequest outgoing, String name) {
        String value = CorrelationContext.currentHeader(name);
        if (value != null && !value.isBlank() && !outgoing.getHeaders().containsHeader(name)) {
            outgoing.getHeaders().set(name, value);
        }
    }
}
