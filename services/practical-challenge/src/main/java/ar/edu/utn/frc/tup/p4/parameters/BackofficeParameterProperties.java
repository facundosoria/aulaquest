package ar.edu.utn.frc.tup.p4.parameters;

import lombok.Data;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Gateway endpoint and service-token selectors used to read a dynamic parameter
 * from Backoffice. It holds no credentials and no local fallback value.
 */
@Data
@Component
@ConfigurationProperties(prefix = "app.parameters.http")
@SuppressWarnings("PMD.AtLeastOneConstructor")
public class BackofficeParameterProperties {

    /** Gateway path of the individual parameter endpoint. */
    private String path = "/api/backoffice/parameters";

    /** Service-token audience expected by Backoffice. */
    private String audience = "backoffice-service";

    /** Service-token scope required to read parameters. */
    private String scope = "backoffice.parameters.read";

    /** How long a read of the platform default language ({@code SYS-01}) is reused. */
    private Duration platformLanguageTtl = Duration.parse("PT5M");

    /** Pause before retrying a language read that failed or came back empty. */
    private Duration platformLanguageRetry = Duration.parse("PT30S");

    /** Longest wait of the platform default language warm-up. */
    private Duration platformLanguageTimeout = Duration.parse("PT2S");
}
