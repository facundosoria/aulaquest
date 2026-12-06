package ar.edu.utn.frc.tup.p4.reporting.configs.t05;

import ar.edu.utn.frc.tup.p4.common.integration.ServiceTokenProvider;
import org.springframework.web.client.RestClient;

/**
 * The HTTP client of practical-challenge-service (T05) and the provider of
 * the service tokens its calls carry.
 *
 * @param http client that goes through the Gateway and retries only reads
 * @param tokens provider of the service tokens
 */
public record PracticeClient(RestClient http, ServiceTokenProvider tokens) {
}
