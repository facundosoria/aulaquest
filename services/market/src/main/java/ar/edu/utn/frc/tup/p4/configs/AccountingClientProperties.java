package ar.edu.utn.frc.tup.p4.configs;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.validation.annotation.Validated;

/**
 * Configuration of the REST client towards Accounting (US-6268 T01).
 * {@code client} selects between {@code mock} (default, no Accounting
 * needed) and {@code gateway} (real call through the API Gateway). Validated
 * at startup: an unknown client or a non-positive timeout (where {@code 0}
 * would mean "wait forever") stops the context. The service token is not
 * configured here: it comes from the shared provider, with the Accounting
 * destination of {@link ServiceTokenProperties} (US-5193 T09).
 */
@Component
@Validated
@ConfigurationProperties(prefix = "market.accounting")
@Getter
@Setter
@NoArgsConstructor
public class AccountingClientProperties {

    /**
     * Default connect timeout, in milliseconds.
     */
    public static final int DEFAULT_CONNECT_TIMEOUT_MS = 2000;

    /**
     * Default read timeout, in milliseconds.
     */
    public static final int DEFAULT_READ_TIMEOUT_MS = 3000;

    /**
     * Client selector: {@code mock} (default) or {@code gateway}.
     */
    @Pattern(regexp = "mock|gateway", message = "market.accounting.client must be mock or gateway")
    private String client = "mock";

    /**
     * Connect timeout, in milliseconds.
     */
    @Min(1)
    private int connectTimeoutMs = DEFAULT_CONNECT_TIMEOUT_MS;

    /**
     * Read timeout, in milliseconds.
     */
    @Min(1)
    private int readTimeoutMs = DEFAULT_READ_TIMEOUT_MS;
}
