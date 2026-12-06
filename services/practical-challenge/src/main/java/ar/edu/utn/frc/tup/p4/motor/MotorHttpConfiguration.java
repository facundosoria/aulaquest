package ar.edu.utn.frc.tup.p4.motor;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;

/** Bounded Motor reads retain the shared Gateway client's tracing and request id. */
@Configuration
public class MotorHttpConfiguration {

    /** Name of the Motor-specific Gateway client. */
    public static final String CLIENT_BEAN = "motorGatewayRestClient";

    /** Short bound for this metadata read, independent of longer sandbox calls. */
    private static final Duration TIMEOUT = Duration.ofSeconds(3);

    /**
     * Derives the Motor client without accepting a peer base URL.
     * @param gatewayRestClient Spring-managed and observed Gateway client
     * @return Gateway client with bounded Motor read timeouts
     */
    @Bean(CLIENT_BEAN)
    RestClient motorGatewayRestClient(@Qualifier("gatewayRestClient") RestClient gatewayRestClient) {
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(TIMEOUT).build());
        factory.setReadTimeout(TIMEOUT);
        return gatewayRestClient.mutate().requestFactory(factory).build();
    }
}
