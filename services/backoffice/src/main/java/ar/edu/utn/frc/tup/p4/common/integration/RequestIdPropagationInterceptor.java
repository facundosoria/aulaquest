package ar.edu.utn.frc.tup.p4.common.integration;

import ar.edu.utn.frc.tup.p4.configs.GatewayAuthenticationFilter;
import lombok.NoArgsConstructor;
import org.slf4j.MDC;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.util.UUID;

/**
 * Forwards the X-Request-Id received from the Gateway, so one id crosses the
 * whole chain. A job or consumer with no incoming request gets a new one.
 */
@NoArgsConstructor
public final class RequestIdPropagationInterceptor implements ClientHttpRequestInterceptor {

    /**
     * {@inheritDoc}
     */
    @Override
    public ClientHttpResponse intercept(HttpRequest request, byte[] body, ClientHttpRequestExecution execution)
            throws IOException {
        String requestId = MDC.get(GatewayAuthenticationFilter.MDC_REQUEST_ID);
        if (!StringUtils.hasText(requestId)) {
            requestId = UUID.randomUUID().toString();
        }
        request.getHeaders().set(GatewayAuthenticationFilter.HEADER_REQUEST_ID, requestId);
        return execution.execute(request, body);
    }
}
