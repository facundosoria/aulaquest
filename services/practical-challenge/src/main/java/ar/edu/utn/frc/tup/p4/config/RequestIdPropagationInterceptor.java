package ar.edu.utn.frc.tup.p4.config;

import jakarta.servlet.http.HttpServletRequest;

import lombok.NoArgsConstructor;

import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.io.IOException;

/**
 * Copies the platform {@code X-Request-Id} of the incoming request into every
 * outgoing Gateway call, so a micro-to-micro hop keeps the caller's correlation
 * id. The client towards the primary Gateway and the course membership client
 * share it instead of each copying the header on its own.
 */
@NoArgsConstructor
public class RequestIdPropagationInterceptor implements ClientHttpRequestInterceptor {

    /** {@inheritDoc} */
    @Override
    public ClientHttpResponse intercept(HttpRequest request, byte[] body, ClientHttpRequestExecution execution)
            throws IOException {
        HttpServletRequest incomingRequest = currentRequest();
        if (incomingRequest != null) {
            String value = incomingRequest.getHeader(IdentityHeaders.REQUEST_ID);
            if (value != null && !value.isBlank()) {
                request.getHeaders().set(IdentityHeaders.REQUEST_ID, value);
            }
        }
        return execution.execute(request, body);
    }

    private HttpServletRequest currentRequest() {
        var attrs = RequestContextHolder.getRequestAttributes();
        return attrs instanceof ServletRequestAttributes sra ? sra.getRequest() : null;
    }
}
